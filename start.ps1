$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$runDir = Join-Path $projectRoot '.run'
$agentDir = Join-Path $projectRoot 'agent-service'
$frontendDir = Join-Path $projectRoot 'frontend'
$python = (Get-Command python.exe -ErrorAction Stop).Source
$node = (Get-Command node.exe -ErrorAction Stop).Source
$npm = Join-Path (Split-Path $node) 'npm.cmd'
$services = @()
$keepServicesRunning = $false

function Stop-StudyMateServices {
    foreach ($service in $script:services) {
        & taskkill.exe /PID $service.Id /T /F 2>$null | Out-Null
    }
    Remove-Item -LiteralPath (Join-Path $runDir 'pids.json') -Force -ErrorAction SilentlyContinue
}

function Test-StudyMateEndpoint([string]$url, [string]$expectedText) {
    $body = & curl.exe --silent --fail --max-time 3 $url | Out-String
    if ($LASTEXITCODE -ne 0) { return $false }
    return $body.Contains($expectedText)
}

try {
    Set-Location $projectRoot
    New-Item -ItemType Directory -Path $runDir -Force | Out-Null
    New-Item -ItemType Directory -Path (Join-Path $projectRoot 'backend\data') -Force | Out-Null

    $javac = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($javac) {
        $jdkBin = Split-Path $javac.Source
        $jdkRoot = Split-Path $jdkBin
        if (Test-Path (Join-Path $jdkBin 'java.exe')) {
            $env:JAVA_HOME = $jdkRoot
            $env:Path = $jdkBin + ';' + $env:Path
        }
    }

    $envFile = Join-Path $projectRoot '.env'
    if (Test-Path -LiteralPath $envFile) {
        foreach ($line in Get-Content -LiteralPath $envFile) {
            $entry = $line.Trim()
            if ($entry -and -not $entry.StartsWith('#') -and $entry.Contains('=')) {
                $parts = $entry.Split('=', 2)
                $key = $parts[0].Trim()
                $value = $parts[1].Trim().Trim('"').Trim("'")
                if ($key) { [Environment]::SetEnvironmentVariable($key, $value, 'Process') }
            }
        }
    }

    $venvPython = Join-Path $agentDir '.venv\Scripts\python.exe'
    if (-not (Test-Path -LiteralPath $venvPython)) {
        & $python -m venv (Join-Path $agentDir '.venv')
    }
    & $venvPython -m pip install --disable-pip-version-check -r (Join-Path $agentDir 'requirements.txt')

    if (-not (Test-Path -LiteralPath (Join-Path $frontendDir 'node_modules'))) {
        Push-Location $frontendDir
        try { & $npm install } finally { Pop-Location }
    }

    $agent = Start-Process -FilePath $venvPython -ArgumentList @('-m','uvicorn','app.main:app','--app-dir',$agentDir,'--host','127.0.0.1','--port','8001') -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runDir 'agent.log') -RedirectStandardError (Join-Path $runDir 'agent-error.log')
    $services += @{ Name = 'agent'; Id = $agent.Id }

    $backend = Start-Process -FilePath 'powershell.exe' -ArgumentList @('-NoLogo','-NoProfile','-ExecutionPolicy','Bypass','-File',(Join-Path $projectRoot 'backend\run-local.ps1')) -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runDir 'backend.log') -RedirectStandardError (Join-Path $runDir 'backend-error.log')
    $services += @{ Name = 'backend'; Id = $backend.Id }

    $vite = Start-Process -FilePath $node -ArgumentList @((Join-Path $frontendDir 'node_modules\vite\bin\vite.js'),'--host','127.0.0.1') -WorkingDirectory $frontendDir -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runDir 'frontend.log') -RedirectStandardError (Join-Path $runDir 'frontend-error.log')
    $services += @{ Name = 'frontend'; Id = $vite.Id }
    $services | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runDir 'pids.json') -Encoding UTF8

    $deadline = (Get-Date).AddMinutes(3)
    $ready = $false
    while ((Get-Date) -lt $deadline) {
        $agentReady = $false
        $apiReady = $false
        $webReady = $false
        $agentReady = Test-StudyMateEndpoint 'http://127.0.0.1:8001/health' '"status":"ok"'
        $apiReady = Test-StudyMateEndpoint 'http://127.0.0.1:8080/healthz' '"status":"ok"'
        $webReady = Test-StudyMateEndpoint 'http://127.0.0.1:5173' 'id="app"'
        if ($agentReady -and $apiReady -and $webReady) { $ready = $true; break }
        Start-Sleep -Seconds 2
    }
    if (-not $ready) {
        Write-Host "StudyMate readiness: agent=$agentReady, backend=$apiReady, frontend=$webReady. Recent service output:"
        foreach ($name in 'agent-error.log','backend-error.log','backend.log','frontend-error.log') {
            $path = Join-Path $runDir $name
            if (Test-Path $path) { Write-Host "--- $name ---"; Get-Content $path -Tail 18 }
        }
        throw 'One or more StudyMate services did not start.'
    }

    Write-Host ''
    Write-Host 'StudyMate Agent is ready.'
    Write-Host 'Open http://localhost:5173'
    Write-Host 'Register an account, then create a learning goal to begin.'
    Write-Host 'Services are running in the background. Run .\stop.ps1 when you want to stop them.'
    $keepServicesRunning = $true
}
finally {
    if (-not $keepServicesRunning) {
        Stop-StudyMateServices
        Write-Host 'StudyMate services stopped.'
    }
}
