#!/usr/bin/env node
// Probes the phone touchscreen's reporting rate directly from evdev while
// you tap/hold the screen. Run it, then touch the phone (any screen — the
// kernel reports before apps see it) for the duration of the capture:
//
//   node tools/probe-touch-rate.mjs [--seconds 30] [--adb <path-to-adb.exe>]
//
// It auto-detects the touch device (the one advertising ABS_MT_POSITION_X)
// via `getevent -lp`, streams `getevent -l` for N seconds, and reports:
//   - SYN_REPORT interval distribution  -> panel reporting period/rate
//   - count of touch down/up transitions seen in evdev
// This measures segment 1 (panel) only; adb-injected taps do NOT pass
// through evdev, so use real fingers.

import { spawn, execFileSync } from "node:child_process";

const args = process.argv.slice(2);
function opt(name, fallback) {
  const i = args.indexOf(name);
  return i >= 0 && args[i + 1] !== undefined ? args[i + 1] : fallback;
}
const SECONDS = Number(opt("--seconds", "30"));
const ADB =
  opt("--adb", "") ||
  process.env.ADB ||
  `${process.env.LOCALAPPDATA || ""}\\Android\\Sdk\\platform-tools\\adb.exe`;

// --- find touch device -------------------------------------------------------
let device = null;
try {
  const lp = execFileSync(ADB, ["shell", "getevent", "-lp"], { encoding: "utf8", timeout: 15000 });
  let current = null;
  for (const line of lp.split(/\r?\n/)) {
    const m = line.match(/add device \d+: (\S+)/);
    if (m) current = m[1];
    if (/ABS_MT_POSITION_X/.test(line) && current) device = current;
  }
} catch (e) {
  console.error(`failed to list input devices via ${ADB}: ${e.message}`);
  process.exit(2);
}
if (!device) {
  console.error("no touch device (ABS_MT_POSITION_X) found — is a phone connected via adb?");
  process.exit(2);
}
console.log(`touch device: ${device}`);
console.log(`capturing for ${SECONDS}s — TAP / HOLD the phone screen now…`);

const proc = spawn(ADB, ["shell", `getevent -l ${device}`], { stdio: ["ignore", "pipe", "pipe"] });

const synIntervals = []; // ms between SYN_REPORTs while streaming
let lastSyn = null;
let downs = 0;
let ups = 0;
let sawMotion = false;
let buf = "";

function handleLine(line) {
  const tsMatch = line.match(/\[\s*(\d+)\.(\d+)\]/);
  if (!tsMatch) return;
  const tMs = Number(tsMatch[1]) * 1000 + Number(tsMatch[2]) / 1000;
  if (/EV_SYN\s+SYN_REPORT/.test(line)) {
    if (lastSyn !== null) synIntervals.push(tMs - lastSyn);
    lastSyn = tMs;
  } else if (/ABS_MT_TRACKING_ID/.test(line)) {
    const val = line.trim().split(/\s+/).pop();
    if (val === "ffffffff") ups++;
    else { downs++; sawMotion = true; }
  } else if (/ABS_MT_PRESSURE|ABS_MT_POSITION|BTN_TOUCH/.test(line)) {
    sawMotion = true;
  }
}

proc.stdout.on("data", (chunk) => {
  buf += chunk.toString();
  let idx;
  while ((idx = buf.indexOf("\n")) >= 0) {
    handleLine(buf.slice(0, idx));
    buf = buf.slice(idx + 1);
  }
});
proc.stderr.on("data", () => {});

setTimeout(() => {
  try { proc.kill(); } catch (_) {}
  try { proc.stdout.destroy(); } catch (_) {}

  // Filter out idle gaps (no finger): report-period stats should use intervals
  // below 50 ms, which is where active reporting frames live.
  const active = synIntervals.filter((v) => v > 0 && v < 50).sort((a, b) => a - b);
  console.log(`\ntouch down transitions: ${downs}, up transitions: ${ups}`);
  if (!sawMotion) {
    console.log("no touch motion seen in evdev — did you touch the phone screen during capture?");
  }
  if (active.length < 10) {
    console.log(`too few active SYN_REPORT intervals (${active.length}) to estimate rate reliably.`);
    process.exit(1);
  }
  const n = active.length;
  const avg = active.reduce((a, b) => a + b, 0) / n;
  const pct = (p) => active[Math.min(n - 1, Math.ceil((p / 100) * n) - 1)];
  console.log(`active SYN_REPORT intervals: n=${n}`);
  console.log(
    `avg=${avg.toFixed(2)}ms p50=${pct(50).toFixed(2)}ms p95=${pct(95).toFixed(2)}ms ` +
      `min=${active[0].toFixed(2)}ms max=${active[n - 1].toFixed(2)}ms`
  );
  console.log(
    `implied reporting period ≈ p50 ${pct(50).toFixed(2)}ms → ≈${(1000 / pct(50)).toFixed(0)} Hz ` +
      `(average detection delay ≈ period/2 before firmware/app processing)`
  );
  process.exit(0);
}, SECONDS * 1000);
