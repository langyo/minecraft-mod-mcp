import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, readdirSync, rmSync, utimesSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { modVersionFromJar, modJarPath, deployModJar } from "../src/mc/platform.js";
import { PACKAGE_VERSION } from "../src/mc/defaults.js";
import { isWindows } from "../src/runtime/detector.js";

describe("PACKAGE_VERSION", () => {
  it("is read from package.json, not a stale constant (issue #81)", () => {
    expect(PACKAGE_VERSION).toMatch(/^\d+\.\d+\.\d+/);
    expect(PACKAGE_VERSION).not.toBe("0.2.1");
    expect(PACKAGE_VERSION).not.toBe("0.0.0");
  });
});

describe("modVersionFromJar", () => {
  it("parses local build, release and snapshot names", () => {
    expect(modVersionFromJar("minecraft-moddev-mcp-mod-0.4.21.jar")).toBe("0.4.21");
    expect(modVersionFromJar("minecraft-moddev-mcp-fabric-1.21.7-0.4.18.jar")).toBe("0.4.18");
    expect(modVersionFromJar("/cache/minecraft-mcp-1.21.7-forge-v0.4.26.jar")).toBe("0.4.26");
    expect(modVersionFromJar("minecraft-moddev-mcp-forge-1.21.7-0.2.0-SNAPSHOT.jar")).toBe("0.2.0-SNAPSHOT");
  });

  it("never mistakes the MC version of an unversioned name for the mod version", () => {
    expect(modVersionFromJar("minecraft-mcp-1.12.2-forge.jar")).toBeNull();
    expect(modVersionFromJar("minecraft-mcp-26.1.2-neoforge.jar")).toBeNull();
    expect(modVersionFromJar("minecraft-mcp-1.21.11-forge-c1b22d7.jar")).toBeNull();
  });
});

describe("modJarPath", () => {
  let root: string;
  let cwd: string;

  beforeEach(() => {
    cwd = process.cwd();
    root = mkdtempSync(join(tmpdir(), "mcp-platform-"));
    process.chdir(root);
  });

  afterEach(() => {
    process.chdir(cwd);
    rmSync(root, { recursive: true, force: true });
  });

  function libs(mc: string, loader: string, names: string[]): string {
    const dir = join(root, "packages", "mods", mc, loader, "build", "libs");
    mkdirSync(dir, { recursive: true });
    for (const n of names) writeFileSync(join(dir, n), "jar");
    return dir;
  }

  it("prefers the highest version over the longest name", () => {
    const dir = libs("1.12.2", "forge", [
      "minecraft-moddev-mcp-mod-0.2.1.jar",
      "minecraft-moddev-mcp-mod-0.4.17.jar",
      "minecraft-moddev-mcp-mod-0.4.21.jar",
      "minecraft-moddev-mcp-mod-0.4.21-sources.jar",
    ]);
    expect(modJarPath("1.12.2", "forge")).toBe(join(dir, "minecraft-moddev-mcp-mod-0.4.21.jar"));
  });

  it("prefers the jar matching the bridge version when present", () => {
    const dir = libs("1.21.7", "fabric", [
      `minecraft-moddev-mcp-fabric-1.21.7-${PACKAGE_VERSION}.jar`,
      "minecraft-moddev-mcp-fabric-1.21.7-99.0.0.jar",
    ]);
    expect(modJarPath("1.21.7", "fabric")).toBe(join(dir, `minecraft-moddev-mcp-fabric-1.21.7-${PACKAGE_VERSION}.jar`));
  });

  it("ranks a release above its snapshot", () => {
    const dir = libs("1.21.7", "forge", [
      "minecraft-moddev-mcp-forge-1.21.7-0.5.0-SNAPSHOT.jar",
      "minecraft-moddev-mcp-forge-1.21.7-0.5.0.jar",
    ]);
    expect(modJarPath("1.21.7", "forge")).toBe(join(dir, "minecraft-moddev-mcp-forge-1.21.7-0.5.0.jar"));
  });
});

