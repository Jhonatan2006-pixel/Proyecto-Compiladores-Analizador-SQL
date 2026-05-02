@echo off
setlocal

if "%~1"=="" (
    echo Uso: run.bat archivo_entrada
    pause
    exit /b 1
)

set ROOT=%~dp0
set SRC=%ROOT%src
set TOOLS=%ROOT%..\tools

java -cp "%SRC%;%TOOLS%\java-cup-11b.jar" Main "%~1"

endlocal
pause