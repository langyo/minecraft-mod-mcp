import { describe, expect, it } from "vitest";
import { join } from "node:path";
import { tmpdir } from "node:os";
import { spawnDetached } from "../src/mc/spawnGuard.js";

describe("spawnDetached", () => {
  it("rejects for a program that is not there", async () => {
    const missing = join(tmpdir(), `no-such-program-${process.pid}.exe`);
    await expect(spawnDetached(missing, [], { stdio: "ignore" })).rejects.toMatchObject({ code: "ENOENT" });
  });

  it("answers the process once the operating system has started it", async () => {
    const child = await spawnDetached(process.execPath, ["--version"], { stdio: "ignore" });
    expect(child.pid).toBeTypeOf("number");
    const code = await new Promise<number | null>((resolve) => child.on("exit", resolve));
    expect(code).toBe(0);
  });
});
