#!/usr/bin/env node
// Assembles a type-2 AppImage: official runtime ELF + squashfs payload,
// padded to a 4 KiB boundary. This mirrors appimagetool's output structure
// (verified byte-layout against a reference appimagetool AppImage:
// squashfs starts exactly at the runtime size, superblock table offsets
// are relative to the squashfs start, bytes 8..10 are "AI\x02").
//
// Usage:
//   node build-appimage.mjs <runtime-x86_64> <payload.squashfs> <output.AppImage>
//
// Get the runtime from https://github.com/AppImage/type2-runtime/releases
// (asset: runtime-x86_64). On a Linux machine with appimagetool available,
// prefer build-linux.sh, which uses the canonical tool.

import fs from "node:fs";

const [runtimePath, squashfsPath, outPath] = process.argv.slice(2);
if (!runtimePath || !squashfsPath || !outPath) {
  console.error("usage: node build-appimage.mjs <runtime> <squashfs> <output.AppImage>");
  process.exit(2);
}

const runtime = fs.readFileSync(runtimePath);
if (runtime.toString("ascii", 0, 4) !== "\x7fELF") {
  console.error("runtime is not an ELF file");
  process.exit(1);
}
// AppImage type-2 magic in e_ident padding.
runtime[8] = 0x41; // 'A'
runtime[9] = 0x49; // 'I'
runtime[10] = 0x02;

const squashfs = fs.readFileSync(squashfsPath);
if (squashfs.toString("ascii", 0, 4) !== "hsqs") {
  console.error("payload does not start with squashfs magic 'hsqs'");
  process.exit(1);
}

const total = runtime.length + squashfs.length;
const padded = Math.ceil(total / 4096) * 4096;
const out = Buffer.alloc(padded);
runtime.copy(out, 0);
squashfs.copy(out, runtime.length);
fs.writeFileSync(outPath, out);
try {
  fs.chmodSync(outPath, 0o755);
} catch (_) {
  // chmod is a no-op concern on Windows filesystems.
}
console.log(
  `wrote ${outPath}: runtime=${runtime.length} squashfs=${squashfs.length} ` +
    `total=${padded} (squashfs at offset ${runtime.length})`
);
