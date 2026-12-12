# Build & install

You need: a Windows PC, an Android phone with a **data** USB cable, USB
debugging enabled on the phone. Two pieces to build: the Windows companion
and the Android APK. Prebuilt copies are in `dist\` if you'd rather skip
building (still read the USB-debugging section).

## 1. Windows companion

Option A — no SDK install (uses the `csc.exe` that ships with .NET Framework):

```bat
cd windows-companion
build.bat
UsbOsuTouchController.exe
```

Option B — Visual Studio 2022: open `UsbOsuTouchController.csproj`, build
(.NET Framework 4.8; the project pulls the reference-assemblies NuGet package
so no targeting pack install is needed). `dotnet build` also works.

Notes:

- No administrator rights needed (manifest is `asInvoker`).
- On first start it tries to find `adb.exe` and run
  `adb reverse tcp:27183 tcp:27183`. Search order: beside the exe,
  `$ANDROID_HOME\platform-tools`, `$ANDROID_SDK_ROOT\platform-tools`,
  `%LOCALAPPDATA%\Android\Sdk\platform-tools`, PATH. If it can't find adb,
  use the **Check adb devices** button diagnostics and/or run
  `scripts\setup-adb-reverse.bat`.
- Logs go to `companion.log` beside the exe; settings to
  `companion-settings.ini`.

## 1b. Linux companion (AppImage)

`linux-companion\` contains a Go port of the companion that injects keys as
a virtual evdev keyboard (`/dev/uinput`), so Wayland/SDL games see a real
keyboard. Prebuilt: `dist\UsbOsuTouchController-x86_64.AppImage`
(`chmod +x`, run it; needs `adb` on PATH and `/dev/uinput` write access —
see `linux-companion\README.md`). Rebuild on Linux with
`linux-companion\build-linux.sh` (Go + appimagetool), or on Windows with
`build-appimage.ps1` (cross-compile + pure-Go squashfs assembly).

The shared pink/cyan **D/F artwork** is used as: the Windows exe icon
(`tools\make-app-icon.ps1`), the Linux AppImage icon, and the Android
launcher icon (`tools\make-android-icons.ps1` → adaptive + legacy mipmaps).

## 2. Android app (Android Studio project)

Requirements: JDK 17, Android SDK platform 35 + build-tools 35.
In Android Studio: **Open** the `android-app\` folder, let it sync, then
Run ▶ on your phone (or Build → Build APK(s)).

From the command line (what was used for the reference build):

```bat
cd android-app
gradlew.bat :app:testDebugUnitTest :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

`local.properties` (not committed) must contain `sdk.dir=<your SDK path>` —
Android Studio writes this automatically; the command-line build needs it
explicit. The project uses **no AndroidX/Compose dependencies** (framework
only), so the build is just AGP + Kotlin plugin + JUnit for tests.

Release builds: `gradlew :app:assembleRelease` produces an unsigned APK;
sign it with your keystore (`apksigner` / Android Studio's Generate Signed
Bundle/APK) before installing a release build. Debug builds are fine for
sideloading and play.

## 3. USB debugging setup (one time)

On the phone:

1. Settings → About phone → tap **Build number** 7 times (enables Developer
   options).
2. Settings → System → Developer options → enable **USB debugging**
   (wording varies: "USB debugging" under the debugging section).
3. Plug the phone into the PC with a data-capable USB cable. If the phone
   asks for a USB mode, choose **File transfer** (debugging rides along;
   "Charging only" may still allow adb on some OEMs — File transfer is the
   reliable choice).
4. Accept the "Allow USB debugging?" prompt on the phone (optionally tick
   "Always allow from this computer").
5. Verify on the PC: `adb devices -l` should list the phone as `device`
   (not `unauthorized` / `offline`). Companion's **Check adb devices**
   button runs the same command.

Troubleshooting `adb devices` problems: try another cable/port (direct PC
port, not a hub), unlock the phone, revoke/re-accept USB debugging
authorisations, reinstall Google USB Driver / OEM driver if the phone shows
as an unknown device in Windows Device Manager.

## 4. Daily use

1. Start `UsbOsuTouchController.exe` on the PC. Confirm it logs
   "adb reverse OK" (or press **Setup adb reverse (USB)** if your phone was
   plugged in after launch — replug or re-run; adb reverse must be set while
   the device is connected).
2. Connect the phone by USB; open the app. The setup screen should switch to
   green "Connection: connected (USB / adb reverse)" and start showing
   round-trip milliseconds. If it stays "searching…", the reverse tunnel
   isn't set: press the companion's Setup button (phone must be connected
   and authorised) — see TESTING.md.
3. (Optional) In app Settings, choose preset **Z / X** or custom keys.
   Changes apply instantly, including mid-session.
4. Press **START**. Touch anywhere = key 1; touch anywhere else while
   holding = key 2. Exit via **EXIT** (top-right) or Back.
5. Launch osu! (or osu!mania) on the PC at normal integrity level (don't
   "Run as administrator" — Windows would block the companion's injection
   into an elevated game). Bind your osu! keys to match the app's (default
   D/F, or Z/X).

Works in landscape too — rotate the phone any time; the surface is the whole
screen either way.

## 5. Everything at once (script)

`scripts\build-all.bat` builds companion + APK (needs JDK 17 + SDK on PATH /
`JAVA_HOME` set). `tools\run-companion-tests.ps1` runs the no-phone companion
test (simulator + hook) end to end.
