import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

// Nothing here may reach the network: fetch is stubbed per test, and the
// native curl / PowerShell download behind it refuses at once.
vi.mock("node:child_process", async (importOriginal) => {
  const actual = await importOriginal<typeof import("node:child_process")>();
  const refuse = (cmd: string, ...args: unknown[]) => {
    const callback = args.findLast((arg): arg is (err: Error) => void => typeof arg === "function");
    callback?.(Object.assign(new Error(`offline test: ${cmd} not run`), { code: "ECONNREFUSED" }));
  };
  return { ...actual, execFile: refuse as unknown as typeof actual.execFile };
});

// platform.ts memoizes the .minecraft location and versionsData.ts its
// table, so each test imports fresh modules against its own temp home (the
// pattern of hardening.test.ts).
const SAVED_ENV = ["APPDATA", "HOME", "USERPROFILE"].map((k) => [k, process.env[k]] as const);

let root: string;
let versionsDir: string;
let librariesDir: string;

beforeEach(() => {
  root = mkdtempSync(join(tmpdir(), "mcp-versions-"));
  process.env.APPDATA = root;
  process.env.HOME = root;
  process.env.USERPROFILE = root;
  versionsDir = join(root, ".minecraft", "versions");
  librariesDir = join(root, ".minecraft", "libraries");
  mkdirSync(versionsDir, { recursive: true });
  vi.resetModules();
});

afterEach(() => {
  vi.unstubAllGlobals();
  for (const [k, v] of SAVED_ENV) {
    if (v === undefined) delete process.env[k];
    else process.env[k] = v;
  }
  rmSync(root, { recursive: true, force: true });
});

// Main classes and library coordinates getVersionForLoader's loader match accepts.
const NEOFORGE = { mainClass: "net.neoforged.fml.startup.Client", libraries: ["net.neoforged:bus:8.0.5"] };
const FORGE = { mainClass: "net.minecraftforge.bootstrap.ForgeBootstrap", libraries: ["net.minecraftforge:eventbus:7.0.6"] };
const FABRIC = { mainClass: "net.fabricmc.loader.impl.launch.knot.KnotClient", libraries: ["net.fabricmc:fabric-loader:0.20.1"] };

/** The vanilla version the launcher versions inherit from. */
function installBase(mc: string) {
  mkdirSync(join(versionsDir, mc), { recursive: true });
  writeFileSync(
    join(versionsDir, mc, `${mc}.json`),
    JSON.stringify({ id: mc, type: "release", mainClass: "net.minecraft.client.main.Main", libraries: [] }),
  );
}

/** An installed loader version: `<versions>/<id>/<id>.json` inheriting from `mc`. */
function install(id: string, mc: string, kind: { mainClass: string; libraries: string[] }) {
  mkdirSync(join(versionsDir, id), { recursive: true });
  writeFileSync(
    join(versionsDir, id, `${id}.json`),
    JSON.stringify({ id, inheritsFrom: mc, ...kind, libraries: kind.libraries.map((name) => ({ name })) }),
  );
}