describe("deployModJar", () => {
  let root: string;

  beforeEach(() => {
    root = mkdtempSync(join(tmpdir(), "mcp-deploy-"));
  });

  afterEach(() => {
    rmSync(root, { recursive: true, force: true });
  });

  it("replaces stale MCP mod copies but leaves other mods alone", () => {
    const mods = join(root, "mods");
    mkdirSync(mods);
    writeFileSync(join(mods, "minecraft-mcp-1.21.7-forge.jar"), "old");
    writeFileSync(join(mods, "minecraft-moddev-mcp-forge-1.21.7-0.4.18.jar"), "old");
    writeFileSync(join(mods, "jei-1.21.7.jar"), "other");
    const src = join(root, "minecraft-mcp-1.21.7-forge-v0.4.27.jar");
    writeFileSync(src, "new");

    deployModJar(mods, src);

    expect(readdirSync(mods).sort()).toEqual(["jei-1.21.7.jar", "minecraft-mcp-1.21.7-forge-v0.4.27.jar"]);
  });

  it("only treats this project's own jar names as stale copies", () => {
    const mods = join(root, "mods");
    mkdirSync(mods);
    writeFileSync(join(mods, "minecraft-mcp-server-plugin.jar"), "third party");
    writeFileSync(join(mods, "minecraft-mcp-1.21.11-forge-backup.jar"), "third party");
    writeFileSync(join(mods, "minecraft-mcp-1.21.11-forge-38801C1.jar"), "third party");
    writeFileSync(join(mods, "minecraft-mcp-1.21.11-forge-abc123.jar"), "third party");
    const src = join(root, "minecraft-mcp-1.21.7-forge-v0.4.27.jar");
    writeFileSync(src, "new");

    deployModJar(mods, src);

    expect(readdirSync(mods).sort()).toEqual([
      "minecraft-mcp-1.21.11-forge-38801C1.jar",
      "minecraft-mcp-1.21.11-forge-abc123.jar",
      "minecraft-mcp-1.21.11-forge-backup.jar",
      "minecraft-mcp-1.21.7-forge-v0.4.27.jar",
      "minecraft-mcp-server-plugin.jar",
    ]);
  });

  it("replaces a dev build that carries the commit id in place of a version", () => {
    const mods = join(root, "mods");
    mkdirSync(mods);
    writeFileSync(join(mods, "minecraft-mcp-1.21.11-forge-38801c1.jar"), "old");
    writeFileSync(join(mods, "minecraft-mcp-1.21.11-forge-v0.4.27.jar"), "old");
    const src = join(root, "minecraft-mcp-1.21.11-forge-c1b22d7.jar");
    writeFileSync(src, "new");

    deployModJar(mods, src);

    expect(readdirSync(mods).sort()).toEqual(["minecraft-mcp-1.21.11-forge-c1b22d7.jar"]);
  });

  it("refreshes a same-named jar only when the source is newer", () => {
    const mods = join(root, "mods");
    const src = join(root, "minecraft-moddev-mcp-mod-0.4.27.jar");
    writeFileSync(src, "first");
    const dest = deployModJar(mods, src);

    writeFileSync(src, "rebuilt");
    utimesSync(src, new Date(0), new Date(0));
    deployModJar(mods, src);
    expect(readFileSync(dest, "utf-8")).toBe("first");

    const future = new Date(Date.now() + 60_000);
    utimesSync(src, future, future);
    deployModJar(mods, src);
    expect(readFileSync(dest, "utf-8")).toBe("rebuilt");
  });
});

describe("jdkHome", () => {
  const SAVED_ENV = ["APPDATA", "HOME", "USERPROFILE", "JDK_16_HOME"].map((k) => [k, process.env[k]] as const);
  let root: string;
  let exe: string;

  beforeEach(() => {
    root = mkdtempSync(join(tmpdir(), "mcp-jdk-"));
    process.env.APPDATA = root;
    process.env.HOME = root;
    process.env.USERPROFILE = root;
    delete process.env.JDK_16_HOME;
    exe = isWindows() ? "java.exe" : "java";
    // platform.ts memoizes the .minecraft location, so it is loaded afresh
    // against the temp home.
    vi.resetModules();
  });

  afterEach(() => {
    for (const [k, v] of SAVED_ENV) {
      if (v === undefined) delete process.env[k];
      else process.env[k] = v;
    }
    rmSync(root, { recursive: true, force: true });
  });

  /** A directory below Gradle's jdks/, with the Java executable unless said otherwise. */
  function gradleDir(name: string, nested: string | null = null, withJava = true): string {
    const dir = join(root, ".gradle", "jdks", name, ...(nested ? [nested] : []));
    mkdirSync(join(dir, "bin"), { recursive: true });
    writeFileSync(join(dir, "release"), 'JAVA_VERSION="16.0.2"\n');
    if (withJava) writeFileSync(join(dir, "bin", exe), "");
    return dir;
  }

  function jdkHome16(): Promise<string | null> {
    return import("../src/mc/platform.js").then((m) => m.jdkHome(16));
  }

  it("finds the JDK directly in the directory Gradle made", async () => {
    const dir = gradleDir("eclipse_foundation-16-amd64-windows");
    await expect(jdkHome16()).resolves.toBe(dir);
  });

  it("finds the JDK in the directory an archive added below it", async () => {
    gradleDir("eclipse_foundation-16-amd64-windows", null, false);
    const home = gradleDir("eclipse_foundation-16-amd64-windows", "jdk-16.0.2+7");
    await expect(jdkHome16()).resolves.toBe(home);
  });

  it("leaves out a directory without the Java executable", async () => {
    gradleDir("eclipse_foundation-16-amd64-windows", null, false);
    await expect(jdkHome16()).resolves.toBeNull();

    const good = gradleDir("eclipse_foundation-16-amd64-windows.2");
    await expect(jdkHome16()).resolves.toBe(good);
  });

  it("is null without a directory of that version", async () => {
    gradleDir("eclipse_adoptium-17-amd64-windows.2");
    // Gradle keeps a lock file next to a toolchain directory it is making.
    const jdks = join(root, ".gradle", "jdks");
    writeFileSync(join(jdks, "eclipse_foundation-16-amd64-windows.lock"), "");
    writeFileSync(join(jdks, "eclipse_foundation-16-amd64-windows"), "not a directory");
    await expect(jdkHome16()).resolves.toBeNull();
  });

  it("takes the directory JDK_<version>_HOME names without looking further", async () => {
    gradleDir("eclipse_foundation-16-amd64-windows");
    const named = join(root, "named-by-env");
    mkdirSync(named);
    process.env.JDK_16_HOME = named;
    await expect(jdkHome16()).resolves.toBe(named);
  });
});
