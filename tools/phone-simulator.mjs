#!/usr/bin/env node
// Simulates the Android phone speaking the USB-controller protocol to the
// Windows companion, so the companion (and its key injection) can be tested
// with no phone attached:
//
//   node tools/phone-simulator.mjs [--host 127.0.0.1] [--port 27183]
//                                  [--vk0 0x44] [--vk1 0x46] [--cycles 20]
//
// It implements the same pointer->slot rules as the Android app
// (PointerSlotTracker.kt): first finger = slot 0, second = slot 1, extra
// fingers tracked-but-unassigned, no promotion on release. It then plays a
// deterministic script (rapid alternation, simultaneous holds, very short
// taps, long holds, a disconnect mid-hold) and measures PING/PONG round-trip
// times against the companion. Verify the companion side in
// windows-companion/companion.log.
//
// NOTE: PING/PONG from this script measures PC<->companion loopback only.
// The real USB round-trip is measured by the Android app (shown on its
// screen) and by pointing this script at a companion through an adb-reverse
// tunnel to a phone-side counterpart -- see docs/LATENCY.md.

import net from "node:net";

const args = process.argv.slice(2);
function opt(name, fallback) {
  const i = args.indexOf(name);
  return i >= 0 && args[i + 1] !== undefined ? args[i + 1] : fallback;
}
const HOST = opt("--host", "127.0.0.1");
const PORT = Number(opt("--port", "27183"));
const VK0 = Number(opt("--vk0", "0x44"));
const VK1 = Number(opt("--vk1", "0x46"));
const CYCLES = Number(opt("--cycles", "20"));

const TYPE = { DOWN: 1, UP: 2, HELLO: 3, PING: 4, PONG: 5, RELEASE_ALL: 6, BYE: 7 };

function encode(type, pointerId, slot, seq, tsNs) {
  const b = Buffer.alloc(16);
  b[0] = 0x4f;
  b[1] = type;
  b[2] = pointerId & 0xff;
  b[3] = slot & 0xff;
  b.writeUInt32LE(seq >>> 0, 4);
  b.writeBigInt64LE(BigInt(tsNs), 8);
  return b;
}
function decode(buf) {
  if (buf.length < 16 || buf[0] !== 0x4f) return null;
  return {
    type: buf[1],
    pointerId: buf[2],
    slot: buf[3],
    seq: buf.readUInt32LE(4),
    tsNs: buf.readBigInt64LE(8),
  };
}
const nowNs = () => Number(process.hrtime.bigint());
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// --- pointer -> slot tracker (mirror of PointerSlotTracker.kt) --------------
const slotOwner = [-1, -1];
const assigned = new Map();
const unassigned = new Set();
function ptrDown(pid) {
  if (assigned.has(pid) || unassigned.has(pid)) return -1;
  const slot = slotOwner.indexOf(-1);
  if (slot === -1) { unassigned.add(pid); return -1; }
  slotOwner[slot] = pid; assigned.set(pid, slot); return slot;
}
function ptrUp(pid) {
  const slot = assigned.get(pid);
  if (slot !== undefined) {
    assigned.delete(pid); slotOwner[slot] = -1; return slot;
  }
  unassigned.delete(pid); return -1;
}

// --- RTT measurement -----------------------------------------------------------
const rtts = [];
const pendingPings = new Map(); // seq -> send time (performance.now ms)
let seqCounter = 1;

function stats(samples) {
  if (samples.length === 0) return "no samples";
  const s = [...samples].sort((a, b) => a - b);
  const sum = s.reduce((a, b) => a + b, 0);
  const mean = sum / s.length;
  const sd = Math.sqrt(s.reduce((a, b) => a + (b - mean) ** 2, 0) / s.length);
  const pct = (p) => s[Math.min(s.length - 1, Math.floor((p / 100) * s.length))];
  return [
    `n=${s.length}`,
    `avg=${mean.toFixed(3)}ms`,
    `min=${s[0].toFixed(3)}ms`,
    `p50=${pct(50).toFixed(3)}ms`,
    `p95=${pct(95).toFixed(3)}ms`,
    `max=${s[s.length - 1].toFixed(3)}ms`,
    `jitter(sd)=${sd.toFixed(3)}ms`,
  ].join(" ");
}

