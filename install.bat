@echo off
setlocal
if exist "%~dp0config.local.bat" call "%~dp0config.local.bat"
call :find_adb
if errorlevel 1 exit /b 1

set "APK=%~dp0app\app\build\outputs\apk\debug\app-debug.apk"
if not exist "%APK%" (
  echo APK not found. Run build-app.bat first.
  exit /b 1
)

"%ADB%" wait-for-device
if errorlevel 1 exit /b 1
"%ADB%" install -r "%APK%"
if errorlevel 1 exit /b 1
"%ADB%" shell am start -n com.echokey/.MainActivity
echo Installed EchoKey. All AI inference runs on the Android device.
exit /b 0

:find_adb
set "ADB="
for /f "delims=" %%I in ('where adb 2^>nul') do if not defined ADB set "ADB=%%I"
if not defined ADB if defined ANDROID_HOME if exist "%ANDROID_HOME%\platform-tools\adb.exe" set "ADB=%ANDROID_HOME%\platform-tools\adb.exe"
if not defined ADB if defined ANDROID_SDK_ROOT if exist "%ANDROID_SDK_ROOT%\platform-tools\adb.exe" set "ADB=%ANDROID_SDK_ROOT%\platform-tools\adb.exe"
if not defined ADB (
  echo adb was not found. Add Android SDK platform-tools to PATH or set ANDROID_HOME.
  exit /b 1
)
exit /b 0
