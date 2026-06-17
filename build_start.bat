@echo off
setlocal

REM ============================================================
REM claw-java build and launch script
REM Usage: build_start.bat [--skip-tests] [args...]
REM   build_start.bat
REM   build_start.bat --skip-tests
REM   build_start.bat --skip-tests prompt "hello"
REM ============================================================

set  ANTHROPIC_API_KEY=765bd7680186894d24b5859ffed3e525:YjI0NDViYmYwYWIxYzE5ZGEzODI4MzA5
set ANTHROPIC_BASE_URL=https://maas-coding-api.cn-huabei-1.xf-yun.com/anthropic
REM Model name: leave empty to use config file default (claude-opus-4-7)
REM Options: claude-sonnet-4-6 / claude-haiku-4-5-20251001 / astron-code-latest1
set CLAW_MODEL=astron-code-latest

set PROJECT_DIR=%~dp0
set JAR=%PROJECT_DIR%claw-cli\target\claw-cli-1.0.0-SNAPSHOT.jar
set MVN_OPTS=-DskipTests=false

REM Check --skip-tests flag

set MVN_OPTS=-DskipTests=true

REM Warn if API key is missing
if "%ANTHROPIC_API_KEY%"=="" (
    echo [WARN] ANTHROPIC_API_KEY is not set
    echo        Run: set ANTHROPIC_API_KEY=your_api_key
    echo.
)

REM ---- Step 1: Maven build ----
echo [1/2] Building with Maven...
echo       mvn clean package %MVN_OPTS% -pl claw-core,claw-sandbox,claw-tools,claw-cli -am
echo.

call mvn clean package %MVN_OPTS% -pl claw-core,claw-sandbox,claw-tools,claw-cli -am
if %ERRORLEVEL% neq 0 (
    echo.
    echo [ERROR] Maven build failed, exit code: %ERRORLEVEL%
    exit /b %ERRORLEVEL%
)

echo.
echo [1/2] Build OK: %JAR%
echo.

REM ---- Step 2: Launch ----
echo [2/2] Starting claw-cli...
echo       java -jar "%JAR%" %*
echo.

REM Switch console to UTF-8 so Chinese output renders correctly
chcp 65001 > nul

java -Dfile.encoding=UTF-8 -jar "%JAR%" %*
