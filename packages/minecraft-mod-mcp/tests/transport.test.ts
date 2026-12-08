import { spawn } from "node:child_process";
import { once } from "node:events";
import { existsSync } from "node:fs";
import { PassThrough } from "node:stream";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { endWithTheInput } from "../src/mcp/transport.js";

const cli = fileURLToPath(new URL("../dist/cli.js", import.meta.url));

describe("endWithTheInput", () => {
  it("ends the process once the input ends, and only once", async () => {
    const input = new PassThrough();
    const codes: number[] = [];
    endWithTheInput(input, (code) => codes.push(code));
    input.write("{}\n");
    await new Promise((resolve) => setImmediate(resolve));
    expect(codes).toEqual([]);

    // What was written is read; a stream with unread data does not end.
    input.end();
    input.resume();
    // "close" comes after "end": the second event must not end it again.
    await once(input, "close");
    expect(codes).toEqual([0]);
    expect(input.listenerCount("end")).toBe(0);
    expect(input.listenerCount("close")).toBe(0);
  });

  it("ends the process when the input is closed without an end", async () => {
    const input = new PassThrough();
    const codes: number[] = [];
    endWithTheInput(input, (code) => codes.push(code));

    input.destroy();
    await once(input, "close");
    expect(codes).toEqual([0]);
  });

  it("ends the process when the input had ended before it was watched", async () => {
    // Read to the end, as the server reads its input: a stream nobody reads does not end.
    const ended = new PassThrough();
    ended.resume();
    ended.end();
    await once(ended, "close");
    const closed = new PassThrough();
    closed.destroy();
    await once(closed, "close");
    const codes: number[] = [];

    endWithTheInput(ended, (code) => codes.push(code));
    endWithTheInput(closed, (code) => codes.push(code));
    expect(codes).toEqual([0, 0]);
  });
});

// The bridge ships as a bundle, so the server is started from the built one.
describe.skipIf(!existsSync(cli))("the MCP server", () => {
  it("ends once its input ends, while it is still searching for a game", async () => {
    // A search of a minute: it outlives the test, and a child that the test
    // has to kill does not live on for long.
    const child = spawn(process.execPath, [cli, "mcp", "--discover-timeout", "60000"], { stdio: ["pipe", "pipe", "pipe"] });
    try {
      await new Promise<void>((resolve, reject) => {
        let written = "";
        const timer = setTimeout(() => reject(new Error(`The first search was not reported:\n${written}`)), 20_000);
        child.stderr!.on("data", (chunk: Buffer) => {
          written += chunk.toString();
          // A game that runs on this machine is found at once; else the search goes on.
          if (written.includes("Background scanning") || written.includes("Found mod:")) {
            clearTimeout(timer);
            resolve();
          }
        });
        child.once("exit", () => {
          clearTimeout(timer);
          reject(new Error(`The server ended before its input ended:\n${written}`));
        });
      });

      child.stdin!.end();
      // Waited for from inside, before the timeout of the test, which is longer
      // than both waits together, so that the child is surely killed below when
      // the process does not end.
      const code = await Promise.race([
        new Promise<number | null>((resolve) => child.once("exit", (code) => resolve(code))),
        new Promise<null>((resolve) => setTimeout(() => resolve(null), 15_000)),
      ]);
      expect(code).toBe(0);
    } finally {
      if (child.exitCode === null) child.kill();
    }
  }, 45_000);
});
