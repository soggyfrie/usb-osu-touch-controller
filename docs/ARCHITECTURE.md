# Architecture

## Why ADB reverse + a Windows companion

A stock, unmodified Android phone cannot act as a USB HID keyboard for an
ordinary app: presenting a HID interface is a kernel USB-*gadget* function
(configfs/FunctionFS), gated by root, SELinux policy and vendor kernel config.
`UsbManager` on Android is the *host* side (the phone polls attached devices);
accessory mode reverses the roles but still makes the **PC the host** and the
phone a peripheral speaking AOA bulk transfers — it does not turn the phone
into a keyboard the PC enumerates. Full investigation:
[USB_HID_RESEARCH.md](USB_HID_RESEARCH.md).

The reliable unmodified-phone design is therefore:

1. Phone app opens a TCP socket to **itself** at `127.0.0.1:27183`.
2. `adb reverse tcp:27183 tcp:27183` (run by the companion, needs adb +
   USB debugging) makes adbd forward that loopback port through the USB
   cable to the Windows companion listening on the PC's `127.0.0.1:27183`.
3. The companion converts DOWN/UP events into real Windows key events with
   `SendInput` (scan codes by default).

Every byte travels inside the USB cable. The TCP socket is loopback on both
ends; there is no LAN/Wi-Fi/Bluetooth/internet hop. (The Android manifest's
`INTERNET` permission exists only because Android requires it to open even a
loopback socket; the app never touches a network interface. A reviewer can
verify with `adb shell dumpsys connectivity` / by enabling airplane mode —
with USB debugging still available via cable, everything keeps working,
because airplane mode does not affect the USB/adb path. Note: some OEMs block
adb while in certain USB modes; use a data cable and "File transfer / ADB"
USB mode if prompted.)

## Android app

`MainActivity` hosts two modes in one activity:

- **Setup screen** — connection status, measured USB round-trip, current
  bindings, START, and a settings panel (D/F and Z/X presets, custom key
  pickers for both slots, Swap, Reset to D/F). Settings persist in
  SharedPreferences.
- **Controller mode** — setup hidden, `TouchSurfaceView` fills the display,
  screen kept on (`FLAG_KEEP_SCREEN_ON`), system bars hidden (immersive,
  transient-by-swipe). Small read-only overlays show connection state, the
  two slot indicators (key label + green when held) and the latest RTT. The
  only touch-interactive element is the small **EXIT** button in the top-end
  corner (≈48 dp dead zone, outside the play area you will use); the Back
  key also exits.

### Touch → slot assignment (`PointerSlotTracker`)

Position is ignored. Android `pointerId`s are tracked in down-order:

| Situation | Result |
|---|---|
| Finger down, slot 0 free | owns slot 0 → `DOWN slot0` |
| Finger down, slot 0 busy, slot 1 free | owns slot 1 → `DOWN slot1` |
| Finger down, both busy | tracked-but-unassigned; no events; **not promoted** later |
| Finger up (assigned) | `UP` for its slot only; other finger unaffected |
| Finger up (unassigned/unknown) | silent no-op |
| Duplicate DOWN for a tracked pointer | ignored |
| `ACTION_CANCEL` / pause / exit | all assigned slots released, in slot order |
| Disconnect | state cleared silently (companion already released on EOF) |

This is the same model as osu!'s `OsuTouchInputMapper` (first active touch →
LeftButton, next → RightButton, later touches tracked with no action, release
affects only that touch) — see [OSU_TOUCH_RESEARCH.md](OSU_TOUCH_RESEARCH.md).
`ACTION_MOVE` is deliberately a no-op: with position-independent slots there
is nothing to send, and skipping move handling/redraws keeps dispatch cheap.

### Threading & latency choices (phone)

- Touch callbacks run on the UI thread but only do: tracker update + enqueue
  a tiny event object. They never touch the socket.
- A dedicated **writer thread** owns the socket: blocking-queue poll with
  50 ms timeout (so idle PINGs every 500 ms interleave), raw
  `Socket.getOutputStream()` (no buffered wrapper to flush-delay through),
  `TCP_NODELAY` on.
