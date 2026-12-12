@echo off
setlocal
rem Sets up (or tears down) the USB tunnel the controller uses:
rem   adb reverse tcp:27183 tcp:27183
rem Usage: setup-adb-reverse.bat [setup|remove|check]   (default: setup)
rem The companion does this automatically on start; this script is for
rem manual setup / troubleshooting.

set ACTION=%1
if "%ACTION%"=="" set ACTION=setup

set ADB=""
if exist "%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" set ADB="%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
if exist "%ANDROID_HOME%\platform-tools\adb.exe" set ADB="%ANDROID_HOME%\platform-tools\adb.exe"
if exist "%ANDROID_SDK_ROOT%\platform-tools\adb.exe" set ADB="%ANDROID_SDK_ROOT%\platform-tools\adb.exe"
if "%ADB%"=="" set ADB=adb.exe

echo Using adb: %ADB%
if /i "%ACTION%"=="check" (
  %ADB% devices -l
  %ADB% reverse --list
  exit /b 0
)
if /i "%ACTION%"=="remove" (
  %ADB% reverse --remove tcp:27183
  echo Removed reverse for tcp:27183.
  exit /b 0
)
%ADB% devices -l
%ADB% reverse tcp:27183 tcp:27183
if errorlevel 1 (
  echo reverse failed - is the phone connected with USB debugging on?
  exit /b 1
)
echo Tunnel set: phone 127.0.0.1:27183 -USB-> PC companion 127.0.0.1:27183
%ADB% reverse --list
endlocal
