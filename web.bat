@echo off
setlocal
set ROOT=%~dp0
set SRC=%ROOT%src
set TOOLS=%ROOT%..\tools
java -cp "%SRC%;%TOOLS%\*" WebServer
endlocal
pause
