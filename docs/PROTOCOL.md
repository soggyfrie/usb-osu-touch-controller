# Wire protocol (v1)

Transport: one persistent TCP connection from the phone to `127.0.0.1:27183`,
forwarded to the Windows companion over USB by `adb reverse`. The companion
listens on PC loopback; the phone dials its own loopback.

## Framing

Every message is exactly **16 bytes, little-endian**. There is no length
prefix and no delimiter: fixed-size frames let both sides parse a byte
stream with a tiny resync rule (scan for the magic byte if misaligned —
implemented in the companion's `FrameParser`; the phone only ever receives
PONGs in reply to its own PINGs, always frame-aligned).

| Offset | Size | Type | Meaning |
|---|---|---|---|
| 0 | 1 | u8 | magic `0x4F` ('O') |
| 1 | 1 | u8 | message type (below) |
| 2 | 1 | u8 | pointerId — or per-type meaning |
| 3 | 1 | u8 | slot — or per-type meaning |
| 4 | 4 | u32 | sequence number |
| 8 | 8 | i64 | sender timestamp (`System.nanoTime()` on the phone) |

## Message types

| Type | Value | Direction | Bytes 2 / 3 | Seq | Timestamp (8–15) |
|---|---|---|---|---|---|
| DOWN | 1 | phone → PC | Android pointerId / slot (0 or 1) | increments per frame | touch dispatch time |
| UP | 2 | phone → PC | Android pointerId / slot | increments | touch dispatch time |
| HELLO | 3 | phone → PC | **primary VK code / secondary VK code** | protocol version (1) | connect/settings-change time |
| PING | 4 | phone → PC | 255 / 255 | increments (echoed) | send time |
| PONG | 5 | PC → phone | 255 / 255 (copied from PING) | copied from PING | copied from PING |
| RELEASE_ALL | 6 | phone → PC | 255 / 255 | increments | send time |
| BYE | 7 | phone → PC | 255 / 255 | increments | send time |

Notes:

- **Sequence numbers** are per-connection, starting at 1, incremented for
  every phone-sent frame except HELLO (which carries the protocol version in
  that field instead). They let a receiver/tester detect drops or reordering;
  TCP itself guarantees order and delivery while the connection lives.
- **PONG echoes the PING timestamp verbatim**, so the phone computes
  round-trip time on its own monotonic clock:
  `rtt = nanoTime() − pong.timestampNs`. No cross-device clock sync needed.
- DOWN/UP timestamps use the same phone clock; the companion logs its own
  PC receive time next to each event (different clocks — only *intervals*
  are comparable across the link, never absolute differences).
- HELLO is sent immediately after connect (preceded by RELEASE_ALL) and
  again whenever bindings change in the app's settings. VK codes are single
  bytes (all standard VKs used here are ≤ 0xFF).
- Unknown types are logged and ignored by the companion, so a future v2
  frame type cannot wedge a v1 companion mid-stream (framing stays aligned
  because frames are fixed-size).

## Worked example (DOWN, slot 0, pointer 7, seq 42, ts 1_000_000)

```
4F 01 07 00 2A 00 00 00 40 42 0F 00 00 00 00 00
│  │  │  │  └─ seq 42 LE ─┘ └─ ts 1,000,000 LE ─┘
│  │  │  └─ slot 0
│  │  └─ pointerId 7
│  └─ type DOWN (1)
└─ magic 'O'
```

Reference implementations: `Protocol.kt` (Android) and `Protocol.cs`
(companion) — byte-identical layout, both unit/bench-tested against the
vectors above (`07 00`, `2A 00 00 00`, … appear in `ProtocolTest.kt`).
