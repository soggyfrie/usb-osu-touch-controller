@echo off
setlocal
cd /d "%~dp0\.."

echo === Windows companion ===
call windows-companion\build.bat
if errorlevel 1 exit /b 1

echo.
echo === Android app (unit tests + debug APK) ===
echo Requires JDK 17 (JAVA_HOME set or java on PATH) and android-app\local.properties with sdk.dir.
if "%JAVA_HOME%"=="" (
  echo WARNING: JAVA_HOME is not set - gradlew will try java on PATH.
)
call android-app\gradlew.bat -p android-app :app:testDebugUnitTest :app:assembleDebug
if errorlevel 1 exit /b 1

echo.
echo Built:
echo   windows-companion\UsbOsuTouchController.exe
echo   android-app\app\build\outputs\apk\debug\app-debug.apk
echo Install phone app with:  adb install -r android-app\app\build\outputs\apk\debug\app-debug.apk
endlocal
