@echo off
setlocal
pushd "%~dp0"
set "BUILD=%TEMP%\smartwork-erp-classes"
if not exist "%BUILD%" mkdir "%BUILD%"
javac -encoding UTF-8 -sourcepath src\main\java -d "%BUILD%" src\main\java\com\smartwork\erp\Application.java
set "BUILD_RESULT=%ERRORLEVEL%"
if not "%BUILD_RESULT%"=="0" (
  popd
  exit /b %BUILD_RESULT%
)
java -XX:+UseSerialGC -Xms32m -Xmx128m -cp "%BUILD%" com.smartwork.erp.Application
set "APP_RESULT=%ERRORLEVEL%"
popd
exit /b %APP_RESULT%
