@echo off
REM Build a native Windows app (app-image and optional EXE installer) via jpackage.
setlocal
cd /d "%~dp0\.."

where jpackage >nul 2>&1
if errorlevel 1 (
  echo jpackage not found. Install a full JDK 21+ and ensure it is on PATH.
  exit /b 1
)

call mvnw.cmd -q clean verify -Pnative-win
if errorlevel 1 (
  echo.
  echo EXE installer packaging failed. Building app-image only ^(no WiX required^)...
  call mvnw.cmd -q clean verify -Pnative-win-app
  if errorlevel 1 exit /b 1
)

echo.
echo Native Windows packages:
dir /b target\dist
echo.
echo Run: target\dist\Live Mapper\Live Mapper.exe
endlocal
