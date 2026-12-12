# Latency: measured, not advertised

## What is measured where

End-to-end "finger lands → key event exists in Windows" spans four segments:

1. **Touchscreen → app**: Android dispatches the MotionEvent to the app.
   (Panel scan + firmware + input pipeline; device-dependent, typically a
   few ms at 120 Hz-class touch sampling. Not measurable from inside the app
   on stock Android beyond `MotionEvent.eventTime` vs dispatch time, and it
   is the largest uncontrolled term in any such setup.)
2. **App → companion (USB)**: the PING/PONG round trip over the adb-reverse
   tunnel, measured by the phone on its own clock and shown live on the
   phone screen ("USB round-trip: X ms" on setup, "USB RTT X ms" in
   controller mode). The phone PINGs every 500 ms.
3. **Companion receive → injection**: frame parse + `SendInput`. Bounded by
   the companion log vs an independent hook observer (below): ≤ ~1 ms.
4. **Windows → game**: whatever the game does with the injected event
   (osu! polls input every frame; at a 240 Hz+ frame rate that's ≤ ~4 ms of
   frame quantization — the same quantization a physical keyboard faces).

Segments 2+3 are the part this project controls, and segment 2 is directly
measured. Segment 1 dominates and is common to every phone-as-controller
design (including native osu! on the phone itself).

## Measured numbers (reference hardware)

Moto G Stylus (2025), Android 16 (API 36), USB cable, companion on Windows 11.
Spot readings of the phone's own PING/PONG display during live use:

| Sample | USB round-trip (ms) |
|---|---|
| setup screen | 3.9 |
| controller mode | 3.1 |
| setup screen | 5.5 |
| controller mode | 1.9 |
| controller mode | 2.3 |

So the USB transport round trip was **≈2–6 ms (one-way ≈1–3 ms)** in these
spot samples.

### Full distribution (3-minute capture, instrumented build)

The app now records every PING/PONG sample (`LatencyStats`: live p50/p95
readout on the setup screen; per-sample `adb logcat -s UsbOsuLatency`
lines parsed independently by `tools/rtt-log-report.mjs`). Steady-state
capture over the same phone/USB/companion, controller active with scripted
taps mixed in — **348 samples over 174 s**:

| avg | min | p50 | p90 | p95 | p99 | max | jitter (sd) |
|---|---|---|---|---|---|---|---|
| 2.89 ms RTT | 1.01 | 2.64 | 4.02 | 4.51 | 6.49 | 7.89 | 0.95 ms |

One-way estimate (RTT/2): **avg 1.44 ms, p95 2.25 ms**. The app's own
onboard stats over 400 samples agreed (avg 3.02, p50 2.62, p95 4.56) except
for a single 69.7 ms outlier early in the process lifetime (startup
contention window, before the capture) — the steady-state distribution has
no such spikes: worst of 348 was 7.9 ms.

Interpretation: the adb tunnel is *tight*, not spiky — median 2.6 ms RTT
with a thin tail. The remaining theoretical headroom in this segment
(observed floor ~1.0 ms RTT) is on the order of **0.5–1 ms one-way**, and
the touchscreen scan segment (next section) is expected to dominate what's
left. Optimising further is diminishing-returns territory.

### Touchscreen reporting rate (segment 1)

`tools/probe-touch-rate.mjs` streams raw evdev (`getevent -l` on the touch
device, `/dev/input/event10` on the reference phone) and reports the
SYN_REPORT interval distribution while you tap/hold the screen:

```bat
node tools\probe-touch-rate.mjs --seconds 30
:: then tap/hold the phone for 30 seconds
```

Script validated (device auto-detection, streaming, empty-window handling);
run it with real fingers during the window to get your panel's period —
adb-injected taps bypass evdev and will not show up.

PC-side processing, measured with the Node simulator against the companion
plus the independent `KeyHookChecker` (separate process, low-level keyboard
hook): for injected D/F events, the hook observer's timestamp matched the
companion's receive/injection log timestamp within the 1 ms resolution of
both logs, i.e. **receive → injected-and-visible ≈ ≤1–2 ms on loopback**,
including the hook's own dispatch. Simulator PING/PONG on PC loopback
(no USB, no phone): avg 0.43 ms, p50 0.20 ms, max 2.6 ms (n=17) — this
isolates companion+OS socket overhead from the USB tunnel.

Real-device event evidence (companion log, physical two-finger play):
pointer 0 DOWN (slot 0 → D) and pointer 1 DOWN (slot 1 → F) 23 ms apart,
independently released — no dropped, merged or reordered transitions.

## How to measure on your setup

1. **Transport RTT (the headline number):** connect phone + companion, open
   the app. The setup screen shows "USB round-trip" updating every 500 ms.
   Note min/typical/max over a minute of play. In controller mode the same
   value is in the bottom-left corner.
2. **Companion processing:** run `tools\run-companion-tests.ps1` (builds the
   hook checker, starts companion + hook + simulator). Compare timestamps
   for the same event in `windows-companion\companion.log` vs
   `tools\keyhook-checker.log`.
3. **Simulator transport stats:** `node tools\phone-simulator.mjs` prints
   PING/PONG stats (avg/p50/p95/max/jitter). Pointed at a loopback companion
   it measures PC-side overhead only — say so in any report; do not present
   it as USB latency.
4. **Full end-to-end (visual):** the gold standard is a high-speed camera
   filming fingertip + PC screen (osu! key overlay) — it captures segments
   1–4 including the game. If you measure this way, report camera fps as
   your resolution limit.

## Jitter notes

- The adb tunnel is a stream socket carried over USB bulk transfers via
  adbd; its scheduling quanta are the main jitter source (hence the
  1.9–5.5 ms spread above rather than a single figure). A direct
  manufacturer USB cable (not a hub, not a charge-only cable) minimises
  retries.
- DOWN and UP frames are never coalesced with application-level delays:
  each touch dispatches one 16-byte write immediately from the writer
  thread. If you see added latency, first suspects are (a) phone CPU/power
  saving throttling the app socket thread, (b) a USB hub, (c) the game
  running at a low frame rate (segment 4).
