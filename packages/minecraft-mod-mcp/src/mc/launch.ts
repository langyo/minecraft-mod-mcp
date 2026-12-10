import { existsSync, mkdirSync, readFileSync, writeFileSync, readdirSync } from "node:fs";
import { join, extname, basename } from "node:path";
import { inflateRawSync } from "node:zlib";
import { crossHomedir, isWindows, isMacos } from "../runtime/detector.js";
import type { Library, VersionJson } from "./versionJson.js";
import { collectAllArgs, resolveClasspath, shouldApply, libraryPath } from "./versionJson.js";
import { nativesDir, assetsDir, versionsDir, librariesDir, classpathSeparator, findJavaForVersion, jdkHome, launcherDir, deployModJar, modVersionFromJar } from "./platform.js";
import { loadVersionsData, type VersionsData } from "./versionsData.js";
import { getVersionById, type Loader } from "./versions.js";
import { installedJavaHome, ensureJavaInstalled } from "./javaDownload.js";
import { detectJavas } from "./javaDetect.js";
import { LAUNCHER, PLAYER, GAME, SERVER } from "./defaults.js";

const NATIVE_EXTS = new Set([".dll", ".so", ".dylib", ".jnilib"]);

function ensureOptionsTxt(gameDir: string) {
  const optionsPath = join(gameDir, "options.txt");
  if (existsSync(optionsPath)) return;
  if (!GAME.defaultOptionsTxt) return;
  try {
    writeFileSync(optionsPath, GAME.defaultOptionsTxt + "\n", "utf-8");
  } catch {}
}

function deployModToModsDir(gameDir: string, modJar: string) {
  deployModJar(join(gameDir, SERVER.modsDirName), modJar);
}

function getNativeOsKey(): string {
  if (isWindows()) return "windows";
  if (isMacos()) return "osx";
  return "linux";
}

function extractNatives(libraries: Library[], nDir: string): void {
  if (existsSync(nDir)) {
    const existing = readdirSync(nDir).filter(f => NATIVE_EXTS.has(extname(f).toLowerCase()));
    if (existing.length > 0) return;
  }
  mkdirSync(nDir, { recursive: true });

  const osKey = getNativeOsKey();

  for (const lib of libraries) {
    if (lib.rules && !shouldApply(lib.rules)) continue;

    let nativePath: string | null = null;

    if (lib.natives && lib.natives[osKey]) {
      const nativeClass = lib.natives[osKey] as string;
      if (lib.downloads?.classifiers?.[nativeClass]) {
        const relPath = (lib.downloads.classifiers[nativeClass] as Record<string, unknown>).path as string;
        if (relPath) nativePath = join(librariesDir(), relPath);
      }
      // Legacy native format (<=1.19.3): the classifier jar may be on disk even
      // when the classifier download metadata is absent on the merged entry.
      // Reconstruct the path from the library name + classifier suffix.
      if (!nativePath) {
        const constructed = libraryPath(`${lib.name}:${nativeClass}`);
        if (existsSync(constructed)) nativePath = constructed;
      }
    }

    // Modern native format (1.19.4+): natives are their own library entries,
    // e.g. name "org.lwjgl:lwjgl:3.3.1:natives-linux".
    if (!nativePath && lib.name.includes("natives")) {
      nativePath = libraryPath(lib.name);
    }

    if (!nativePath || !existsSync(nativePath)) continue;

    extractNativeJar(nativePath, nDir);
  }
}

