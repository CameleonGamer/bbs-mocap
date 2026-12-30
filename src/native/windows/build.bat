@echo off
REM Build script for BBS_MOCAP native JNI bridges on Windows (bbs_freenect.dll + bbs_nvar.dll)
REM Both DLLs load runtime SDKs dynamically (no link-time dependency on freenect or NVIDIA AR SDK).

set NATIVE_DIR=%~dp0
set BUILD_DIR=%NATIVE_DIR%build
set OUT_RES=%NATIVE_DIR%..\..\main\resources\assets\bbsmocap\natives\windows

if not exist "%BUILD_DIR%" mkdir "%BUILD_DIR%"
if not exist "%OUT_RES%" mkdir "%OUT_RES%"

where gcc >nul 2>nul
if %ERRORLEVEL%==0 (
    gcc -shared -O2 -static-libgcc -Wall -Wextra -I"%JAVA_HOME%\include" -I"%JAVA_HOME%\include\win32" "%NATIVE_DIR%..\kinect_native.c" -o "%BUILD_DIR%\bbs_freenect.dll"
    gcc -shared -O2 -static-libgcc -Wall -Wextra -I"%JAVA_HOME%\include" -I"%JAVA_HOME%\include\win32" "%NATIVE_DIR%..\nvidia_nvar_jni.c" -o "%BUILD_DIR%\bbs_nvar.dll"
) else (
    cl /LD /O2 /I"%JAVA_HOME%\include" -I"%JAVA_HOME%\include\win32" "%NATIVE_DIR%..\kinect_native.c" /Fe"%BUILD_DIR%\bbs_freenect.dll"
    cl /LD /O2 /I"%JAVA_HOME%\include" -I"%JAVA_HOME%\include\win32" "%NATIVE_DIR%..\nvidia_nvar_jni.c" /Fe"%BUILD_DIR%\bbs_nvar.dll"
)

copy /Y "%BUILD_DIR%\bbs_freenect.dll" "%OUT_RES%\bbs_freenect.dll" >nul
copy /Y "%BUILD_DIR%\bbs_nvar.dll" "%OUT_RES%\bbs_nvar.dll" >nul
echo Build complete: %OUT_RES%\bbs_freenect.dll and bbs_nvar.dll
