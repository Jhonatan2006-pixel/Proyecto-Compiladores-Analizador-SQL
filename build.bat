@echo off
setlocal

set ROOT=%~dp0
set SRC=%ROOT%src
set TOOLS=%ROOT%..\tools

echo ============================
echo Generando Lexer con JFlex...
echo ============================
java -jar "%TOOLS%\jflex-full-1.9.1.jar" "%SRC%\lexer.flex"
if errorlevel 1 goto error

echo ============================
echo Generando Parser con CUP...
echo ============================
java -cp "%TOOLS%\java-cup-11b.jar" java_cup.Main -expect 8 -parser parser -symbols sym "%SRC%\parser.cup"
if errorlevel 1 goto error

move /Y parser.java "%SRC%\parser.java" >nul
move /Y sym.java "%SRC%\sym.java" >nul

echo ============================
echo Compilando archivos Java...
echo ============================
pushd "%SRC%"
javac -cp ".;%TOOLS%\*" *.java
if errorlevel 1 (
    popd
    goto error
)
popd

echo.
echo Build completado correctamente.
goto end

:error
echo.
echo Ocurrio un error durante el build.

:end
endlocal
pause