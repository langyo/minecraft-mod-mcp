import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { appendFileSync, mkdirSync, mkdtempSync, rmSync, statSync, utimesSync, writeFileSync } from "node:fs";
import { EventEmitter } from "node:events";
import { join } from "node:path";
import { tmpdir } from "node:os";
import type { ChildProcess } from "node:child_process";
import { describeServerWait, serverOutputTail, serverRunning, waitForServer, type LaunchedServer } from "../src/mc/server.js";

const UP = 'Done (1.234s)! For help, type "help"';
const LAUNCHER_LINE = "[2026-12-08T00:00:00.000Z] Launching: java -Xmx1024m -jar server.jar --nogui\n";

let root: string;

beforeEach(() => {
  root = mkdtempSync(join(tmpdir(), "mcp-server-wait-"));
});

afterEach(() => {
  rmSync(root, { recursive: true, force: true });
});

// The events and the exit state of a child process, and nothing that keeps
// a test running.
function childProcess(): ChildProcess {
  const child = Object.assign(new EventEmitter(), { pid: 4242, exitCode: null as number | null, signalCode: null as null | NodeJS.Signals });
  return child as unknown as ChildProcess;
}

// A server of a server folder: the launcher wrote its line for the launch,
// and the server wrote `output` after it.
function launched(child: ChildProcess, output = ""): LaunchedServer {
  const log = join(root, "server-launch.log");
  writeFileSync(log, LAUNCHER_LINE);
  const server = { process: child, port: 25565, dir: root, startedAt: Date.now(), consoleLog: { path: log, offset: statSync(log).size } };
  if (output) appendFileSync(log, output);
  return server;
}

function gameLog(text: string, ageSeconds = 0) {
  const path = join(root, "logs", "latest.log");
  mkdirSync(join(root, "logs"), { recursive: true });
  writeFileSync(path, text + "\n");
  if (ageSeconds) {
    const past = new Date(Date.now() - ageSeconds * 1000);
    utimesSync(path, past, past);
  }
}

describe("waitForServer", () => {
  it("answers ready once the log of this run says that the server is up", async () => {
    // The server writes its log after it was started.
    const server = launched(childProcess());
    gameLog("Starting minecraft server version 1.16.5\n" + UP);

    expect(await waitForServer(server)).toEqual({ status: "ready" });
  });

  it("answers ready when only the console output says it", async () => {
    const server = launched(childProcess(), "Starting minecraft server version 1.16.5\n" + UP + "\n");

    expect(await waitForServer(server)).toEqual({ status: "ready" });
  });

  it("does not take the log of an earlier run for the server's", async () => {
    gameLog(UP, 3600);
    const server = launched(childProcess());

    expect(await waitForServer(server, 300)).toEqual({ status: "timeout" });
    expect(serverRunning(server)).toBe(true);
  });

  it("answers exited at once for a process that ended before", async () => {
    const child = childProcess();
    child.exitCode = 1;
    const started = Date.now();

    expect(await waitForServer(launched(child))).toEqual({ status: "exited", code: 1, signal: null });

    expect(Date.now() - started).toBeLessThan(1000);
  });

  it("answers exited at once when the process ends while it waits", async () => {
    const child = childProcess();
    const server = launched(child);
    setTimeout(() => child.emit("exit", null, "SIGTERM"), 50);
    const started = Date.now();

    expect(await waitForServer(server, 5000)).toEqual({ status: "exited", code: null, signal: "SIGTERM" });

    expect(Date.now() - started).toBeLessThan(1000);
    // Nothing is left on the process of a server that went on running.
    expect(child.listenerCount("exit")).toBe(0);
  });

  it("answers timeout while the process goes on starting", async () => {
    const child = childProcess();
    const server = launched(child);

    expect(await waitForServer(server, 300)).toEqual({ status: "timeout" });

    expect(serverRunning(server)).toBe(true);
    expect(child.listenerCount("exit")).toBe(0);
  });
});

describe("serverOutputTail", () => {
  it("gives the last lines the server wrote in this run, and not the launcher's", () => {
    const server = launched(childProcess(), "first line\nsecond line\r\nthird line\n");

    expect(serverOutputTail(server)).toEqual(["first line", "second line", "third line"]);
    expect(serverOutputTail(server, 2)).toEqual(["second line", "third line"]);
  });

  it("gives none when the server wrote nothing", () => {
    expect(serverOutputTail(launched(childProcess()))).toEqual([]);
    rmSync(join(root, "server-launch.log"));
    expect(serverOutputTail(launched(childProcess()))).toEqual([]);
  });
});

describe("describeServerWait", () => {
  it("names the code, the signal or the timeout", () => {
    expect(describeServerWait({ status: "exited", code: 1, signal: null }))
      .toBe("the server exited with code 1 before it was up");
    expect(describeServerWait({ status: "exited", code: null, signal: "SIGTERM" }))
      .toBe("the server was ended by signal SIGTERM before it was up");
    expect(describeServerWait({ status: "timeout" })).toBe("the server did not start within the timeout");
  });
});

describe("serverRunning", () => {
  it("is true until the process ended, by an exit code or by a signal", () => {
    const child = childProcess();
    const server = launched(child);
    expect(serverRunning(server)).toBe(true);

    child.signalCode = "SIGKILL";
    expect(serverRunning(server)).toBe(false);

    child.signalCode = null;
    child.exitCode = 0;
    expect(serverRunning(server)).toBe(false);
  });
});
