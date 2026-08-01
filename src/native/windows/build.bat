@echo off
REM Build script for Kinect native library on Windows
REM Requires: Visual Studio Build Tools, libfreenect, libusb-1.0

set NATIVE_DIR=%~dp0
set BUILD_DIR=%NATIVE_DIR%build
set LIBFREENECT_PATH=C:\Program Files\libfreenect
set LIBUSB_PATH=C:\Program Files\libusb-1.0

if not exist "%BUILD_DIR%" mkdir "%BUILD_DIR%"

cl /LD /I"%LIBFREENECT_PATH%\include" /I"%LIBUSB_PATH%\include\libusb-1.0" /I"%JAVA_HOME%\include" /I"%JAVA_HOME%\include\win32" "%NATIVE_DIR%kinect_native.c" /Fe"%BUILD_DIR%\freenect.dll" /link /LIBPATH:"%LIBFREENECT_PATH%\lib" /LIBPATH:"%LIBUSB_PATH%\lib" freenect.lib libusb-1.0.lib

echo Build complete: %BUILD_DIR%\freenect.dll