// Exported for tests/launchNatives.test.ts.
export function extractNativeJar(jarPath: string, outDir: string): void {
  const buf = readFileSync(jarPath);

  let endPos = -1;
  for (let i = buf.length - 22; i >= 0; i--) {
    if (buf[i] === 0x50 && buf[i + 1] === 0x4b && buf[i + 2] === 0x05 && buf[i + 3] === 0x06) {
      endPos = i;
      break;
    }
  }
  if (endPos < 0) return;

  const cdOffset = buf.readUInt32LE(endPos + 16);
  const cdSize = buf.readUInt32LE(endPos + 12);
  const cdEnd = cdOffset + cdSize;

  let pos = cdOffset;
  while (pos + 46 <= cdEnd) {
    if (buf.readUInt32LE(pos) !== 0x02014b50) break;
    const nameLen = buf.readUInt16LE(pos + 28);
    const extraLen = buf.readUInt16LE(pos + 30);
    const commentLen = buf.readUInt16LE(pos + 32);
    // Central directory sizes/method: always present, even for entries
    // written in streaming mode (data descriptors), where the local header
    // leaves them zeroed.
    const cdFlags = buf.readUInt16LE(pos + 8);
    const cdMethod = buf.readUInt16LE(pos + 10);
    const cdCSize = buf.readUInt32LE(pos + 20);
    const localOffset = buf.readUInt32LE(pos + 42);
    const name = buf.subarray(pos + 46, pos + 46 + nameLen).toString("utf-8");
    pos += 46 + nameLen + extraLen + commentLen;

    if (name.endsWith("/")) continue;
    const ext = extname(name).toLowerCase();
    if (!NATIVE_EXTS.has(ext)) continue;

    const fileName = basename(name);
    const outPath = join(outDir, fileName);
    if (existsSync(outPath)) continue;

    const lNameLen = buf.readUInt16LE(localOffset + 26);
    const lExtraLen = buf.readUInt16LE(localOffset + 28);
    const lMethod = buf.readUInt16LE(localOffset + 8);
    const lCSize = buf.readUInt32LE(localOffset + 18);
    // jtracy 1.14.42 (MC 26.4's JVM tracer) ships its natives jar in
    // streaming mode: local header csize = 0, real sizes follow the data in
    // a data descriptor. Inflate the central-directory size then, or the
    // empty slice dies with Z_BUF_ERROR.
    const method = lCSize === 0 && (cdFlags & 0x8) !== 0 ? cdMethod : lMethod;
    const csize = lCSize === 0 && (cdFlags & 0x8) !== 0 ? cdCSize : lCSize;
    const dataStart = localOffset + 30 + lNameLen + lExtraLen;

    if (method === 0) {
      writeFileSync(outPath, buf.subarray(dataStart, dataStart + csize));
    } else if (method === 8) {
      const compressed = buf.subarray(dataStart, dataStart + csize);
      const decompressed = inflateRawSync(compressed);
      writeFileSync(outPath, decompressed);
    }
  }
}

export interface LaunchConfig {
  versionId: string;
  mcDir?: string;
  loader: Loader;
  modJar?: string;
  mcpPort?: number;
  /** Shared bearer token for the mod HTTP API; passed via MC_MCP_TOKEN (issue #81). */
  mcpToken?: string;
  dryRun?: boolean;
  maxMemoryMb?: number;
  minMemoryMb?: number;
  extraJvmArgs?: string;
  extraGameArgs?: string;
  javaPath?: string;
  playerName?: string;
  uuid?: string;
  accessToken?: string;
  userType?: string;
  width?: number;
  height?: number;
  fullscreen?: boolean;
}

export interface LaunchCommand {
  java: string;
  args: string[];
  classpath: string;
  mainClass: string;
  javaVersion: number;
  /**
   * Extra environment for the game process. Secrets travel here rather than
   * in args: command lines are visible to other users in process listings,
   * a process's environment is not (issue #81).
   */
  env: Record<string, string>;
}

const LEGACY_JVM_ARGS = [
  "--add-opens", "java.base/java.lang=ALL-UNNAMED",
  "--add-opens", "java.base/java.lang.reflect=ALL-UNNAMED",
  "--add-opens", "java.base/java.util.jar=ALL-UNNAMED",
  "--add-opens", "java.base/java.util.zip=ALL-UNNAMED",
  "--add-opens", "java.base/jdk.internal.loader=ALL-UNNAMED",
  "--add-opens", "java.base/java.io=ALL-UNNAMED",
  "--add-opens", "java.base/sun.nio.ch=ALL-UNNAMED",
];

function inferJavaFromVersion(vj: VersionJson): number {
  const id = (vj.inheritsFrom ?? vj.id ?? "").replace(/-/g, ".");
  // MC 26.x (the 2026 release line) requires Java 25.
  if (/^26\./.test(id)) return 25;
  const m = id.match(/1\.(\d+)/);
  if (!m) return GAME.javaVersionFallback;
  const minor = parseInt(m[1]);
  if (minor >= 20) return 21;
  if (minor >= 17) return 17;
  return 8;
}

function findExactJava(targetVersion: number): string | null {
  const home = jdkHome(targetVersion);
  if (home) {
    const exe = isWindows() ? join(home, "bin", "java.exe") : join(home, "bin", "java");
    if (existsSync(exe)) return exe;
  }

  const all = detectJavas();
  const match = all.find(j => j.version === targetVersion);
  if (match) {
    const exe = isWindows() ? join(match.path, "bin", "java.exe") : join(match.path, "bin", "java");
    if (existsSync(exe)) return exe;
  }

  return null;
}

export async function ensureJavaForLaunch(
  config: LaunchConfig,
  vj: VersionJson,
  data?: VersionsData,
  onProgress?: (msg: string) => void,
): Promise<string> {
  if (config.javaPath && existsSync(config.javaPath)) return config.javaPath;

  const vd = data ?? loadVersionsData();
  let versionInfo = getVersionById(vd, config.versionId);
  if (!versionInfo) {
    const mcVer = vj.inheritsFrom ?? vj.id ?? config.versionId;
    versionInfo = getVersionById(vd, mcVer);
  }
  const targetJava = versionInfo?.java ?? inferJavaFromVersion(vj);

  const cached = installedJavaHome(targetJava);
  if (cached) {
    return isWindows() ? join(cached, "bin", "java.exe") : join(cached, "bin", "java");
  }

  const exact = findExactJava(targetJava);
  if (exact) return exact;

  const home = await ensureJavaInstalled(targetJava, onProgress);
  return isWindows() ? join(home, "bin", "java.exe") : join(home, "bin", "java");
}

