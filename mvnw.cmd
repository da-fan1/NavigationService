@echo off
rem Maven Wrapper Script (Windows)
rem Downloads Maven 3.9.6 on first run if not already cached.
rem The helper scripts in scripts\ are bash scripts: on Windows run them from WSL2.

setlocal

set "MAVEN_VERSION=3.9.6"
set "MAVEN_DIST_DIR=%USERPROFILE%\.m2\wrapper\dists\apache-maven-%MAVEN_VERSION%"
set "MAVEN_ZIP_URL=https://archive.apache.org/dist/maven/maven-3/%MAVEN_VERSION%/binaries/apache-maven-%MAVEN_VERSION%-bin.zip"
set "MAVEN_CMD=%MAVEN_DIST_DIR%\apache-maven-%MAVEN_VERSION%\bin\mvn.cmd"

rem -- Locate Java ---------------------------------------------------------------
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" goto java_found
where java >nul 2>nul
if %ERRORLEVEL% equ 0 goto java_found
echo [mvnw] ERROR: Java not found. Install JDK 21 (e.g. winget install EclipseAdoptium.Temurin.21.JDK) 1>&2
echo [mvnw]        or set JAVA_HOME before running this script. 1>&2
exit /b 1

:java_found
rem -- Locate / download Maven ---------------------------------------------------
if exist "%MAVEN_CMD%" goto run_maven

echo [mvnw] Maven %MAVEN_VERSION% not found, downloading...
if not exist "%MAVEN_DIST_DIR%" mkdir "%MAVEN_DIST_DIR%"
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$ErrorActionPreference = 'Stop'; $ProgressPreference = 'SilentlyContinue';" ^
  "[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12;" ^
  "$zip = Join-Path $env:MAVEN_DIST_DIR 'maven.zip';" ^
  "Invoke-WebRequest -UseBasicParsing -Uri $env:MAVEN_ZIP_URL -OutFile $zip;" ^
  "Expand-Archive -Force -Path $zip -DestinationPath $env:MAVEN_DIST_DIR;" ^
  "Remove-Item $zip"
if %ERRORLEVEL% neq 0 (
  echo [mvnw] ERROR: failed to download Maven from %MAVEN_ZIP_URL% 1>&2
  exit /b 1
)
echo [mvnw] Maven %MAVEN_VERSION% installed at %MAVEN_DIST_DIR%

:run_maven
"%MAVEN_CMD%" %*
exit /b %ERRORLEVEL%
