# Linux companion + AppImage

Linux build of the PC-side companion: same protocol, same semantics as the
Windows app (phone bindings win via HELLO, all keys released on
disconnect/shutdown), injecting keys as a **virtual evdev keyboard** via
`/dev/uinput` — games reading evdev/SDL see a real keyboard device.

Implemented in Go (standard library only, static binary, no cgo).

## Run the AppImage

```bash
chmod +x UsbOsuTouchController-x86_64.AppImage
./UsbOsuTouchController-x86_64.AppImage
# test key injection without a virtual device first:
./UsbOsuTouchController-x86_64.AppImage --backend stub
```

Requirements on the Linux host:

- `adb` (Android platform-tools) in PATH for the automatic
  `adb reverse tcp:27183 tcp:27183` tunnel — or run it yourself.
- Write access to `/dev/uinput` for real key injection. Typical Ubuntu:
  add yourself to the `input` group (`sudo usermod -aG input $USER`,
  re-login) — `/dev/uinput` is usually `root:input 0660`. Without it the
  companion falls back to the stub backend (logs only) and says so.
- FUSE to mount the AppImage (most desktops have it; if not,
  `./UsbOsuTouchController-x86_64.AppImage --appimage-extract-and-run`
  also works).

Flags: `--port 27183`, `--backend auto|uinput|stub`, `--no-adb`,
`--log <path>` (default `~/.local/state/usb-osu-touch-companion/companion-linux.log`).

Then: connect the phone by USB with USB debugging on, open the Android app,
press START. Logs print to the terminal: `HELLO … Key1=D … Key2=F`,
`DOWN … injected=true`, etc. Ctrl+C releases all keys and exits cleanly.

Wayland note: because injection is a real evdev device (not XTest),
Wayland/SDL games receive the keys natively.

## Build it yourself

On Linux (canonical route):

```bash
./build-linux.sh   # go build + appimagetool (installs nothing; needs Go + appimagetool)
```

On Windows (how the shipped AppImage was produced — no Linux toolchain
needed for the Go binary, `GOOS=linux` cross-compile):

```powershell
powershell -File .\build-appimage.ps1
```

That script cross-compiles the static Linux binary, packs `AppDir/` into a
squashfs with the pure-Go packer in `packaging/mksqfs`, and assembles a
type-2 AppImage (official runtime ELF + squashfs) with
`build-appimage.mjs`. Layout was validated against a reference
appimagetool-produced AppImage (squashfs at exactly the runtime size,
relative superblock offsets, `AI\x02` magic), the payload re-extracts
byte-identically, and exec bits (`AppRun`, binary = 0755) were verified
with the accompanying pure-Go reader (`packaging/mksqfs/checkmodes`).
It was not executable-tested on a live Linux desktop in the Windows build
environment (no Linux host available there) — if `./AppImage` misbehaves on
your distro, `./AppImage --appimage-extract` exposes the plain AppDir, and
the extracted `usr/bin/usb-osu-touch-companion` binary runs standalone.

## Tests

```bash
go test ./...   # protocol + keymap + injector refcount logic (runs anywhere)
```

`--backend stub` plus `../tools/phone-simulator.mjs` exercises the full
receive → inject-log path with no hardware.
