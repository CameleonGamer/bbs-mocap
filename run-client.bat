@echo off
cd /d "%~dp0"

set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot"
set "GRADLE_BAT=%USERPROFILE%\.gradle\wrapper\dists\gradle-9.8.2-bin\8wepis63pzuhrlfaiy04bagwu\gradle-9.8.2\bin\gradle.bat"

if exist "%GRADLE_BAT%" (
    call "%GRADLE_BAT%" runClient
) else (
    call gradle runClient
)

if errorlevel 1 pause
