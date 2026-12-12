# USB transport research: HID vs ADB

Question: can an ordinary (unmodified, unrooted) Android app make the phone
enumerate on the PC as a **USB HID keyboard**, so no companion software is
needed? Short answer: **no** — not with public Android APIs on a stock phone.
The evidence:

## USB roles on Android

- `UsbManager` / USB host mode: the **phone is the host**, polling attached
  peripherals (keyboards, cameras, …). This is for devices plugged *into*
  the phone. It cannot make the phone itself appear as a device to a PC.
- USB accessory mode (AOA): the **external hardware is the host** and the
  phone is the accessory. AOA v2 even proxies HID reports — but in the
  direction PC → phone (the PC acts as a virtual keyboard/mouse *for* the
  phone). Again, the phone does not enumerate as a HID device on the PC.
- Device/gadget mode (phone as USB peripheral — the mode used for MTP/ADB):
  what functions the phone advertises is decided by the kernel USB gadget
  stack and vendor configuration (`configfs` gadget tree, FunctionFS/‌f_hid),
  not by apps. Ordinary apps have no API to add a HID function, change
  descriptors, or write HID reports. Trying to use `/config/usb_gadget` or
  `/dev/hidg*` from an app fails on stock builds (no permission, SELinux
  denies, and on many devices the gadget/configfs HID function
  (`CONFIG_USB_CONFIGFS_F_HID`) isn't even compiled in).

## What true HID emulation actually requires

Projects that turn phones into real USB keyboards (e.g. Android HID Client,
android-keyboard-gadget, USB Gadget Tool) all state the same prerequisites:

- **Root** (Magisk/KernelSU) — to write the configfs gadget tree and, in the
  HID-client case, to patch SELinux policy live.
- A kernel with **USB gadget + configfs HID function** support and a USB
  device-mode controller exposed to the OS.
- Device-specific testing (the reference implementations were tested on a
  handful of rooted devices, e.g. Pixel 5 / Android 14 — not "any phone").

Root alone is insufficient if the kernel lacks the HID gadget function, and
none of it is available to a sideloaded APK on a stock phone. That rules out
"/dev/hidg keyboard" for this project's "works on an ordinary phone" goal.

## Options considered

| Transport | Needs root? | Needs PC software? | Latency | Verdict |
|---|---|---|---|---|
| USB HID gadget (f_hid) | **Yes** + kernel support | No | ~1 ms poll | Rejected: impossible on stock phones |
| USB accessory (AOA) bulk | No | Yes (PC must be AOA host, custom driver behaviour) | low | Rejected: PC-side AOA host is non-standard on Windows; phone still not a keyboard |
| ADB socket (`adb reverse`) | No | Yes (companion) | measured 1.9–5.5 ms RTT (LATENCY.md) | **Chosen** |
| ADB `input keyevent` shell injections | No | adb only | high & shell-bound | Rejected: one `input` process per key event is orders of magnitude too slow/jittery for streaming play |
| Wi-Fi / Bluetooth / LAN | No | Yes | variable, network-dependent | Rejected by requirements (USB-only) |
| USB tethering + LAN socket | No | Yes | low-ish | Rejected: violates USB-only spirit, exposes a LAN listener, tethering UX varies by OEM |

## Chosen design: ADB reverse

```
phone app ──TCP──► 127.0.0.1:27183 (phone) ──adbd over USB──► 127.0.0.1:27183 (PC companion) ──SendInput──► osu!
```

- `adb reverse` is the right direction (vs `adb forward`): the phone is the
  event producer, so it should initiate the persistent connection; the PC
  just listens. With `forward`, the PC would have to guess/retry connecting
  *into* the phone, and the phone would need a listening socket.
- The tunnel rides on adbd, which is exactly the channel that is already
  authenticated by USB debugging authorisation. No new attack surface: the
  companion binds loopback only.
- Persistent single connection, `TCP_NODELAY`, raw unbuffered writes: the
  measured USB round-trip is ≈2–6 ms, of which the actual USB transfer is a
  small fraction; the rest is adbd/socket/threading overhead. See
  LATENCY.md for measured numbers and what's included in them.

## Consequence worth knowing

Because injection happens in software on the PC (`SendInput`), the phone
works from the moment Windows is logged in and the companion runs — but not
in BIOS/UEFI setup or at a password prompt before logon. For rhythm-game
play (the goal here) that trade-off is fine, and it's the standard one made
by every unmodified-phone USB keyboard app.
