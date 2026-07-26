@echo off
setlocal
rem Build the EchoKey APK without relying on developer-machine-specific paths.

if exist "%~dp0config.local.bat" call "%~dp0config.local.bat"

if not defined JAVA_HOME (
  where java >nul 2>&1
  if errorlevel 1 (
    echo JDK 17 was not found. Set JAVA_HOME or add java to PATH.
    exit /b 1
  )
)

if not defined ANDROID_HOME if defined ANDROID_SDK_ROOT set "ANDROID_HOME=%ANDROID_SDK_ROOT%"
if not defined ANDROID_SDK_ROOT if defined ANDROID_HOME set "ANDROID_SDK_ROOT=%ANDROID_HOME%"

pushd "%~dp0app"
call gradlew.bat assembleDebug --no-daemon --console=plain
set "BUILD_EXIT=%ERRORLEVEL%"
popd

if not "%BUILD_EXIT%"=="0" exit /b %BUILD_EXIT%
echo APK: %~dp0app\app\build\outputs\apk\debug\app-debug.apk