export function buildLaunchCommand(config: LaunchConfig, vj: VersionJson, data?: VersionsData): LaunchCommand {
  const vd = data ?? loadVersionsData();
  const mcDir = config.mcDir ?? join(crossHomedir(), ".minecraft");
  ensureOptionsTxt(mcDir);

  // Deploy the mod JAR into the instance's mods/ directory for every loader.
  // All three loaders discover mods from mods/ — the jar must NOT also enter
  // the classpath: on module-aware Forge (1.17+) the duplicate Automatic-Module
  // triggers "ResolutionException: module mcpmod contains package ..." at boot.
  if (config.modJar && existsSync(config.modJar) && !config.dryRun) {
    deployModToModsDir(mcDir, config.modJar);
  }

  let versionInfo = getVersionById(vd, config.versionId);
  if (!versionInfo) {
    const mcVer = vj.inheritsFrom ?? vj.id ?? config.versionId;
    versionInfo = getVersionById(vd, mcVer);
  }
  const targetJavaVersion = versionInfo?.java ?? inferJavaFromVersion(vj);
  const java = config.javaPath || findJavaForVersion(targetJavaVersion);

  const classpathPaths = resolveClasspath(vj.libraries);

  const inheritsFrom = vj.inheritsFrom ?? versionInfo?.mc_version ?? config.versionId;
  // Forge 1.17-1.20.4 (bootstraplauncher layout) puts a patched Minecraft on
  // the module path; adding the vanilla base jar to the classpath as well
  // creates a second Automatic-Module (_1._17._1) and JPMS aborts with
  // "Modules ... and minecraft export package net.minecraft...".
  const bootstrapLayout = (vj.libraries ?? []).some(
    (l) => typeof l.name === "string" && l.name.startsWith("cpw.mods:bootstraplauncher"),
  );
  const baseJar = join(versionsDir(), inheritsFrom, `${inheritsFrom}.jar`);
  if (existsSync(baseJar) && !bootstrapLayout) classpathPaths.push(baseJar);

  const versionJar = join(versionsDir(), config.versionId, `${config.versionId}.jar`);
  if (existsSync(versionJar) && versionJar !== baseJar) classpathPaths.push(versionJar);

  const needsSortFix = needsLegacySortFix(config.versionId, targetJavaVersion);
  let sortFixApplied = false;
  if (needsSortFix) {
    const sortFixJar = join(launcherDir(), "legacyfix", "sortfix-tweaker.jar");
    if (existsSync(sortFixJar)) {
      classpathPaths.unshift(sortFixJar);
      sortFixApplied = true;
    }
  }

  const sep = classpathSeparator();
  const classpath = classpathPaths.join(sep);

  const { jvmArgs, gameArgs } = collectAllArgs(vj);

  const ndir = nativesDir(config.versionId);
  extractNatives(vj.libraries, ndir);
  const aDir = assetsDir();
  const assetsIndex = vj.assets ?? inheritsFrom;
  const libDir = librariesDir();

  const allArgs: string[] = [];

  if (config.maxMemoryMb) allArgs.push(`-Xmx${config.maxMemoryMb}m`);
  if (config.minMemoryMb) allArgs.push(`-Xms${config.minMemoryMb}m`);

  if (existsSync(ndir)) {
    allArgs.push(`-Djava.library.path=${ndir}`);
  }

  if (config.mcpPort) {
    allArgs.push(`-Dmcp.port=${config.mcpPort}`);
  }

  // Pin the screenshot workspace to <game dir>/screenshots so it does not
  // depend on the process working directory (issue #81). Only when the
  // operator has not set one; a user -Dmcp.screenshot.dir arrives later in
  // the arg list and wins.
  if (!process.env.MC_MCP_SCREENSHOT_DIR) {
    allArgs.push(`-Dmcp.screenshot.dir=${join(mcDir, "screenshots")}`);
  }

  // Report the deployed jar's version when its name carries one; otherwise
  // leave it to the mod (jar manifest), since a guess would misreport what
  // actually runs. Never a hardcoded constant (issue #81).
  const modVersion = config.modJar ? modVersionFromJar(config.modJar) : null;
  if (modVersion) allArgs.push(`-Dmcp.mod.version=${modVersion}`);
  allArgs.push(`-Dmcp.mod.loader=${config.loader ?? "forge"}`);
  // Launching through this launcher is the operator's consent to agent
  // control, so MCP control mode may be entered remotely (issue #81 gate).
  allArgs.push("-Dmcp.remote_control=true");

  if (targetJavaVersion >= 9) {
    allArgs.push(...LEGACY_JVM_ARGS);
  }

  if (versionInfo && isLegacyForge(config.versionId, versionInfo)) {
    allArgs.push("-Dfml.ignoreInvalidMinecraftCertificates=true");
  }

  if (config.extraJvmArgs) {
    for (const arg of config.extraJvmArgs.split(/\s+/)) {
      if (arg) allArgs.push(arg);
    }
  }

  const hasCpInJvm = jvmArgs.some((a) => a.includes("${classpath}"));

  const resolvedJvm = jvmArgs.map((arg) =>
    arg
      .replace(/\$\{natives_directory\}/g, ndir)
      .replace(/\$\{launcher_name\}/g, LAUNCHER.name)
      .replace(/\$\{launcher_version\}/g, LAUNCHER.version)
      .replace(/\$\{classpath\}/g, classpath)
      .replace(/\$\{classpath_separator\}/g, sep)
      .replace(/\$\{library_directory\}/g, libDir)
      .replace(/\$\{version_name\}/g, config.versionId)
      .replace(/\$\{game_directory\}/g, mcDir)
      .replace(/\$\{assets_root\}/g, aDir)
      .replace(/\$\{game_assets\}/g, aDir)
      .replace(/\$\{assets_index_name\}/g, assetsIndex)
  );
  allArgs.push(...resolvedJvm);

  if (!hasCpInJvm && classpath) {
    allArgs.push("-cp", classpath);
  }

  allArgs.push(vj.mainClass);

  const playerName = config.playerName ?? PLAYER.defaultName;
  const uuid = config.uuid ?? PLAYER.defaultUuid;
  const accessToken = config.accessToken ?? PLAYER.defaultAccessToken;
  const userType = config.userType ?? PLAYER.defaultUserType;

  const resolvedGame = gameArgs.map((arg) =>
    arg
      .replace(/\$\{auth_player_name\}/g, playerName)
      .replace(/\$\{version_name\}/g, config.versionId)
      .replace(/\$\{game_directory\}/g, mcDir)
      .replace(/\$\{assets_root\}/g, aDir)
      .replace(/\$\{game_assets\}/g, aDir)
      .replace(/\$\{assets_index_name\}/g, assetsIndex)
      .replace(/\$\{auth_uuid\}/g, uuid)
      .replace(/\$\{auth_access_token\}/g, accessToken)
      .replace(/\$\{user_type\}/g, userType)
      .replace(/\$\{version_type\}/g, LAUNCHER.versionType)
      .replace(/\$\{natives_directory\}/g, ndir)
      .replace(/\$\{launcher_name\}/g, LAUNCHER.nameGame)
      .replace(/\$\{launcher_version\}/g, LAUNCHER.version)
      .replace(/\$\{classpath\}/g, classpath)
      .replace(/\$\{classpath_separator\}/g, sep)
      .replace(/\$\{library_directory\}/g, libDir)
      .replace(/\$\{resolution_width\}/g, String(config.width ?? GAME.defaultWidth))
      .replace(/\$\{resolution_height\}/g, String(config.height ?? GAME.defaultHeight))
      .replace(/\$\{clientid\}/g, "")
      .replace(/\$\{auth_xuid\}/g, "")
      .replace(/\$\{user_properties\}/g, "{}")
  );
  allArgs.push(...resolvedGame);

  if (sortFixApplied) {
    allArgs.push("--tweakClass", "mcp.fix.SortFixTweaker");
  }

  if (config.fullscreen) {
    allArgs.push("--fullscreen");
  }

  if (config.extraGameArgs) {
    for (const arg of config.extraGameArgs.split(/\s+/)) {
      if (arg) allArgs.push(arg);
    }
  }

  const env: Record<string, string> = {};
  if (config.mcpToken) env.MC_MCP_TOKEN = config.mcpToken;

  return { java, args: allArgs, classpath, mainClass: vj.mainClass, javaVersion: targetJavaVersion, env };
}

const SORT_FIX_PREFIXES = ["1.7.2", "1.7.10", "1.6", "1.5"];

function needsLegacySortFix(versionId: string, javaVersion: number): boolean {
  if (javaVersion !== 8) return false;
  return SORT_FIX_PREFIXES.some(p => versionId.startsWith(p));
}

function isLegacyForge(versionId: string, info: { mc_version: string; forge?: string | null }): boolean {
  if (!info.forge) return false;
  const mc = info.mc_version;
  const parts = mc.split(".").map(Number);
  if (parts.length < 2) return false;
  return parts[0] === 1 && parts[1] <= 12;
}
