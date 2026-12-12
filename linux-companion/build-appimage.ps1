<#
.SYNOPSIS
  Windows-side AppImage build (how the shipped Linux build was produced):
  cross-compiles the Go companion for Linux, packs AppDir/ into squashfs
  with the pure-Go packer, and assembles a type-2 AppImage
  (official runtime + squashfs) with build-appimage.mjs.
.EXAMPLE
  powershell -File .\build-appimage.ps1
  Requires Go on PATH (or $env:GO), node, and downloads the AppImage
  runtime + Go module deps on first run (cached in .build\ next to script).
#>
param([string]$Go = "go")

$ErrorActionPreference = "Stop"
$here = $PSScriptRoot
$buildDir = Join-Path $here ".build"
New-Item -ItemType Directory -Force $buildDir | Out-Null

Write-Host "== Cross-compiling Linux companion =="
$env:GOOS = "linux"; $env:GOARCH = "amd64"; $env:CGO_ENABLED = "0"
& $Go build -trimpath -ldflags "-s -w" -o (Join-Path $here "AppDir\usr\bin\usb-osu-touch-companion") $here
if ($LASTEXITCODE -ne 0) { throw "go build failed" }
$env:GOOS = ""; $env:GOARCH = ""; $env:CGO_ENABLED = ""

$runtime = Join-Path $buildDir "runtime-x86_64"
if (-not (Test-Path $runtime)) {
    Write-Host "== Downloading AppImage runtime =="
    curl.exe -L -o $runtime "https://github.com/AppImage/type2-runtime/releases/download/continuous/runtime-x86_64"
}

Write-Host "== Packing squashfs (pure-Go mksqfs) =="
& $Go build -o (Join-Path $buildDir "mksqfs.exe") (Join-Path $here "packaging\mksqfs")
if ($LASTEXITCODE -ne 0) { throw "mksqfs build failed" }
$squashfs = Join-Path $buildDir "payload.squashfs"
& (Join-Path $buildDir "mksqfs.exe") (Join-Path $here "AppDir") $squashfs
if ($LASTEXITCODE -ne 0) { throw "mksquashfs packing failed" }

Write-Host "== Assembling AppImage =="
$out = Join-Path $here "UsbOsuTouchController-x86_64.AppImage"
node (Join-Path $here "build-appimage.mjs") $runtime $squashfs $out
if ($LASTEXITCODE -ne 0) { throw "AppImage assembly failed" }

Write-Host "Built: $out"
Write-Host "Validate payload exec bits:  go run $here\packaging\mksqfs\checkmodes $squashfs"
