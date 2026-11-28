param(
    [Parameter(Mandatory)] [string]$RuntimeFiles,
    [Parameter(Mandatory)] [string]$OutputDirectory
)
$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$csc = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
$output = [IO.Path]::GetFullPath($OutputDirectory)
if (Test-Path -LiteralPath $output) { throw 'Choose a new output directory.' }
$runtime = (Resolve-Path -LiteralPath $RuntimeFiles).Path
$java = Get-Content -LiteralPath (Join-Path $runtime 'java.json') -Raw | ConvertFrom-Json
$nodeHash = ((Get-Content -LiteralPath (Join-Path $runtime 'node-sha.txt') |
    Where-Object { $_ -match '\s+win-x64/node.exe$' }) -split '\s+')[0]
foreach ($archive in @(
    @{ Name = 'java.zip'; Algorithm = 'SHA256'; Hash = $java.checksum },
    @{ Name = 'python.zip'; Algorithm = 'MD5'; Hash = 'f41c7640d30159cbbc708d9386d01d94' },
    @{ Name = 'node.exe'; Algorithm = 'SHA256'; Hash = $nodeHash }
)) {
    $file = Join-Path $runtime $archive.Name
    if ((Get-FileHash -LiteralPath $file -Algorithm $archive.Algorithm).Hash -ne $archive.Hash) {
        throw "Runtime integrity check failed for $($archive.Name)."
    }
}

$app = Join-Path $output 'app'
New-Item -ItemType Directory -Path $app | Out-Null
New-Item -ItemType Directory -Path "$app\frontend","$app\agent","$app\node" | Out-Null
Expand-Archive -LiteralPath (Join-Path $runtime 'java.zip') -DestinationPath "$output\java-expanded"
$javaHome = Get-ChildItem -LiteralPath "$output\java-expanded" -Directory | Select-Object -First 1
Move-Item -LiteralPath $javaHome.FullName -Destination "$app\java"
Expand-Archive -LiteralPath (Join-Path $runtime 'python.zip') -DestinationPath "$app\python"
Add-Content -LiteralPath "$app\python\python313._pth" -Value 'Lib\site-packages' -Encoding ascii
New-Item -ItemType Directory -Path "$app\python\Lib\site-packages" | Out-Null
Get-ChildItem -LiteralPath "$root\agent-service\.venv\Lib\site-packages" |
    Where-Object { $_.Name -notmatch '^(pip($|-)|__pycache__$)' -and $_.Extension -ne '.pth' } |
    Copy-Item -Destination "$app\python\Lib\site-packages" -Recurse
Copy-Item -LiteralPath (Join-Path $runtime 'node.exe') -Destination "$app\node\node.exe"
Copy-Item -LiteralPath (Join-Path $runtime 'node-license.txt') -Destination "$app\node\LICENSE.txt"
Copy-Item -LiteralPath "$root\frontend\dist" -Destination "$app\frontend\dist" -Recurse
Copy-Item -LiteralPath "$root\agent-service\app" -Destination "$app\agent\app" -Recurse
Copy-Item -LiteralPath "$root\backend\target\studymate-api-1.0.0.jar" -Destination "$app\backend.jar"
Copy-Item -LiteralPath "$root\public-server.cjs","$root\LICENSE" -Destination $app
Copy-Item -LiteralPath "$PSScriptRoot\THIRD-PARTY.md" -Destination $app
Add-Content -LiteralPath "$app\THIRD-PARTY.md" -Value ("`nBundled Temurin binary release: " + $java.link)

& $csc /nologo /target:winexe /platform:x64 /optimize+ /codepage:65001 "/out:$app\StudyMate.exe" "$PSScriptRoot\Launcher.cs" "$PSScriptRoot\Version.cs"
if ($LASTEXITCODE) { throw 'Launcher compilation failed.' }

# Archive a curated payload and preserve the relative paths expected by the launcher.
$zip = Join-Path $output 'payload.zip'
$env:STUDYMATE_PACKAGE_APP = $app
$env:STUDYMATE_PACKAGE_ZIP = $zip
@'
import os
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

app = Path(os.environ["STUDYMATE_PACKAGE_APP"])
with ZipFile(os.environ["STUDYMATE_PACKAGE_ZIP"], "w", ZIP_DEFLATED, compresslevel=6) as archive:
    for path in sorted(app.rglob("*")):
        if path.is_file() and "__pycache__" not in path.parts:
            archive.write(path, path.relative_to(app).as_posix())
'@ | python.exe -
if ($LASTEXITCODE) { throw 'Payload creation failed.' }

$installer = Join-Path $output 'StudyMate-v0.1.1-Windows-x64-Setup.exe'
& $csc /nologo /target:winexe /platform:x64 /optimize+ /codepage:65001 /reference:System.IO.Compression.dll /reference:System.IO.Compression.FileSystem.dll /reference:Microsoft.CSharp.dll "/resource:$zip,StudyMatePayload" "/out:$installer" "$PSScriptRoot\Installer.cs" "$PSScriptRoot\Version.cs"
if ($LASTEXITCODE) { throw 'Installer compilation failed.' }
Get-Item -LiteralPath $installer