// --- main ------------------------------------------------------------------------
const socket = net.createConnection(PORT, HOST);
let recvBuf = Buffer.alloc(0);
socket.on("data", (chunk) => {
  recvBuf = Buffer.concat([recvBuf, chunk]);
  while (recvBuf.length >= 16) {
    if (recvBuf[0] !== 0x4f) { recvBuf = recvBuf.subarray(1); continue; }
    const f = decode(recvBuf.subarray(0, 16));
    recvBuf = recvBuf.subarray(16);
    if (f && f.type === TYPE.PONG) {
      const sent = pendingPings.get(f.seq);
      if (sent !== undefined) {
        rtts.push(performance.now() - sent);
        pendingPings.delete(f.seq);
      }
    }
  }
});
socket.on("error", (e) => {
  console.error(`connection error: ${e.message}`);
  process.exit(2);
});

function send(type, pointerId, slot, tsNs = nowNs()) {
  const seq = seqCounter++;
  socket.write(encode(type, pointerId, slot, seq, BigInt(tsNs)));
  return seq;
}
function ping() {
  const seq = seqCounter++;
  pendingPings.set(seq, performance.now());
  socket.write(encode(TYPE.PING, 255, 255, seq, BigInt(nowNs())));
}
async function tap(pid, holdMs) {
  const slot = ptrDown(pid);
  if (slot >= 0) send(TYPE.DOWN, pid, slot);
  await sleep(holdMs);
  const upSlot = ptrUp(pid);
  if (upSlot >= 0) send(TYPE.UP, pid, upSlot);
}

socket.on("connect", async () => {
  const pingTimer = setInterval(ping, 100);
  try {
    console.log(`connected to companion at ${HOST}:${PORT}`);
    // HELLO carries VK codes in pointerId/slot bytes; seq = protocol version.
    socket.write(encode(TYPE.HELLO, VK0, VK1, 1, BigInt(nowNs())));
    await sleep(150);

    console.log(`script 1: rapid alternating taps (${CYCLES} cycles, 12ms apart)…`);
    for (let i = 0; i < CYCLES; i++) {
      await tap(10, 12);
      await tap(20, 12);
    }

    console.log("script 2: simultaneous two-finger hold, release first only…");
    send(TYPE.DOWN, 10, ptrDown(10));
    await sleep(30);
    send(TYPE.DOWN, 20, ptrDown(20));
    await sleep(120);
    send(TYPE.UP, 10, ptrUp(10)); // slot 1 (second finger) must stay held
    await sleep(120);
    send(TYPE.UP, 20, ptrUp(20));

    console.log("script 3: very short taps (3ms) same finger…");
    for (let i = 0; i < 15; i++) await tap(7, 3);

    console.log("script 4: long holds (both fingers, 600ms)…");
    send(TYPE.DOWN, 10, ptrDown(10));
    send(TYPE.DOWN, 20, ptrDown(20));
    await sleep(600);
    send(TYPE.UP, 10, ptrUp(10));
    send(TYPE.UP, 20, ptrUp(20));

    console.log("script 5: third finger ignored, then freed-slot reuse…");
    send(TYPE.DOWN, 10, ptrDown(10)); // slot 0
    send(TYPE.DOWN, 20, ptrDown(20)); // slot 1
    const third = ptrDown(30);        // -1: tracked, unassigned
    console.log(`  third finger slot=${third} (expected -1)`);
    send(TYPE.UP, 10, ptrUp(10));     // frees slot 0; finger 30 must NOT promote
    await sleep(60);
    send(TYPE.UP, 30, ptrUp(30));     // silent
    send(TYPE.UP, 20, ptrUp(20));

    await sleep(400); // let final pings land
    clearInterval(pingTimer);
    if (rtts.length === 0) {
      console.log(
        "WARNING: no PONGs received. The companion serves ONE client at a " +
          "time — if the Android app/phone is currently connected, close the " +
          "app (or unplug USB) and run the simulator again."
      );
    }
    console.log(`PING/PONG round-trip: ${stats(rtts)}`);
    send(TYPE.BYE, 255, 255);
    socket.end();
    setTimeout(() => process.exit(rtts.length > 0 ? 0 : 1), 150);
  } catch (e) {
    clearInterval(pingTimer);
    console.error(e);
    process.exit(1);
  }
});
