#!/usr/bin/env node
// Parses an adb logcat capture containing UsbOsuLatency samples
// ("rtt_ms=3.412") and prints distribution statistics, independently of the
// app's own onboard math (cross-check).
//
//   adb logcat -c
//   adb logcat -s UsbOsuLatency:D *:S   > rtt-capture.log   (let it run while connected)
//   node tools/rtt-log-report.mjs rtt-capture.log

import fs from "node:fs";

const file = process.argv[2];
if (!file) {
  console.error("usage: node tools/rtt-log-report.mjs <logcat-file>");
  process.exit(2);
}
const text = fs.readFileSync(file, "utf8");
const samples = [];
for (const m of text.matchAll(/rtt_ms=([0-9]+\.[0-9]+)/g)) {
  samples.push(Number(m[1]));
}
if (samples.length === 0) {
  console.log("no rtt_ms samples found — is the app connected and pinging (2/s)?");
  process.exit(1);
}
samples.sort((a, b) => a - b);
const n = samples.length;
const sum = samples.reduce((a, b) => a + b, 0);
const avg = sum / n;
const sd = Math.sqrt(samples.reduce((a, b) => a + (b - avg) ** 2, 0) / n);
const pct = (p) => samples[Math.min(n - 1, Math.ceil((p / 100) * n) - 1)];
// histogram in 1 ms buckets, 0..20 ms (clamp above)
const buckets = new Array(21).fill(0);
for (const s of samples) buckets[Math.min(20, Math.floor(s))]++;

console.log(`samples: ${n}  duration at 2/s ≈ ${(n / 2).toFixed(0)} s`);
console.log(
  `avg=${avg.toFixed(2)}ms min=${samples[0].toFixed(2)} p50=${pct(50).toFixed(2)} ` +
    `p90=${pct(90).toFixed(2)} p95=${pct(95).toFixed(2)} p99=${pct(99).toFixed(2)} ` +
    `max=${samples[n - 1].toFixed(2)} sd(jitter)=${sd.toFixed(2)}`
);
console.log(`one-way estimate (RTT/2): avg=${(avg / 2).toFixed(2)}ms p95=${(pct(95) / 2).toFixed(2)}ms`);
console.log("histogram (1ms buckets, count):");
buckets.forEach((c, i) => {
  if (c > 0) console.log(`  ${i}-${i + 1}ms: ${c} ${"#".repeat(Math.min(60, Math.round((c / n) * 300)))}`);
});
