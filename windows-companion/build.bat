@echo off
setlocal
cd /d "%~dp0"

rem ---------------------------------------------------------------------------
rem Builds UsbOsuTouchController.exe with the csc.exe that ships with Windows
rem (.NET Framework 4.x is in-place on Windows 10/11 -- no SDK install needed).
rem Alternative: open UsbOsuTouchController.csproj in Visual Studio, or
rem `dotnet build UsbOsuTouchController.csproj -c Release`.
rem ---------------------------------------------------------------------------

set CSC=""
if exist "%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\csc.exe" set CSC="%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
if exist "%WINDIR%\Microsoft.NET\Framework\v4.0.30319\csc.exe" if "%CSC%"=="" set CSC="%WINDIR%\Microsoft.NET\Framework\v4.0.30319\csc.exe"
if "%CSC%"=="" (
  echo csc.exe not found. Install .NET Framework 4.8 developer tools or use Visual Studio.
  exit /b 1
)

echo Using %CSC%
%CSC% /nologo /target:winexe /platform:anycpu ^
  /out:UsbOsuTouchController.exe ^
  /reference:System.dll ^
  /reference:System.Core.dll ^
  /reference:System.Windows.Forms.dll ^
  /reference:System.Drawing.dll ^
  src\Program.cs src\MainForm.cs src\ConnectionServer.cs src\KeyInjector.cs src\Protocol.cs src\KeyMap.cs src\AdbHelper.cs

if errorlevel 1 (
  echo BUILD FAILED
  exit /b 1
)
echo.
echo Built: %CD%\UsbOsuTouchController.exe
echo Run it, then follow ../docs/BUILD_AND_INSTALL.md
endlocal
