$runDir = Join-Path (Split-Path -Parent $MyInvocation.MyCommand.Path) '.run'
$pidFile = Join-Path $runDir 'pids.json'
if (Test-Path -LiteralPath $pidFile) {
    $entries = Get-Content -LiteralPath $pidFile -Raw | ConvertFrom-Json
    foreach ($entry in @($entries)) {
        & taskkill.exe /PID $entry.Id /T /F 2>$null | Out-Null
    }
    Remove-Item -LiteralPath $pidFile -Force -ErrorAction SilentlyContinue
    Write-Host 'StudyMate services stopped.'
} else {
    Write-Host 'No StudyMate run was recorded.'
}