/** Every network request fails loudly: these tests must stay offline. */
function refuseNetwork() {
  const fetchMock = vi.fn(async () => {
    throw new TypeError("fetch failed");
  });
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

async function load() {
  const versions = await import("../src/mc/versions.js");
  const { loadVersionsData } = await import("../src/mc/versionsData.js");
  return { ...versions, data: loadVersionsData() };
}

/** A stored (uncompressed) zip of JSON entries. extractJarJson only walks the
 *  central directory and never checks the CRC, so both stay zero. */
function writeZip(path: string, entries: Record<string, unknown>) {
  const local: Buffer[] = [];
  const central: Buffer[] = [];
  let offset = 0;
  for (const [name, json] of Object.entries(entries)) {
    const nameBuf = Buffer.from(name, "utf-8");
    const data = Buffer.from(JSON.stringify(json), "utf-8");
    const header = Buffer.alloc(30);
    header.writeUInt32LE(0x04034b50, 0);
    header.writeUInt32LE(data.length, 18);
    header.writeUInt32LE(data.length, 22);
    header.writeUInt16LE(nameBuf.length, 26);
    local.push(header, nameBuf, data);
    const entry = Buffer.alloc(46);
    entry.writeUInt32LE(0x02014b50, 0);
    entry.writeUInt32LE(data.length, 20);
    entry.writeUInt32LE(data.length, 24);
    entry.writeUInt16LE(nameBuf.length, 28);
    entry.writeUInt32LE(offset, 42);
    central.push(entry, nameBuf);
    offset += 30 + nameBuf.length + data.length;
  }
  const directory = Buffer.concat(central);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(Object.keys(entries).length, 8);
  end.writeUInt16LE(Object.keys(entries).length, 10);
  end.writeUInt32LE(directory.length, 12);
  end.writeUInt32LE(offset, 16);
  writeFileSync(path, Buffer.concat([...local, directory, end]));
}

describe("getVersionForLoader", () => {
  it("launches the floor NeoForge build when older builds are still installed", async () => {
    installBase("26.4");
    install("neoforge-26.4.0.0-beta", "26.4", NEOFORGE);
    install("neoforge-26.4.0.9-beta", "26.4", NEOFORGE);
    install("neoforge-26.4.0.15-beta", "26.4", NEOFORGE);
    install("neoforge-26.4.0.18-beta", "26.4", NEOFORGE);
    const { data, getVersionForLoader } = await load();
    // The floor wins even with a newer build of the line installed: the jar
    // is compiled against the floor.
    expect(getVersionForLoader(data, "26.4", "neoforge")).toBe("neoforge-26.4.0.15-beta");
  });

  it("launches the floor Forge build over older builds of the line", async () => {
    installBase("26.3");
    install("26.3-forge-66.0.6", "26.3", FORGE);
    install("26.3-forge-66.0.10", "26.3", FORGE);
    install("26.3-forge-66.0.11", "26.3", FORGE);
    install("26.3-forge-66.0.12", "26.3", FORGE);
    install("26.3-forge-66.1.11", "26.3", FORGE);
    install("26.3-forge-66.1.12", "26.3", FORGE);
    const { data, getVersionForLoader } = await load();
    expect(getVersionForLoader(data, "26.3", "forge")).toBe("26.3-forge-66.1.12");
  });

  it("launches the pinned Fabric loader over an older one", async () => {
    installBase("26.3");
    install("fabric-loader-0.19.5-26.3", "26.3", FABRIC);
    install("fabric-loader-0.20.1-26.3", "26.3", FABRIC);
    const { data, getVersionForLoader } = await load();
    expect(getVersionForLoader(data, "26.3", "fabric")).toBe("fabric-loader-0.20.1-26.3");
  });

  it("runs the newest installed build of the line when the floor is absent", async () => {
    installBase("26.4");
    install("neoforge-26.4.0.16-beta", "26.4", NEOFORGE);
    install("neoforge-26.4.0.18-beta", "26.4", NEOFORGE);
    const { data, getVersionForLoader } = await load();
    expect(getVersionForLoader(data, "26.4", "neoforge")).toBe("neoforge-26.4.0.18-beta");
  });

  it("still resolves an installed build when only one below the floor exists", async () => {
    installBase("26.4");
    install("neoforge-26.4.0.0-beta", "26.4", NEOFORGE);
    const { data, getVersionForLoader } = await load();
    expect(getVersionForLoader(data, "26.4", "neoforge")).toBe("neoforge-26.4.0.0-beta");
  });

  it("names the floor build when nothing is installed", async () => {
    const { data, getVersionForLoader } = await load();
    expect(getVersionForLoader(data, "26.4", "neoforge")).toBe("26.4-neoforge-26.4.0.15-beta");
    expect(getVersionForLoader(data, "26.4", "forge")).toBe("26.4-forge-67.0.5");
    expect(getVersionForLoader(data, "26.4", "fabric")).toBe("fabric-loader-0.20.1-26.4");
    // 26.4.1 ships Fabric only: NeoForge has no build of it yet.
    expect(getVersionForLoader(data, "26.4.1", "fabric")).toBe("fabric-loader-0.20.1-26.4.1");
    expect(getVersionForLoader(data, "26.4.1", "neoforge")).toBeNull();
  });

  it("keeps the Fabric-only line of 26.4.1 apart from the 26.4 installs", async () => {
    installBase("26.4");
    installBase("26.4.1");
    // 26.4's id carries the same loader version, and 26.4.1 extends its name.
    install("fabric-loader-0.20.1-26.4", "26.4", FABRIC);
    const { data, getVersion, loaders, getVersionForLoader } = await load();
    const info = getVersion(data, "26.4.1");
    if (!info) throw new Error("no table entry for 26.4.1");
    expect(loaders(info)).toEqual(["fabric"]);
    // Nothing of 26.4.1 is installed yet: the floor build is named, and the
    // 26.4 build with the same loader version is not taken for it.
    expect(getVersionForLoader(data, "26.4.1", "fabric")).toBe("fabric-loader-0.20.1-26.4.1");
    expect(getVersionForLoader(data, "26.4", "fabric")).toBe("fabric-loader-0.20.1-26.4");
    // Once 26.4.1 builds are installed, the pinned loader wins over an older one.
    install("fabric-loader-0.20.0-26.4.1", "26.4.1", FABRIC);
    install("fabric-loader-0.20.1-26.4.1", "26.4.1", FABRIC);
    expect(getVersionForLoader(data, "26.4.1", "fabric")).toBe("fabric-loader-0.20.1-26.4.1");
  });

  it("never takes a build that belongs to another MC version", async () => {
    installBase("26.3");
    install("26.3-forge-66.1.11", "26.3", FORGE);
    install("neoforge-26.3.0.119", "26.3", NEOFORGE);
    const { data, getVersionForLoader } = await load();
    expect(getVersionForLoader(data, "26.4", "forge")).toBe("26.4-forge-67.0.5");
    expect(getVersionForLoader(data, "26.4", "neoforge")).toBe("26.4-neoforge-26.4.0.15-beta");
  });
});

describe("isAcceptedLoaderBuild", () => {
  it("accepts the floor builds of every id shape the lanes install", async () => {
    const { data, getVersion, isAcceptedLoaderBuild, DEFAULT_FABRIC_LOADER_VERSION } = await load();
    const lanes: Array<[string, "forge" | "neoforge" | "fabric", string]> = [
      ["26.2", "forge", "26.2-forge-65.1.9"],
      ["26.4", "forge", "26.4-forge-67.0.5"],
      ["1.21.1", "forge", "1.21.1-Forge52.1.20"],
      ["1.7.2", "forge", "1.7.2-Forge10.12.1.1109"],
      ["1.8.9", "forge", "1.8.9-forge1.8.9-11.15.1.2318-1.8.9"],
      ["1.12.2", "forge", "1.12.2-forge1.12.2-14.23.5.2847"],
      ["26.4", "neoforge", "neoforge-26.4.0.15-beta"],
      ["26.1.2", "neoforge", "26.1.2-neoforge-26.1.2.130"],
      ["1.21.2", "neoforge", "neoforge-21.2.1-beta"],
      ["26.4", "fabric", "fabric-loader-0.20.1-26.4"],
      ["26.4.1", "fabric", "fabric-loader-0.20.1-26.4.1"],
      ["1.21.11", "fabric", `fabric-loader-${DEFAULT_FABRIC_LOADER_VERSION}-1.21.11`],
    ];
    for (const [mc, loader, versionId] of lanes) {
      const info = getVersion(data, mc);
      if (!info) throw new Error(`no table entry for ${mc}`);
      expect(isAcceptedLoaderBuild(versionId, mc, info, loader), `${loader} ${versionId}`).toBe(true);
    }
  });

  it("accepts newer builds of the line and rejects older ones, by number", async () => {
    const { data, getVersion, isAcceptedLoaderBuild } = await load();
    const info262 = getVersion(data, "26.2");
    const info263 = getVersion(data, "26.3");
    const info264 = getVersion(data, "26.4");
    if (!info262 || !info263 || !info264) throw new Error("no table entry for 26.x");
    // Newer Forge builds of the 26.2/26.3/26.4 lines run the jar compiled against the floor.
    expect(isAcceptedLoaderBuild("26.2-forge-65.1.9", "26.2", info262, "forge")).toBe(true);
    expect(isAcceptedLoaderBuild("26.2-forge-65.2.0", "26.2", info262, "forge")).toBe(true);
    expect(isAcceptedLoaderBuild("26.3-forge-66.1.12", "26.3", info263, "forge")).toBe(true);
    expect(isAcceptedLoaderBuild("26.3-forge-66.2.0", "26.3", info263, "forge")).toBe(true);
    expect(isAcceptedLoaderBuild("26.4-forge-67.0.5", "26.4", info264, "forge")).toBe(true);
    expect(isAcceptedLoaderBuild("26.4-forge-67.1.0", "26.4", info264, "forge")).toBe(true);
    // Older ones do not.
    expect(isAcceptedLoaderBuild("26.2-forge-65.1.8", "26.2", info262, "forge")).toBe(false);
    expect(isAcceptedLoaderBuild("26.2-forge-65.1.7", "26.2", info262, "forge")).toBe(false);
    expect(isAcceptedLoaderBuild("26.3-forge-66.0.10", "26.3", info263, "forge")).toBe(false);
    expect(isAcceptedLoaderBuild("26.3-forge-66.1.10", "26.3", info263, "forge")).toBe(false);
    expect(isAcceptedLoaderBuild("26.4-forge-67.0.4", "26.4", info264, "forge")).toBe(false);
    expect(isAcceptedLoaderBuild("26.4-forge-67.0.0", "26.4", info264, "forge")).toBe(false);
    expect(isAcceptedLoaderBuild("fabric-loader-0.19.5-26.4", "26.4", info264, "fabric")).toBe(false);
    expect(isAcceptedLoaderBuild("neoforge-26.4.0.9-beta", "26.4", info264, "neoforge")).toBe(false);
    expect(isAcceptedLoaderBuild("neoforge-26.4.0.0-beta", "26.4", info264, "neoforge")).toBe(false);
    // A newer NeoForge beta of the 26.4 line is accepted.
    expect(isAcceptedLoaderBuild("neoforge-26.4.0.18-beta", "26.4", info264, "neoforge")).toBe(true);
  });

  it("compares numbers, not digit strings: a build that extends the floor is newer", async () => {
    const { data, getVersion, isAcceptedLoaderBuild } = await load();
    const info263 = getVersion(data, "26.3");
    if (!info263) throw new Error("no table entry for 26.3");
    // Floor "66.1.1": "66.1.11" is a later build of the line (11 > 1), not a
    // digit-string coincidence — the old name-match rule read it as false.
    const floor = { ...info263, forge: "26.3-66.1.1" };
    expect(isAcceptedLoaderBuild("26.3-forge-66.1.11", "26.3", floor, "forge")).toBe(true);
    expect(isAcceptedLoaderBuild("26.3-forge-66.1.2", "26.3", floor, "forge")).toBe(true);
    expect(isAcceptedLoaderBuild("26.3-forge-66.1.0", "26.3", floor, "forge")).toBe(false);
    // Fewer segments lose: [66, 1] pads to [66, 1, 0].
    expect(isAcceptedLoaderBuild("26.3-forge-66.1", "26.3", floor, "forge")).toBe(false);
  });

  it("keeps the beta and the final of the same number apart", async () => {
    const { data, getVersion, isAcceptedLoaderBuild } = await load();
    const info = getVersion(data, "1.21.4");
    const info264 = getVersion(data, "26.4");
    if (!info || !info264) throw new Error("no table entry for 1.21.4 or 26.4");
    // A final floor does not take the beta of the same number...
    const final = { ...info, neoforge: "21.4.0" };
    expect(isAcceptedLoaderBuild("neoforge-21.4.0-beta", "1.21.4", final, "neoforge")).toBe(false);
    expect(isAcceptedLoaderBuild("neoforge-21.4.0", "1.21.4", final, "neoforge")).toBe(true);
    // ...but the final supersedes its beta when the floor is the beta.
    const beta = { ...info, neoforge: "21.4.0-beta" };
    expect(isAcceptedLoaderBuild("neoforge-21.4.0", "1.21.4", beta, "neoforge")).toBe(true);
    // A suffix on the game version still ends the build: fabric ids.
    expect(isAcceptedLoaderBuild("fabric-loader-0.20.1-beta-26.4", "26.4", info264, "fabric")).toBe(false);
    expect(isAcceptedLoaderBuild("fabric-loader-0.20.1-26.4", "26.4", info264, "fabric")).toBe(true);
    expect(isAcceptedLoaderBuild("fabric-loader-0.20.2-26.4", "26.4", info264, "fabric")).toBe(true);
  });

  it("is false for a lane the version does not have", async () => {
    const { data, getVersion, isAcceptedLoaderBuild, pinnedLoaderVersion } = await load();
    const info = getVersion(data, "1.21.2");
    if (!info) throw new Error("no table entry for 1.21.2");
    // Forge skipped 1.21.2; the lane carries no pin.
    expect(pinnedLoaderVersion("1.21.2", info, "forge")).toBeNull();
    expect(isAcceptedLoaderBuild("1.21.2-forge-53.0.0", "1.21.2", info, "forge")).toBe(false);
    // Neither Forge nor NeoForge has a 26.4.1 build.
    const info2641 = getVersion(data, "26.4.1");
    if (!info2641) throw new Error("no table entry for 26.4.1");
    expect(pinnedLoaderVersion("26.4.1", info2641, "forge")).toBeNull();
    expect(pinnedLoaderVersion("26.4.1", info2641, "neoforge")).toBeNull();
    expect(isAcceptedLoaderBuild("26.4.1-forge-67.0.6", "26.4.1", info2641, "forge")).toBe(false);
    expect(isAcceptedLoaderBuild("neoforge-26.4.1.0.0-beta", "26.4.1", info2641, "neoforge")).toBe(false);
  });

  it("honors the line's max marker when one is set", async () => {
    const { data, getVersion, isAcceptedLoaderBuild } = await load();
    const info264 = getVersion(data, "26.4");
    if (!info264) throw new Error("no table entry for 26.4");
    const capped = { ...info264, neoforge_max: "26.4.0.16-beta" };
    expect(isAcceptedLoaderBuild("neoforge-26.4.0.15-beta", "26.4", capped, "neoforge")).toBe(true);
    expect(isAcceptedLoaderBuild("neoforge-26.4.0.16-beta", "26.4", capped, "neoforge")).toBe(true);
    expect(isAcceptedLoaderBuild("neoforge-26.4.0.17-beta", "26.4", capped, "neoforge")).toBe(false);
    // The uncapped line takes the same build.
    expect(isAcceptedLoaderBuild("neoforge-26.4.0.17-beta", "26.4", info264, "neoforge")).toBe(true);
    // A typo'd marker must narrow, not vanish: only the floor itself passes.
    const typo = { ...info264, neoforge_max: "26,4,0,16" };
    expect(isAcceptedLoaderBuild("neoforge-26.4.0.15-beta", "26.4", typo, "neoforge")).toBe(true);
    expect(isAcceptedLoaderBuild("neoforge-26.4.0.18-beta", "26.4", typo, "neoforge")).toBe(false);
  });

  it("treats the legacy Forge id shapes as builds of their line", async () => {
    const { data, getVersion, isAcceptedLoaderBuild } = await load();
    const accept = (versionId: string, mc: string) =>
      isAcceptedLoaderBuild(versionId, mc, getVersion(data, mc)!, "forge");
    // "1.21.1-Forge52.1.20": "Forge" strips like a separator, so the floor
    // rule covers the lane, it is not frozen on one build.
    expect(accept("1.21.1-Forge52.1.20", "1.21.1")).toBe(true);
    expect(accept("1.21.1-Forge52.1.21", "1.21.1")).toBe(true);
    expect(accept("1.21.1-Forge52.1.19", "1.21.1")).toBe(false);
    // 1.7.2's floor is 10.12.1.1109.
    expect(accept("1.7.2-Forge10.12.1.1109", "1.7.2")).toBe(true);
    expect(accept("1.7.2-Forge10.12.1.1110", "1.7.2")).toBe(true);
    expect(accept("1.7.2-Forge10.12.1.1108", "1.7.2")).toBe(false);
    // The oldest ids repeat the game version behind the "forge".
    expect(accept("1.12.2-forge1.12.2-14.23.5.2847", "1.12.2")).toBe(true);
    expect(accept("1.12.2-forge1.12.2-14.23.5.2859", "1.12.2")).toBe(true);
    expect(accept("1.12.2-forge1.12.2-14.23.5.2846", "1.12.2")).toBe(false);
    expect(accept("1.8.9-forge1.8.9-11.15.1.2318-1.8.9", "1.8.9")).toBe(true);
    expect(accept("1.8.9-forge1.8.9-11.15.1.2317-1.8.9", "1.8.9")).toBe(false);
  });
});

describe("ensureVersionInstalled", () => {
  /** A NeoForge installer on disk whose install needs no network: the
   *  version JSON it carries, an empty processor list, and the universal jar
   *  and libraries already in place. */
  function offlineInstaller(version: string) {
    const id = `neoforge-${version}`;
    const tmp = join(versionsDir, ".tmp");
    mkdirSync(tmp, { recursive: true });
    writeZip(join(tmp, `neoforge-${version}-installer.jar`), {
      "install_profile.json": { minecraft: "26.4", libraries: [], processors: [] },
      "version.json": {
        id, inheritsFrom: "26.4", mainClass: NEOFORGE.mainClass, libraries: [],
        arguments: { game: [], jvm: [] }, type: "release", releaseTime: "", time: "",
      },
    });
    const files = [
      // The installer copies the universal jar to the plain Maven path.
      ["net", "neoforged", "neoforge", version, `neoforge-${version}.jar`],
      ...NEOFORGE.libraries.map((name) => {
        const [group, artifact, ver] = name.split(":");
        return [...group.split("."), artifact, ver, `${artifact}-${ver}.jar`];
      }),
    ];
    for (const parts of files) {
      const file = join(librariesDir, ...parts);
      mkdirSync(join(file, ".."), { recursive: true });
      writeFileSync(file, "jar");
    }
  }

  it("launches the floor build without touching the network", async () => {
    installBase("26.4");
    install("neoforge-26.4.0.0-beta", "26.4", NEOFORGE);
    install("neoforge-26.4.0.9-beta", "26.4", NEOFORGE);
    install("neoforge-26.4.0.15-beta", "26.4", NEOFORGE);
    const fetchMock = refuseNetwork();
    const { ensureVersionInstalled } = await import("../src/mc/download.js");
    const progress: string[] = [];
    expect(await ensureVersionInstalled("26.4", "neoforge", (m) => progress.push(m))).toBe("neoforge-26.4.0.15-beta");
    expect(progress).toEqual([]);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("launches a newer installed build of the line without touching the network", async () => {
    installBase("26.4");
    install("neoforge-26.4.0.18-beta", "26.4", NEOFORGE);
    const fetchMock = refuseNetwork();
    const { ensureVersionInstalled } = await import("../src/mc/download.js");
    const progress: string[] = [];
    expect(await ensureVersionInstalled("26.4", "neoforge", (m) => progress.push(m))).toBe("neoforge-26.4.0.18-beta");
    expect(progress).toEqual([]);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("installs the floor build instead of launching the older one that is installed", async () => {
    installBase("26.4");
    install("neoforge-26.4.0.0-beta", "26.4", NEOFORGE);
    install("neoforge-26.4.0.9-beta", "26.4", NEOFORGE);
    offlineInstaller("26.4.0.15-beta");
    const fetchMock = refuseNetwork();
    const { ensureVersionInstalled } = await import("../src/mc/download.js");
    const progress: string[] = [];
    expect(await ensureVersionInstalled("26.4", "neoforge", (m) => progress.push(m))).toBe("neoforge-26.4.0.15-beta");
    expect(progress).toContain("Auto-installing 26.4 (neoforge)...");
    expect(progress).toContain("Installing neoforge 26.4.0.15-beta...");
    expect(progress.at(-1)).toBe("Installation complete: neoforge-26.4.0.15-beta");
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
