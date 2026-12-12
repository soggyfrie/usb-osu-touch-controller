# Testing

## 1. Android unit tests (JVM, no device needed)

```bat
cd android-app
gradlew.bat :app:testDebugUnitTest
```

22 tests, all passing on the reference build:

- `PointerSlotTrackerTest` (11): first→slot0/second→slot1; the spec example
  (release first finger, second stays); rapid alternating taps same finger
  (×50) and alternating fingers (×25 cycles); third finger ignored **and not
  promoted** when a slot frees; freed-slot reuse by a *new* finger; duplicate
  DOWN / unknown UP ignored; all-up releases in slot order; pointerId reuse;
  silent clear on disconnect; slot lookup.
- `ProtocolTest` (5): round-trip, little-endian byte layout vectors,
  HELLO VK placement, bad-magic/short-buffer rejection, negative
  `nanoTime()` round-trip.
- `LatencyStatsTest` (6): empty/single-sample snapshots, known-distribution
  percentiles (p50/p95/sd), invalid-sample rejection, ring capacity,
  reset. Live distribution also visible on the app's setup screen and via
  `adb logcat -s UsbOsuLatency` (`tools/rtt-log-report.mjs` parses it).

HTML/JUnit reports land in `app\build\reports\tests\` /
`app\build\test-results\`.

## 2. Companion tests without a phone (automated)

Close the Android app first (the companion serves one client at a time —
with the phone connected, the simulator connects but receives no service).

```powershell
powershell -File tools\run-companion-tests.ps1
```

This builds the companion and `tools\KeyHookChecker.exe` (a test-only
low-level keyboard hook in a *separate* process), starts both, then runs
`tools\phone-simulator.mjs`, which plays the phone's role over loopback with
the same pointer→slot rules as the app:

1. rapid alternating taps (configurable cycles, 12 ms apart);
2. simultaneous two-finger hold, releasing only the first (second must stay);
3. very short 3 ms taps;
4. 600 ms two-finger long hold;
5. third-finger-ignored + freed-slot behaviour;
6. clean BYE/shutdown.

Pass criteria to eyeball in the output/logs:

- simulator exits 0 and prints PING/PONG stats;
- `windows-companion\companion.log` shows every DOWN/UP with
  `injected=True`, D = VK 0x44/scan 0x20, F = VK 0x46/scan 0x21;
- `tools\keyhook-checker.log` shows the same transitions as `injected=True`
  (flag 0x10) **from the other process** — i.e. real Windows key events, not
  just companion-internal state. In script 2 you should see D UP while F is
  still down.

## 3. On-device checks (phone connected)

With companion running and `adb reverse` set (companion does this):

| Check | How | Expected |
|---|---|---|
| Connect + bind | open app | green "connected", companion logs HELLO D/F, setup shows live RTT ~ms |
| Single taps | START, tap screen repeatedly | slot-1 indicator flashes green; companion logs DOWN/UP slot 0 |
| Two fingers | hold one finger, tap with another | indicators 1 and 2 both green; log shows slot0 DOWN, slot1 DOWN |
| Release-one-held | hold both, lift first | only indicator 1 goes dark; log: UP slot0 only; F/D key stays injected (check companion log or hook checker) |
| Rapid alternation | alternate fingers as fast as you can | no lost transitions in companion log (seq numbers contiguous apart from PINGs) |
| Very short taps / long holds | 50 ms taps; hold 5 s | clean pairs; no repeats |
| Exit releases | hold both fingers, press EXIT (or Back) with the other hand / second device | companion logs RELEASE_ALL; keys not stuck in game |
| Disconnect releases | hold a finger **and unplug USB** | companion logs disconnect + all keys released; game key not stuck |
| App backgrounded | hold finger, press Home | keys released (log shows UP/RELEASE_ALL) |
| Reconnect | replug / reopen app | reconnects automatically ≤ ~1 s; fresh HELLO with current bindings |
| Preset/swap/custom | change bindings in Settings (also mid-controller via disconnect→setup) | next HELLO in companion log carries the new VKs; indicators relabel |
| No-network sanity | phone in airplane mode, USB debugging still on | everything still works (proves USB-only transport) |

`adb shell input tap x y` and `adb shell input motionevent DOWN x y` /
`... UP x y` can drive single-pointer checks without touching the phone;
simultaneous two-finger checks need real fingers (or the simulator's
script 2/4/5 against the companion, which proves the PC half).

## 4. Reference results (this repo's verification run)

- JVM: 16/16 tests pass. APK builds; companion builds with both `build.bat`
  and the .csproj definition.
- Companion+simulator+hook: all scripted sequences injected correctly;
  hook process observed scan-code D (0x20) / F (0x21) transitions including
  D-up-while-F-held. Loopback PING/PONG avg 0.43 ms (n=17).
- Real phone (Moto G Stylus 2025, Android 16) over USB: app connected via
  adb reverse, HELLO D/F received; physical two-finger play produced
  pointer0/slot0 and pointer1/slot1 DOWN/UP pairs with independent release
  in the companion log, all `injected=True`; app-measured USB round-trip
  spot samples 1.9–5.5 ms. (See LATENCY.md for what these numbers do/don't
  include.)
