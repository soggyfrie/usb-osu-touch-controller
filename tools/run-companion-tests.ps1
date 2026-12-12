<#
.SYNOPSIS
  No-phone end-to-end test of the Windows companion:
  builds companion + KeyHookChecker, starts both, drives the companion with
  tools\phone-simulator.mjs, then prints the companion log and the hook log.
  The hook log is the independent proof that injected keys really reach
  other Windows processes as scan-code key events.
.EXAMPLE
  powershell -File tools\run-companion-tests.ps1
  powershell -File tools\run-companion-tests.ps1 -Cycles 20
#>
param([int]$Cycles = 10)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

# Stop any already-running companion first: Windows locks the running exe,
# which would make the build fail to overwrite it (and the test needs the port).
Get-Process UsbOsuTouchController -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep -Milliseconds 500

Write-Host "== Building companion =="
& "$root\windows-companion\build.bat"
if ($LASTEXITCODE -ne 0) { throw "companion build failed" }

Write-Host "== Building KeyHookChecker =="
$csc = "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
& $csc /nologo /target:winexe /out:"$root\tools\KeyHookChecker.exe" `
    /reference:System.dll /reference:System.Windows.Forms.dll `
    "$root\tools\KeyHookChecker.cs"
if ($LASTEXITCODE -ne 0) { throw "hook checker build failed" }

Remove-Item "$root\windows-companion\companion.log", "$root\tools\keyhook-checker.log" -ErrorAction SilentlyContinue

Write-Host "== Starting companion + hook checker =="
$companion = Start-Process "$root\windows-companion\UsbOsuTouchController.exe" `
    -WorkingDirectory "$root\windows-companion" -PassThru
Start-Sleep -Seconds 2
$hook = Start-Process "$root\tools\KeyHookChecker.exe" -WorkingDirectory "$root\tools" -PassThru
Start-Sleep -Seconds 1

# Preflight: the companion serves one client at a time. If the phone app is
# currently connected, the simulator will connect at TCP level but receive no
# service (no PONGs) until the phone disconnects. Warn, don't fail hard here.
$adbExe = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
if (Test-Path $adbExe) {
    $dev = & $adbExe devices 2>$null | Select-String "`tdevice$"
    if ($dev) {
        Write-Host "NOTE: an adb device is connected. If the Android app is open, it owns the companion (one client at a time) and the simulator will get no PONGs. Close the app for a clean no-phone test."
    }
}

try {
    Write-Host "== Running phone simulator ($Cycles cycles) =="
    node "$root\tools\phone-simulator.mjs" --cycles $Cycles
    $simExit = $LASTEXITCODE
} finally {
    Start-Sleep -Seconds 1
    Stop-Process -Id $hook.Id -Force -ErrorAction SilentlyContinue
    Stop-Process -Id $companion.Id -Force -ErrorAction SilentlyContinue
}

Write-Host "`n== companion.log (last 25 lines) =="
Get-Content "$root\windows-companion\companion.log" -Tail 25 -ErrorAction SilentlyContinue

Write-Host "`n== keyhook-checker.log (events for other-process proof) =="
Get-Content "$root\tools\keyhook-checker.log" -ErrorAction SilentlyContinue |
    Select-Object -First 40

if ($simExit -ne 0) { throw "phone simulator failed with exit code $simExit" }
Write-Host "`nPASS: simulator completed; check logs above for injected=True everywhere."
