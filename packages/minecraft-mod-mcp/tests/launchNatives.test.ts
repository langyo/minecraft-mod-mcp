import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { deflateRawSync } from "node:zlib";
import { extractNativeJar } from "../src/mc/launch.js";

interface Entry {
  name: string;
  data: Buffer;
  method?: 0 | 8;
}

const CRC_TABLE = Array.from({ length: 256 }, (_, n) => {
  let c = n;
  for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  return c >>> 0;
});

function crc32(buf: Buffer): number {
  let c = 0xffffffff;
  for (const b of buf) c = CRC_TABLE[(c ^ b) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

/**
 * Minimal zip writer. `streaming` writes each entry the way a pipe does:
 * sizes and crc zeroed in the local header, bit 3 of the flags set, the real
 * values in a data descriptor after the data. jtracy 1.14.42 (MC 26.4) ships
 * its natives jar in that form.
 */
function writeJar(path: string, entries: Entry[], streaming: boolean): void {
  const parts: Buffer[] = [];
  const central: Buffer[] = [];
  let offset = 0;

  for (const entry of entries) {
    const name = Buffer.from(entry.name, "utf-8");
    const method = entry.method ?? 8;
    const data = method === 8 ? deflateRawSync(entry.data) : entry.data;
    const crc = crc32(entry.data);
    const flags = streaming ? 0x08 : 0;

    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt16LE(flags, 6);
    local.writeUInt16LE(method, 8);
    local.writeUInt32LE(streaming ? 0 : crc, 14);
    local.writeUInt32LE(streaming ? 0 : data.length, 18);
    local.writeUInt32LE(streaming ? 0 : entry.data.length, 22);
    local.writeUInt16LE(name.length, 26);
    local.writeUInt16LE(0, 28);
    parts.push(local, name, data);
    if (streaming) {
      const descriptor = Buffer.alloc(16);
      descriptor.writeUInt32LE(0x08074b50, 0);
      descriptor.writeUInt32LE(crc, 4);
      descriptor.writeUInt32LE(data.length, 8);
      descriptor.writeUInt32LE(entry.data.length, 12);
      parts.push(descriptor);
    }

    const header = Buffer.alloc(46);
    header.writeUInt32LE(0x02014b50, 0);
    header.writeUInt16LE(20, 4);
    header.writeUInt16LE(20, 6);
    header.writeUInt16LE(flags, 8);
    header.writeUInt16LE(method, 10);
    header.writeUInt32LE(crc, 16);
    header.writeUInt32LE(data.length, 20);
    header.writeUInt32LE(entry.data.length, 24);
    header.writeUInt16LE(name.length, 28);
    header.writeUInt32LE(offset, 42);
    central.push(header, name);

    offset += local.length + name.length + data.length + (streaming ? 16 : 0);
  }

  const centralStart = offset;
  const centralBuf = Buffer.concat(central);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(entries.length, 8);
  eocd.writeUInt16LE(entries.length, 10);
  eocd.writeUInt32LE(centralBuf.length, 12);
  eocd.writeUInt32LE(centralStart, 16);
  writeFileSync(path, Buffer.concat([...parts, centralBuf, eocd]));
}

const LWJGL = Buffer.from("lwjgl-native-payload");
const JTRACY = Buffer.alloc(64 * 1024).map((_, i) => (i * 7 + 3) & 0xff);
const ENTRIES: Entry[] = [
  { name: "META-INF/", data: Buffer.alloc(0), method: 0 },
  { name: "META-INF/MANIFEST.MF", data: Buffer.from("Manifest-Version: 1.0\r\n") },
  { name: "lwjgl.dll", data: LWJGL, method: 0 },
  { name: "jtracy-jni-windows.dll", data: JTRACY },
];

let root: string;
let jarPath: string;
let outDir: string;

beforeEach(() => {
  root = mkdtempSync(join(tmpdir(), "mcp-launch-natives-"));
  jarPath = join(root, "natives.jar");
  // extractNatives creates the directory before it hands out the jar.
  outDir = join(root, "natives");
  mkdirSync(outDir, { recursive: true });
});

afterEach(() => {
  rmSync(root, { recursive: true, force: true });
});

describe("extractNativeJar", () => {
  it("extracts the natives of a jar whose local headers carry the sizes", () => {
    writeJar(jarPath, ENTRIES, false);

    extractNativeJar(jarPath, outDir);

    expect(readdirSync(outDir).sort()).toEqual(["jtracy-jni-windows.dll", "lwjgl.dll"]);
    expect(readFileSync(join(outDir, "lwjgl.dll"))).toEqual(LWJGL);
    expect(readFileSync(join(outDir, "jtracy-jni-windows.dll"))).toEqual(JTRACY);
  });

  it("extracts the natives of a streaming-mode jar that zeroed its local sizes", () => {
    writeJar(jarPath, ENTRIES, true);

    extractNativeJar(jarPath, outDir);

    expect(readdirSync(outDir).sort()).toEqual(["jtracy-jni-windows.dll", "lwjgl.dll"]);
    expect(readFileSync(join(outDir, "lwjgl.dll"))).toEqual(LWJGL);
    expect(readFileSync(join(outDir, "jtracy-jni-windows.dll"))).toEqual(JTRACY);
  });
});
