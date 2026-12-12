# USB osu! Touch Controller for Android

Turn an Android phone into a two-key rhythm-game controller over a **physical
USB cable**: the first finger anywhere on the screen presses key 1, a second
finger presses key 2, and each finger releases only its own key. Default
bindings are **D / F** (presets for Z / X and full custom key pickers included).

```
┌──────────────────────────────┐  USB cable   ┌───────────────────────────────┐
│ Android phone                │  adb reverse │ Windows PC                    │
│  TouchSurfaceView            │◄────────────►│ Companion (WinForms)          │
│  PointerSlotTracker          │  16-byte     │  TCP 127.0.0.1:27183          │
│  AdbConnectionClient ────────┼── frames ───►│  KeyInjector (SendInput,      │
│  (connects to 127.0.0.1)     │              │   scan codes) → osu! etc.     │
└──────────────────────────────┘              └───────────────────────────────┘
```

No Wi-Fi, Bluetooth, LAN or internet transport is used anywhere. The only
socket is loopback-to-loopback, tunnelled inside the USB cable by ADB
(`adb reverse tcp:27183 tcp:27183`). See
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for why this architecture was
chosen (in short: stock Android cannot present itself as a USB HID keyboard
to an ordinary app — root + a gadget-capable kernel are required).

## Quick start

1. **Windows:** build/run the companion — `windows-companion\build.bat`, then
   run `windows-companion\UsbOsuTouchController.exe`. It runs
   `adb reverse tcp:27183 tcp:27183` for you.
2. **Phone:** enable USB debugging (Settings → System → Developer options),
   plug in a **data** USB cable, accept the debugging prompt, install the APK
   (`android-app\app\build\outputs\apk\debug\app-debug.apk` after building, or
   the copy in `dist\`), open it.
3. Press **START**. The whole screen is now the controller: first finger = D,
   second finger = F. Leave with **EXIT** or the Back key.

Full instructions: [docs/BUILD_AND_INSTALL.md](docs/BUILD_AND_INSTALL.md)
(including USB-debugging setup and how to build both halves from source).

## Screenshots

**Android — setup screen** (live USB round-trip distribution, bindings, START):

<img src="screenshots/android-setup.png" width="340" alt="Android setup screen showing USB connected, live RTT distribution, D/F bindings and the START button">

**Android — controller mode** (whole screen is the touch surface; slot indicator lights green while held):

<img src="screenshots/android-controller.png" width="340" alt="Android controller mode, idle">
<img src="screenshots/android-controller-pressed.png" width="340" alt="Android controller mode with first finger held, slot 1 lit">

**Windows companion** (live event log — real two-finger play in progress):

<img src="screenshots/windows-companion.png" width="760" alt="Windows companion window showing connected status, D/F bindings and DOWN/UP events being injected">

**Linux companion** (terminal output, stub backend driven by the phone simulator):

<img src="screenshots/linux-companion.png" width="760" alt="Linux companion terminal output showing HELLO bindings and DOWN/UP injection lines">

## Documentation

| Document | Contents |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | System design, threading, safety (no stuck keys), limitations |
| [docs/USB_HID_RESEARCH.md](docs/USB_HID_RESEARCH.md) | Why true USB-HID emulation needs root/kernel gadget support; why ADB reverse was chosen |
| [docs/OSU_TOUCH_RESEARCH.md](docs/OSU_TOUCH_RESEARCH.md) | How osu!standard and osu!mania handle multi-touch upstream, and what this app adopts |
| [docs/PROTOCOL.md](docs/PROTOCOL.md) | The 16-byte frame protocol, byte-for-byte |
| [docs/LATENCY.md](docs/LATENCY.md) | Measured latency (real phone over USB), how to reproduce the measurement |
| [docs/BUILD_AND_INSTALL.md](docs/BUILD_AND_INSTALL.md) | Build, install, USB debugging, daily-use checklist |
| [docs/TESTING.md](docs/TESTING.md) | Test coverage: unit tests, companion simulator, hook checker, on-device checks |

## Project layout

```
android-app/        Android Studio project (Kotlin, framework-only, no AndroidX)
  app/src/main/java/com/osutouch/usbcontroller/
    MainActivity.kt          setup screen + controller mode + lifecycle safety
    TouchSurfaceView.kt      full-screen touch surface (MotionEvent → tracker)
    PointerSlotTracker.kt    pointerId → slot assignment (pure, unit-tested)
    AdbConnectionClient.kt   persistent socket, writer/reader threads, PING/PONG
    Protocol.kt              16-byte frame codec (pure, unit-tested)
    KeyCatalog.kt            key label ↔ Windows VK code table
    SettingsStore.kt         SharedPreferences bindings (default D/F)
  app/src/test/              JVM unit tests (tracker + protocol)
windows-companion/  Windows companion (C# WinForms, .NET Framework 4.8)
  src/Program.cs             single-instance entry point
  src/MainForm.cs            status UI, bindings, adb controls, event log
  src/ConnectionServer.cs    loopback listener, frame parser, PING→PONG
  src/KeyInjector.cs         SendInput scan-code/VK injection, refcounts, release-all
  src/Protocol.cs            frame codec + resyncing stream parser (C# twin)
  src/KeyMap.cs              key label ↔ VK table (twin of KeyCatalog.kt)
  src/AdbHelper.cs           finds adb.exe, runs `adb reverse`
  build.bat                  builds with the csc.exe shipped with Windows
  UsbOsuTouchController.csproj  Visual Studio / dotnet build
linux-companion/    Linux companion + AppImage (Go, evdev/uinput keyboard)
  main.go / protocol.go / injector*.go   server + uinput/stub backends
  AppDir/             AppImage contents (AppRun, .desktop, icon, binary)
  packaging/mksqfs/   pure-Go squashfs packer + mode checker (Windows build)
  build-linux.sh      canonical Linux build (Go + appimagetool)
  build-appimage.ps1  Windows-side cross-compile + manual AppImage assembly
tools/
  phone-simulator.mjs        Node test client that plays the phone's role
  make-app-icon.ps1          generates the D/F app icon (.ico for Windows)
  make-android-icons.ps1     generates Android launcher icons from same art
  KeyHookChecker.cs          test-only low-level hook proving injection lands
  run-companion-tests.ps1    one-command companion+simulator+hook test
scripts/
  setup-adb-reverse.bat      manual `adb reverse` setup/teardown helpers
  build-all.bat              build companion + APK (needs JDK 17 + Android SDK)
dist/                prebuilt binaries from the reference build (rebuildable)
```

## Safety properties

- Phone disconnects, app pauses, or companion closes → **all keys released**
  (phone sends RELEASE_ALL and clears slot state; companion releases on any
  EOF/error and on shutdown).
- A third finger is tracked but unassigned — it never steals or inherits a
  key while held (mirrors osu!'s own touch mapper).
- Same key bound to both slots is reference-counted: pressed once, released
  when the last of the two fingers lifts.

## Verified on real hardware

Developed and tested against a Moto G Stylus (2025) on Android 16 over USB:
simultaneous two-finger D+F with independent release observed end-to-end, and
the app's own PING/PONG-over-USB round-trip displayed **1.9–5.5 ms** across
spot samples (full distribution: p50 2.6 ms RTT over 348 samples). Details
and caveats in [docs/LATENCY.md](docs/LATENCY.md).

## License

MIT — see [LICENSE](LICENSE). Prebuilt binaries for each release are
attached to the GitHub release; everything can also be rebuilt from source
(see [docs/BUILD_AND_INSTALL.md](docs/BUILD_AND_INSTALL.md)).
