# StudyMate 局域网服务启动脚本（幂等：只拉起没在运行的服务）
# 由 Windows 计划任务每 5 分钟调用一次，实现「挂了自动拉起 + 开机自动恢复」
$ErrorActionPreference = 'SilentlyContinue'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$runDir = Join-Path $root '.run'
New-Item -ItemType Directory -Path $runDir -Force | Out-Null
New-Item -ItemType Directory -Path (Join-Path $root 'backend\data') -Force | Out-Null

# ---- JDK 25 ----
$javac = Get-Command javac.exe -ErrorAction SilentlyContinue
if ($javac) {
    $jdkBin = Split-Path $javac.Source
    if (Test-Path (Join-Path $jdkBin 'java.exe')) {
        $env:JAVA_HOME = Split-Path $jdkBin
        $env:Path = "$jdkBin;$env:Path"
    }
}

# ---- 加载 .env ----
$envFile = Join-Path $root '.env'
if (Test-Path -LiteralPath $envFile) {
    foreach ($line in Get-Content -LiteralPath $envFile) {
        $e = $line.Trim()
        if ($e -and -not $e.StartsWith('#') -and $e.Contains('=')) {
            $p = $e.Split('=', 2)
            [Environment]::SetEnvironmentVariable($p[0].Trim(), $p[1].Trim().Trim('"').Trim("'"), 'Process')
        }
    }
}

# ---- 端口探测（快，500ms 超时）----
function Test-Port([int]$port) {
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $ar = $client.BeginConnect('127.0.0.1', $port, $null, $null)
        if (-not $ar.AsyncWaitHandle.WaitOne(500)) { return $false }
        $client.EndConnect($ar)
        return $true
    } catch { return $false } finally { $client.Close() }
}

# ---- Agent (8001) ----
if (-not (Test-Port 8001)) {
    $venv = Join-Path $root 'agent-service\.venv\Scripts\python.exe'
    if (Test-Path -LiteralPath $venv) {
        Start-Process -FilePath $venv -ArgumentList @('-m','uvicorn','app.main:app','--app-dir',(Join-Path $root 'agent-service'),'--host','127.0.0.1','--port','8001') `
            -WorkingDirectory $root -WindowStyle Hidden -RedirectStandardOutput (Join-Path $runDir 'agent.log') -RedirectStandardError (Join-Path $runDir 'agent-error.log')
    }
}

# ---- 后端 Spring Boot (8080) ----
if (-not (Test-Port 8080)) {
    Start-Process -FilePath 'powershell.exe' -ArgumentList @('-NoLogo','-NoProfile','-ExecutionPolicy','Bypass','-File',(Join-Path $root 'backend\run-local.ps1')) `
        -WorkingDirectory $root -WindowStyle Hidden -RedirectStandardOutput (Join-Path $runDir 'backend.log') -RedirectStandardError (Join-Path $runDir 'backend-error.log')
}

# ---- 前端 public-server (4173，局域网可访问) ----
if (-not (Test-Port 4173)) {
    $node = (Get-Command node.exe -ErrorAction SilentlyContinue).Source
    if ($node) {
        Start-Process -FilePath $node -ArgumentList @((Join-Path $root 'public-server.cjs')) `
            -WorkingDirectory $root -WindowStyle Hidden -RedirectStandardOutput (Join-Path $runDir 'public-server.log') -RedirectStandardError (Join-Path $runDir 'public-server-error.log')
    }
}

# ---- 把当前局域网 IP 写到文件，方便随时查看 ----
$ip = (Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' -and $_.IPAddress -notlike '192.168.231.*' -and $_.IPAddress -notlike '192.168.5.*' } | Select-Object -First 1).IPAddress
if ($ip) {
    "http://$ip`:4173" | Set-Content -LiteralPath (Join-Path $runDir 'lan-address.txt') -Encoding UTF8
}
