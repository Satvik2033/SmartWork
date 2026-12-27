@echo off
setlocal
pushd "%~dp0"
set "BUILD=%TEMP%\smartwork-erp-test-classes"
if not exist "%BUILD%" mkdir "%BUILD%"
javac -Xlint:all -encoding UTF-8 -sourcepath "src\main\java;src\test\java" -d "%BUILD%" src\test\java\com\smartwork\erp\ErpServiceTest.java
set "BUILD_RESULT=%ERRORLEVEL%"
if not "%BUILD_RESULT%"=="0" (
  popd
  exit /b %BUILD_RESULT%
)
java -XX:+UseSerialGC -Xms32m -Xmx128m -ea -cp "%BUILD%" com.smartwork.erp.ErpServiceTest
set "TEST_RESULT=%ERRORLEVEL%"
popd
exit /b %TEST_RESULT%
