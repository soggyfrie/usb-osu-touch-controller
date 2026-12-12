#!/bin/sh
# Canonical Linux build: Go binary + appimagetool -> AppImage.
# Requires: Go (>=1.23) and appimagetool on PATH or ./appimagetool nearby.
# Falls back to a plain (unpacked) AppDir binary in dist/ if appimagetool
# is not available.
set -e
cd "$(dirname "$0")"

mkdir -p dist staging/usr/bin
GOOS=linux GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags "-s -w" \
    -o staging/usr/bin/usb-osu-touch-companion .

# Refresh the AppDir staging tree from the template in ./AppDir (keeps the
# template free of built binaries).
rm -rf AppDir/usr/bin/usb-osu-touch-companion
mkdir -p AppDir/usr/bin
cp staging/usr/bin/usb-osu-touch-companion AppDir/usr/bin/usb-osu-touch-companion
chmod +x AppDir/AppRun AppDir/usr/bin/usb-osu-touch-companion

TOOL=""
command -v appimagetool >/dev/null 2>&1 && TOOL=appimagetool
[ -z "$TOOL" ] && [ -x ./appimagetool ] && TOOL=./appimagetool
[ -z "$TOOL" ] && [ -x ./appimagetool-x86_64.AppImage ] && TOOL=./appimagetool-x86_64.AppImage

if [ -n "$TOOL" ]; then
    ARCH=x86_64 "$TOOL" AppDir dist/UsbOsuTouchController-x86_64.AppImage
    echo "built dist/UsbOsuTouchController-x86_64.AppImage"
else
    echo "appimagetool not found - leaving unpacked AppDir build in place:"
    echo "  AppDir/usr/bin/usb-osu-touch-companion (run directly)"
    echo "Install appimagetool (https://github.com/AppImage/appimagetool/releases)"
    echo "and re-run this script to produce the single-file .AppImage."
fi