- A **reader thread** assembles 16-byte PONGs and computes RTT from the
  echoed `System.nanoTime()` stamp on the phone's own clock.
- Reconnect loop (750 ms backoff): on every (re)connect the queue is cleared,
  then `RELEASE_ALL` + `HELLO` (with current bindings) are sent first, so the
  companion always starts from a clean, correctly-bound state.
- Queue is bounded (256) with drop-oldest on overflow — a wedged companion
  must never turn into unbounded lag or a blocked UI thread. In practice the
  queue never holds more than a frame or two.
- `requestUnbufferedDispatch(event)` is called per touch event so Android
  does not coalesce down/up transitions to vsync.
- No animations, no redraws on the surface (static background; indicators are
  overlay TextViews recolored on slot change only).

## Windows companion

- **Server** (`ConnectionServer`): `TcpListener` on loopback only, one phone
  client at a time, `NoDelay` + keepalive. A resyncing frame parser tolerates
  partial reads. PINGs are answered **inline on the reader thread** (PONG
  echoes seq + phone timestamp verbatim) so latency replies never queue
  behind UI work. All other frames are raised to the UI layer.
- **Injector** (`KeyInjector`): `SendInput` with `KEYEVENTF_SCANCODE` and the
  scan code from `MapVirtualKeyEx(VK, MAPVK_VK_TO_VSC_EX, en-US)`. Scan codes
  are what DirectInput/raw-input games (osu!) consume, and they make "D" mean
  the physical D *position* on any layout. Extended keys (arrows) also get
  `KEYEVENTF_EXTENDEDKEY`. A "virtual-key" fallback mode exists for ordinary
  desktop apps that prefer VKs. Per-VK reference counting handles the
  both-slots-same-key case. `ReleaseAll()` is idempotent and called on:
  RELEASE_ALL/BYE frames, client EOF/error, and form closing.
- **Bindings precedence**: the phone is source of truth while connected. Its
  HELLO frame updates the companion's effective VKs (and dropdowns)
  immediately. The companion's dropdowns are the defaults used before any
  phone connects (e.g. for the hold-test buttons / simulator). Changing a
  dropdown mid-session changes the effective binding until the phone's next
  HELLO (reconnect or a phone-side settings change).
- **ADB setup** (`AdbHelper`): finds `adb.exe` (beside the companion,
  `$ANDROID_HOME`/`$ANDROID_SDK_ROOT`, `%LOCALAPPDATA%\Android\Sdk\platform-tools`,
  PATH) and runs `adb reverse`. Buttons for setup / remove / `adb devices`.
- **No admin needed**: manifest is `asInvoker`. Caveat: Windows UIPI blocks
  injection into *elevated* processes — run osu! at normal integrity
  (its default) so the non-elevated companion can inject into it.
- Single-instance mutex; event log on screen and in `companion.log` beside
  the exe (timestamps to the millisecond, used by the test tooling).

## Failure behaviour matrix

| Failure | Phone behaviour | Companion behaviour | Keys left held? |
|---|---|---|---|
| USB cable pulled / adb dies | socket error → slot state cleared, reconnect loop | EOF → `ReleaseAll()` | No |
| App paused (notification, home) | slots released + RELEASE_ALL sent | RELEASE_ALL → release | No |
| App killed / crashes | (process gone) socket closes | EOF → `ReleaseAll()` | No |
| Companion closed mid-hold | write fails → reconnect loop; local slots cleared on disconnect callback | closing → `ReleaseAll()` | No |
| Finger 3+ touches | tracked unassigned, silent | — | No extra keys |
| Same VK on both slots | both slots send events | refcount: one press, release on last lift | No |
| Duplicate DOWN / stray UP | tracker ignores | injector also guards double-press | No |

## Limitations

- Works only while Windows is booted and the companion runs (no BIOS/login
  screen typing — that would need true HID; see USB_HID_RESEARCH.md).
- Screen-edge gesture navigation can still transiently show system bars in
  immersive mode on some devices; the EXIT button and Back always work.
- One phone per companion instance (by design).
- The `adb reverse` tunnel adds a few ms (measured in LATENCY.md); it is the
  price of working on an unmodified phone over USB.
