@echo off
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0mvnw-bootstrap.ps1" %*
exit /b %errorlevel%
