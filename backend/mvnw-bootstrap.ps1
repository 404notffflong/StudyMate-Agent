param([Parameter(ValueFromRemainingArguments = $true)][string[]]$MavenArgs)
$ErrorActionPreference = 'Stop'
$version = '3.9.11'
$cache = Join-Path $env:LOCALAPPDATA "StudyMate\Maven\apache-maven-$version"
$maven = Join-Path $cache 'bin\mvn.cmd'
if (-not (Test-Path -LiteralPath $maven)) {
    $parent = Split-Path $cache
    New-Item -ItemType Directory -Path $parent -Force | Out-Null
    $archive = Join-Path $env:TEMP "apache-maven-$version-bin.zip"
    $uri = "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/$version/apache-maven-$version-bin.zip"
    Write-Host "Downloading Apache Maven $version for this user..."
    & curl.exe --ssl-no-revoke --location --fail --retry 3 --output $archive $uri
    if ($LASTEXITCODE -ne 0) { throw 'Could not download the official Maven distribution.' }
    Expand-Archive -LiteralPath $archive -DestinationPath $parent -Force
}
& $maven @MavenArgs
exit $LASTEXITCODE
