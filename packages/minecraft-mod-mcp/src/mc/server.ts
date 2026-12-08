import { existsSync, mkdirSync, readFileSync, writeFileSync, openSync, closeSync, copyFileSync, readdirSync, symlinkSync, statSync, rmSync, realpathSync, fstatSync, readSync } from "node:fs";
import { join, dirname } from "node:path";
import { tmpdir } from "node:os";
import { execSync, execFileSync } from "node:child_process";
import { serverDir } from "./settings.js";
import { assertAllowedProgram, JAVA_ALLOWLIST, SERVER_SCRIPT_ALLOWLIST, spawnDetached } from "./spawnGuard.js";
import { downloadFile, downloadForgeInstaller, downloadFabricLoader, downloadNeoforgeInstaller } from "./download.js";
import { loadVersion } from "./versionJson.js";
import { spawn, type ChildProcess } from "node:child_process";
import { findJavaForVersion, librariesDir, versionsDir } from "./platform.js";
import { isWindows, isMacos } from "../runtime/detector.js";
import { loadVersionsData } from "./versionsData.js";
import { getVersion, getVersionForLoader, hasFabric, DEFAULT_FABRIC_LOADER_VERSION, type Loader } from "./versions.js";
import { DOWNLOAD, GAME, SERVER, FABRIC, BUILD, type ServerType, SERVER_TYPES } from "./defaults.js";
import { fetchWithFallback, javaProxyArgs, gradleProxyEnv } from "./proxy.js";

export interface ServerProperties {
  serverPort?: number;
  motd?: string;
  maxPlayers?: number;
  gamemode?: string;
  difficulty?: string;
  onlineMode?: boolean;
  pvp?: boolean;
  viewDistance?: number;
  simulationDistance?: number;
  levelSeed?: string;
  levelName?: string;
  levelType?: string;
  generateStructures?: boolean;
  whiteList?: boolean;
  enforceWhitelist?: boolean;
  opPermissionLevel?: number;
  bindAddress?: string;
  [key: string]: string | number | boolean | undefined;
}

export interface ServerSetup {
  serverDir: string;
  jarPath: string;
  versionId: string;
  mcVersion: string;
  serverType: ServerType;
  javaVersion: number;
}

export interface LaunchServerOpts {
  javaPath?: string;
  javaVersion?: number;
  maxMemoryMb?: number;
  minMemoryMb?: number;
  extraJvmArgs?: string;
  extraGameArgs?: string;
  port?: number;
}

export interface LaunchedServer {
  process: ChildProcess;
  port: number;
  dir: string;
  /** When the process was started. What a server wrote before is not this run's. */
  startedAt: number;
  /** The file the console output of the server goes to, and where this run starts in it. */
  consoleLog: { path: string; offset: number };
}

const MANIFEST_URL = DOWNLOAD.versionManifestV2Url;

function generateServerProperties(overrides: ServerProperties): string {
  const props: Record<string, string> = {
    "enable-jmx-monitoring": "false",
    "rcon.port": String(SERVER.rconPort),
    "level-seed": overrides.levelSeed ?? "",
    "gamemode": overrides.gamemode ?? "survival",
    "enable-command-block": "true",
    "enable-query": "false",
    "generator-settings": `{"layers":[{"block":"minecraft:stone","height":1}],"biome":"minecraft:the_void"}`,
    "level-name": overrides.levelName ?? "world",
    "motd": overrides.motd ?? "MCP Server",
    "query.port": String(overrides.serverPort ?? GAME.defaultServerPort),
    "pvp": String(overrides.pvp ?? true),
    "generate-structures": String(overrides.generateStructures ?? false),
    "max-chained-neighbor-updates": "1000000",
    "difficulty": overrides.difficulty ?? "easy",
    "network-compression-threshold": String(SERVER.networkCompressionThreshold),
    "max-tick-time": String(SERVER.maxTickTime),
    "require-resource-pack": "false",
    "use-native-transport": "true",
    "max-players": String(overrides.maxPlayers ?? SERVER.maxPlayers),
    "online-mode": String(overrides.onlineMode ?? false),
    "enable-status": "true",
    "allow-flight": "true",
    "initial-disabled-packs": "",
    "broadcast-rcon-to-ops": "true",
    "view-distance": String(overrides.viewDistance ?? SERVER.viewDistance),
    "resource-pack": "",
    "server-ip": overrides.bindAddress ?? SERVER.bindAddress,
    "resource-pack-prompt": "",
    "allow-nether": "true",
    "server-port": String(overrides.serverPort ?? GAME.defaultServerPort),
    "enable-rcon": "false",
    "sync-chunk-writes": "true",
    "op-permission-level": String(overrides.opPermissionLevel ?? 4),
    "prevent-proxy-connections": "false",
    "hide-online-players": "false",
    "resource-pack-sha1": "",
    "entity-broadcast-range-percentage": "100",
    "simulation-distance": String(overrides.simulationDistance ?? SERVER.simulationDistance),
    "rcon.password": "",
    "player-idle-timeout": "0",
    "force-gamemode": "false",
    "rate-limit": "0",
    "hardcore": "false",
    "white-list": String(overrides.whiteList ?? false),
    "broadcast-console-to-ops": "true",
    "spawn-npcs": "true",
    "spawn-animals": "true",
    "function-permission-level": "2",
    "initial-enabled-packs": "vanilla",
    "level-type": overrides.levelType ?? "flat",
    "text-filtering-config": "",
    "spawn-monsters": "true",
    "enforce-whitelist": String(overrides.enforceWhitelist ?? false),
    "max-world-size": String(SERVER.maxWorldSize),
  };

  return Object.entries(props).map(([k, v]) => `${k}=${v}`).join("\n") + "\n";
}

interface ServerDownloadInfo {
  url: string;
  sha1?: string;
}

async function fetchJson(url: string): Promise<any> {
  const mod = await import("node:https");
  return new Promise((resolve, reject) => {
    mod.get(url, { headers: { "User-Agent": SERVER.userAgent } }, (res) => {
      if (res.statusCode && res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        fetchJson(res.headers.location).then(resolve, reject);
        return;
      }
      let data = "";
      res.on("data", (c: Buffer) => (data += c));
      res.on("end", () => {
        try { resolve(JSON.parse(data)); }
        catch { reject(new Error(`Invalid JSON from ${url}`)); }
      });
      res.on("error", reject);
    }).on("error", reject);
  });
}

async function fetchVanillaServerUrl(mcVersion: string): Promise<ServerDownloadInfo> {
  const manifest = await fetchJson(MANIFEST_URL);
  const entry = manifest.versions?.find((v: { id: string }) => v.id === mcVersion);
  if (!entry?.url) throw new Error(`MC ${mcVersion} not found in version manifest`);
  const vj = await fetchJson(entry.url);
  const server = vj?.downloads?.server;
  if (!server?.url) throw new Error(`No server download for ${mcVersion}`);
  return { url: server.url, sha1: server.sha1 };
}

async function ensureVanillaServerJar(mcVersion: string, sDir: string, onProgress?: (msg: string) => void): Promise<string> {
  let serverUrl: string | undefined;
  let serverSha: string | undefined;

  try {
    const baseVj = loadVersion(mcVersion);
    serverUrl = baseVj.downloads?.server?.url;
    serverSha = baseVj.downloads?.server?.sha1;
  } catch {}

  if (!serverUrl) {
    onProgress?.(`Fetching server info for ${mcVersion} from Mojang...`);
    const info = await fetchVanillaServerUrl(mcVersion);
    serverUrl = info.url;
    serverSha = info.sha1;
  }

  const jarPath = join(sDir, `server-${mcVersion}.jar`);
  if (!existsSync(jarPath)) {
    if (!serverUrl) throw new Error(`No server download available for ${mcVersion}`);
    onProgress?.(`Downloading server JAR for ${mcVersion}...`);
    await downloadFile(serverUrl, jarPath, serverSha);
  } else {
    onProgress?.(`Server JAR already exists.`);
  }
  return jarPath;
}

async function downloadPaperServer(mcVersion: string, sDir: string, onProgress?: (msg: string) => void): Promise<string> {
  onProgress?.(`Querying Paper API for ${mcVersion}...`);
  const projectData = await fetchJson(SERVER.paperApiUrl);
  const versionEntry = projectData.versions?.find((v: string) => v === mcVersion);
  if (!versionEntry) throw new Error(`Paper does not support MC ${mcVersion}`);

  const buildsData = await fetchJson(`${SERVER.paperApiUrl}/versions/${mcVersion}/builds`);
  const builds = buildsData.builds as Array<{ build: number; downloads: Record<string, { name: string; sha256: string }> }>;
  if (!builds || builds.length === 0) throw new Error(`No Paper builds found for ${mcVersion}`);

  const latestBuild = builds[builds.length - 1];
  const appName = Object.keys(latestBuild.downloads)[0];
  if (!appName) throw new Error(`No download found in Paper build ${latestBuild.build}`);

  const download = latestBuild.downloads[appName];
  const url = `${SERVER.paperApiUrl}/versions/${mcVersion}/builds/${latestBuild.build}/downloads/${download.name}`;

  const jarPath = join(sDir, `paper-${mcVersion}-${latestBuild.build}.jar`);
  if (!existsSync(jarPath)) {
    onProgress?.(`Downloading Paper ${mcVersion} build ${latestBuild.build}...`);
    await downloadFile(url, jarPath);
  } else {
    onProgress?.(`Paper server JAR already exists.`);
  }
  return jarPath;
}

function buildCacheDir(): string {
  const d = join(tmpdir(), "minecraft-mcp-build");
  if (!existsSync(d)) mkdirSync(d, { recursive: true });
  return d;
}

const PORTABLE_GIT_DIR = BUILD.portableGitDirName;

function findSystemGitDir(): string | null {
  const gitExe = isWindows() ? "git.exe" : "git";
  const candidates: string[] = [];

  try {
    const prog = isWindows() ? "where" : "which";
    const which = execFileSync(prog, [gitExe], { encoding: "utf-8", timeout: 5000 }).trim();
    const first = which.split(/\r?\n/)[0].trim();
    if (first) {
      const gitDir = dirname(dirname(first));
      if (existsSync(join(gitDir, "bin", gitExe))) return gitDir;
    }
  } catch {}

  if (isWindows()) {
    const pf = process.env.ProgramFiles;
    const pf86 = process.env["ProgramFiles(x86)"];
    const localApp = process.env.LocalAppData;
    if (pf) candidates.push(join(pf, "Git"));
    if (pf86) candidates.push(join(pf86, "Git"));
    if (localApp) candidates.push(join(localApp, "Programs", "Git"));
    candidates.push(join(process.env.SystemDrive || "C:", "Git"));
  } else if (isMacos()) {
    candidates.push(
      "/usr/local",
      "/opt/homebrew",
      "/usr",
    );
    try {
      const brew = execSync("brew --prefix git 2>/dev/null", { encoding: "utf-8", timeout: 5000 }).trim();
      if (brew) candidates.push(brew);
    } catch {}
  } else {
    candidates.push(
      "/usr",
      "/usr/local",
    );
  }

  for (const dir of candidates) {
    if (existsSync(join(dir, "bin", gitExe))) return dir;
  }
  return null;
}

function linkSystemGit(workDir: string): void {
  const wrapper = join(workDir, PORTABLE_GIT_DIR);
  const gitLink = join(wrapper, "PortableGit");
  const gitExe = isWindows() ? "git.exe" : "git";

  if (existsSync(join(gitLink, "bin", gitExe))) return;

  const sysGit = findSystemGitDir();
  if (!sysGit) return;

  if (!existsSync(wrapper)) mkdirSync(wrapper, { recursive: true });
  if (existsSync(gitLink)) {
    try { rmSync(gitLink, { recursive: true, force: true }); } catch { return; }
  }
  try { symlinkSync(sysGit, gitLink, isWindows() ? "junction" : "dir"); } catch { /* symlink failed */ }
}

async function runBuildTools(mcVersion: string, sDir: string, javaPath: string, targets: string[], onProgress?: (msg: string) => void): Promise<string> {
  const jarName = targets[0] === "craftbukkit" ? `craftbukkit-${mcVersion}.jar` : `spigot-${mcVersion}.jar`;
  const jarPath = join(sDir, jarName);
  if (existsSync(jarPath)) {
    onProgress?.(`${jarName} already exists.`);
    return jarPath;
  }

  const workDir = join(buildCacheDir(), `${mcVersion}-${targets[0]}`);
  if (!existsSync(workDir)) mkdirSync(workDir, { recursive: true });

  const buildToolsJar = join(workDir, "BuildTools.jar");
  if (!existsSync(buildToolsJar)) {
    onProgress?.(`Downloading BuildTools...`);
    await downloadFile(SERVER.buildToolsUrl, buildToolsJar);
  }

  linkSystemGit(workDir);

  onProgress?.(`Compiling ${targets.join(" + ")} for ${mcVersion} via BuildTools (may take a few minutes)...`);
  const proxyArgs = javaProxyArgs();
  const sslArgs = proxyArgs.length > 0 && isWindows() ? ["-Djavax.net.ssl.trustStoreType=Windows-ROOT"] : [];
  const args = [...proxyArgs, ...sslArgs, "-jar", buildToolsJar, "--rev", mcVersion, ...targets.map(t => `--compile ${t}`).flatMap(s => s.split(" "))];

  return new Promise((resolve, reject) => {
    assertAllowedProgram(javaPath, JAVA_ALLOWLIST);
    const child = spawn(javaPath, args, { cwd: workDir, stdio: ["ignore", "pipe", "pipe"], env: { ...process.env, ...gradleProxyEnv() } });
    let stderr = "";
    child.stdout?.on("data", (c: Buffer) => { const msg = c.toString().trim(); if (msg) onProgress?.(msg); });
    child.stderr?.on("data", (c: Buffer) => { stderr += c.toString(); });

    child.on("close", (code) => {
      let found: string | null = null;
      for (const sub of [workDir, join(workDir, "Spigot"), join(workDir, "CraftBukkit"), "."]) {
        const candidate = join(sub, jarName);
        if (existsSync(candidate)) { found = candidate; break; }
      }
      if (found) {
        mkdirSync(sDir, { recursive: true });
        copyFileSync(found, jarPath);
        onProgress?.(`${jarName} compiled successfully.`);
        resolve(jarPath);
        return;
      }
      reject(new Error(`BuildTools failed (exit ${code}): ${stderr.slice(-500)}`));
    });
    child.on("error", reject);
  });
}

function findForgeServerJar(forgeVersion: string): string | null {
  const patterns = [
    `forge-${forgeVersion}-universal.jar`,
    `forge-${forgeVersion}.jar`,
  ];
  const libBase = join(librariesDir(), "net", "minecraftforge", "forge", forgeVersion);
  for (const p of patterns) {
    const fullPath = join(libBase, p);
    if (existsSync(fullPath)) return fullPath;
  }
  return null;
}

function findFabricServerJar(mcVersion: string): string | null {
  const loaderVer = DEFAULT_FABRIC_LOADER_VERSION;
  const vId = `fabric-loader-${loaderVer}-${mcVersion}`;
  const vDir = join(versionsDir(), vId);
  if (!existsSync(vDir)) return null;

  const jarName = `fabric-server-launch.jar`;
  const libBase = join(librariesDir(), "net", "fabricmc", "fabric-loader", loaderVer);
  const universalPath = join(libBase, `fabric-loader-${loaderVer}.jar`);
  if (existsSync(universalPath)) return universalPath;

  for (const entry of readdirSync(vDir)) {
    if (entry.endsWith(".jar")) return join(vDir, entry);
  }
  return null;
}

async function installForgeServer(mcVersion: string, forgeVersion: string, sDir: string, javaPath: string, onProgress?: (msg: string) => void): Promise<string> {
  const vanillaJar = await ensureVanillaServerJar(mcVersion, sDir, onProgress);

  const serverJarName = `forge-${mcVersion}-${forgeVersion}-server.jar`;
  const serverJarPath = join(sDir, serverJarName);
  if (existsSync(serverJarPath)) {
    onProgress?.(`Forge server JAR already exists.`);
    return serverJarPath;
  }

  const forgeMavenBase = `${DOWNLOAD.forgeMavenUrl}net/minecraftforge/forge/${forgeVersion}`;
  const installerUrl = `${forgeMavenBase}/forge-${forgeVersion}-installer.jar`;
  const installerPath = join(sDir, `forge-${forgeVersion}-installer.jar`);

  if (!existsSync(installerPath)) {
    onProgress?.(`Downloading Forge installer ${forgeVersion}...`);
    await downloadFile(installerUrl, installerPath);
  }

  onProgress?.(`Running Forge server installer...`);
  await new Promise<void>((resolve, reject) => {
    const proxyArgs = javaProxyArgs();
    assertAllowedProgram(javaPath, JAVA_ALLOWLIST);
    const child = spawn(javaPath, [...proxyArgs, "-jar", installerPath, "--installServer", sDir], {
      cwd: sDir,
      stdio: ["ignore", "pipe", "pipe"],
    });
    let stderr = "";
    child.stdout?.on("data", (c: Buffer) => { const msg = c.toString().trim(); if (msg) onProgress?.(msg); });
    child.stderr?.on("data", (c: Buffer) => { stderr += c.toString(); });
    child.on("close", (code) => {
      if (code !== 0 && !existsSync(serverJarPath)) {
        const altNames = [
          `forge-${forgeVersion}.jar`,
          `${mcVersion}-${forgeVersion}-server.jar`,
        ];
        for (const alt of altNames) {
          const altPath = join(sDir, alt);
          if (existsSync(altPath)) { resolve(); return; }
        }
      }
      if (existsSync(serverJarPath)) resolve();
      else {
        for (const entry of readdirSync(sDir)) {
          if (entry.includes("forge") && entry.endsWith(".jar") && !entry.includes("installer")) {
            resolve();
            return;
          }
        }
        reject(new Error(`Forge server install failed (exit ${code}): ${stderr.slice(-500)}`));
      }
    });
    child.on("error", reject);
  });

  for (const entry of readdirSync(sDir)) {
    if (entry.includes("forge") && entry.endsWith(".jar") && !entry.includes("installer")) {
      return join(sDir, entry);
    }
  }
  return serverJarPath;
}

async function installFabricServer(mcVersion: string, sDir: string, javaPath: string, onProgress?: (msg: string) => void): Promise<string> {
  const vanillaJar = await ensureVanillaServerJar(mcVersion, sDir, onProgress);

  for (const name of ["fabric-server-launch.jar", `fabric-server-launch-${mcVersion}.jar`]) {
    if (existsSync(join(sDir, name))) {
      onProgress?.(`Fabric server JAR already exists.`);
      return join(sDir, name);
    }
  }

  const metaResp = await fetchWithFallback(`${DOWNLOAD.fabricMetaUrl}/${mcVersion}`);
  if (!metaResp.ok) throw new Error(`Failed to fetch Fabric loaders for ${mcVersion}: HTTP ${metaResp.status}`);
  const loaders = await metaResp.json() as Array<{ loader: { version: string; stable: boolean } }>;
  const stableLoader = loaders.find(l => l.loader.stable);
  const loaderVer = stableLoader?.loader.version ?? loaders[0]?.loader.version;
  if (!loaderVer) throw new Error(`No Fabric loader found for ${mcVersion}`);

  const instVer = FABRIC.defaultInstallerVersion;
  const installerUrl = `${FABRIC.mavenBaseUrl}/net/fabricmc/fabric-installer/${instVer}/fabric-installer-${instVer}.jar`;
  const installerPath = join(sDir, "fabric-installer.jar");
  if (!existsSync(installerPath)) {
    onProgress?.(`Downloading Fabric installer...`);
    await downloadFile(installerUrl, installerPath);
  }

  onProgress?.(`Running Fabric server installer (loader ${loaderVer})...`);
  await new Promise<void>((resolve, reject) => {
    assertAllowedProgram(javaPath, JAVA_ALLOWLIST);
    const child = spawn(javaPath, [
      "-jar", installerPath, "server",
      "-mcversion", mcVersion,
      "-loader", loaderVer,
      "-dir", sDir,
      "-downloadMinecraft",
    ], { cwd: sDir, stdio: ["ignore", "pipe", "pipe"] });
    let stderr = "";
    child.stdout?.on("data", (c: Buffer) => { const msg = c.toString().trim(); if (msg) onProgress?.(msg); });
    child.stderr?.on("data", (c: Buffer) => { stderr += c.toString(); });
    child.on("close", (code) => {
      if (existsSync(join(sDir, "fabric-server-launch.jar"))) resolve();
      else reject(new Error(`Fabric installer failed (exit ${code}): ${stderr.slice(-500)}`));
    });
    child.on("error", reject);
  });

  return join(sDir, "fabric-server-launch.jar");
}

async function installNeoForgeServer(neoforgeVersion: string, mcVersion: string, sDir: string, javaPath: string, onProgress?: (msg: string) => void): Promise<string> {
  const vanillaJar = await ensureVanillaServerJar(mcVersion, sDir, onProgress);

  const serverJarName = `neoforge-${neoforgeVersion}-server.jar`;
  const serverJarPath = join(sDir, serverJarName);
  if (existsSync(serverJarPath)) {
    onProgress?.(`NeoForge server JAR already exists.`);
    return serverJarPath;
  }

  const installerUrl = `${DOWNLOAD.neoforgeMavenUrl}net/neoforged/neoforge/${neoforgeVersion}/neoforge-${neoforgeVersion}-installer.jar`;
  const installerPath = join(sDir, `neoforge-${neoforgeVersion}-installer.jar`);

  if (!existsSync(installerPath)) {
    onProgress?.(`Downloading NeoForge installer ${neoforgeVersion}...`);
    await downloadFile(installerUrl, installerPath);
  }

  onProgress?.(`Running NeoForge server installer...`);
  const proxyArgs = javaProxyArgs();
  await new Promise<void>((resolve, reject) => {
    assertAllowedProgram(javaPath, JAVA_ALLOWLIST);
    const child = spawn(javaPath, [...proxyArgs, "-jar", installerPath, "--installServer", sDir], {
      cwd: sDir,
      stdio: ["ignore", "pipe", "pipe"],
    });
    let stderr = "";
    child.stdout?.on("data", (c: Buffer) => { const msg = c.toString().trim(); if (msg) onProgress?.(msg); });
    child.stderr?.on("data", (c: Buffer) => { stderr += c.toString(); });
    child.on("close", (code) => {
      for (const entry of readdirSync(sDir)) {
        if ((entry.includes("neoforge") || entry.includes("server")) && entry.endsWith(".jar") && !entry.includes("installer")) {
          resolve();
          return;
        }
      }
      reject(new Error(`NeoForge server install failed (exit ${code}): ${stderr.slice(-500)}`));
    });
    child.on("error", reject);
  });

  const argsFile = isWindows() ? "win_args.txt" : "unix_args.txt";
  const argsPath = join(sDir, "libraries", "net", "neoforged", "neoforge", neoforgeVersion, argsFile);
  if (existsSync(argsPath)) return argsPath;

  for (const entry of readdirSync(sDir)) {
    if (entry.includes("neoforge") && entry.endsWith(".jar") && !entry.includes("installer")) {
      return join(sDir, entry);
    }
  }
  return serverJarPath;
}

export async function installServer(
  version: string,
  loader: Loader,
  onProgress?: (msg: string) => void,
  serverType?: ServerType,
  properties?: ServerProperties,
): Promise<ServerSetup> {
  const data = loadVersionsData();
  const vi = getVersion(data, version);

  let versionId: string;
  let mcVersion: string;
  let javaVersion: number = SERVER.defaultJavaVersion;
  let forgeVersion: string | undefined;
  let neoforgeVersion: string | undefined;

  if (vi) {
    const resolved = getVersionForLoader(data, version, loader);
    if (!resolved) throw new Error(`${loader} not available for ${version}`);
    versionId = resolved;
    mcVersion = vi.mc_version;
    javaVersion = vi.java ?? SERVER.defaultJavaVersion;
    forgeVersion = vi.forge || undefined;
    neoforgeVersion = vi.neoforge || undefined;
  } else {
    versionId = version;
    mcVersion = version;
  }

  const effectiveType = serverType ?? SERVER.defaultType;
  const sDir = serverDir(`${versionId}-${effectiveType}`);
  if (!existsSync(sDir)) mkdirSync(sDir, { recursive: true });

  const javaPath = findJavaForVersion(javaVersion);
  let jarPath: string;

  switch (effectiveType) {
    case "paper": {
      jarPath = await downloadPaperServer(mcVersion, sDir, onProgress);
      break;
    }
    case "spigot": {
      jarPath = await runBuildTools(mcVersion, sDir, javaPath, ["spigot"], onProgress);
      break;
    }
    case "craftbukkit": {
      jarPath = await runBuildTools(mcVersion, sDir, javaPath, ["craftbukkit"], onProgress);
      break;
    }
    case "forge": {
      if (!forgeVersion) throw new Error(`Forge not available for ${version}`);
      await downloadForgeInstaller(forgeVersion, onProgress);
      jarPath = await installForgeServer(mcVersion, forgeVersion, sDir, javaPath, onProgress);
      break;
    }
    case "fabric": {
      const loaderVer = DEFAULT_FABRIC_LOADER_VERSION;
      await downloadFabricLoader(mcVersion, loaderVer, onProgress);
      jarPath = await installFabricServer(mcVersion, sDir, javaPath, onProgress);
      break;
    }
    case "neoforge": {
      if (!neoforgeVersion) throw new Error(`NeoForge not available for ${version}`);
      await downloadNeoforgeInstaller(neoforgeVersion, onProgress);
      jarPath = await installNeoForgeServer(neoforgeVersion, mcVersion, sDir, javaPath, onProgress);
      break;
    }
    case "vanilla":
    default: {
      jarPath = await ensureVanillaServerJar(mcVersion, sDir, onProgress);
      break;
    }
  }

  const eulaPath = join(sDir, SERVER.eulaFileName);
  if (!existsSync(eulaPath)) writeFileSync(eulaPath, "eula=true\n", "utf-8");

  const propsPath = join(sDir, SERVER.propertiesFileName);
  const mergedProps: ServerProperties = { ...properties };
  if (mergedProps.serverPort == null) mergedProps.serverPort = GAME.defaultServerPort;
  writeFileSync(propsPath, generateServerProperties(mergedProps), "utf-8");

  const modsDir = join(sDir, SERVER.modsDirName);
  if (!existsSync(modsDir)) mkdirSync(modsDir, { recursive: true });

  onProgress?.(`Server installed at ${sDir}`);
  return { serverDir: sDir, jarPath, versionId, mcVersion, serverType: effectiveType, javaVersion };
}

export async function launchServer(
  setup: ServerSetup,
  opts?: LaunchServerOpts,
): Promise<LaunchedServer> {
  const port = opts?.port ?? GAME.defaultServerPort;
  const javaVersion = opts?.javaVersion ?? setup.javaVersion;
  const java = opts?.javaPath || findJavaForVersion(javaVersion);
  const maxMem = opts?.maxMemoryMb ?? GAME.defaultServerMemoryMb;

  const isNeoForgeScript = setup.jarPath.endsWith(".txt");
  const isRunScript = isWindows() ? setup.jarPath.endsWith("run.bat") : setup.jarPath.endsWith("run.sh");

  const args: string[] = [];
  if (isNeoForgeScript) {
    args.push(`-Xmx${maxMem}m`);
    if (opts?.minMemoryMb) args.push(`-Xms${opts.minMemoryMb}m`);
    args.push(`@${setup.jarPath}`, "--nogui");
  } else if (isRunScript) {
    args.push(setup.jarPath);
  } else {
    args.push(`-Xmx${maxMem}m`);
    if (opts?.minMemoryMb) args.push(`-Xms${opts.minMemoryMb}m`);
    args.push(`-Dmcp.port=0`);
    if (opts?.extraJvmArgs) {
      for (const arg of opts.extraJvmArgs.split(/\s+/)) {
        if (arg) args.push(arg);
      }
    }
    args.push(`-jar`, setup.jarPath, "--nogui");
  }

  if (opts?.extraGameArgs && !isNeoForgeScript) {
    for (const arg of opts.extraGameArgs.split(/\s+/)) {
      if (arg) args.push(arg);
    }
  }

  const logPath = join(setup.serverDir, "server-launch.log");
  const logFd = openSync(logPath, "a");
  const launchCmd = isRunScript ? setup.jarPath : java;
  assertAllowedProgram(launchCmd, isRunScript ? SERVER_SCRIPT_ALLOWLIST : JAVA_ALLOWLIST);
  const prefix = `\n[${new Date().toISOString()}] Launching: ${launchCmd} ${args.join(" ")}\n`;
  writeFileSync(logFd, prefix);
  // What the server writes comes after the launcher's line.
  const outputOffset = fstatSync(logFd).size;

  // detached:true on ALL platforms. The CLI's runServer exits as soon as it
  // has reported the launch; on Windows a non-detached child is in the
  // parent's process group and dies when the parent exits, so the server
  // never runs. detached:true spawns it in its own group so it survives the
  // CLI exit.
  // Only a process the operating system started is reported as launched.
  let child: ChildProcess;
  const startedAt = Date.now();
  try {
    child = await spawnDetached(launchCmd, isRunScript ? [] : args, {
      cwd: setup.serverDir,
      stdio: ["ignore", logFd, logFd],
      shell: isRunScript,
    });
  } catch (err) {
    throw new Error(`Could not start the server: ${(err as Error).message}`);
  } finally {
    // Close the parent's copy of the log; the detached child keeps its own.
    try { closeSync(logFd); } catch {}
  }
  child.unref();

  child.on("error", (err) => {
    console.error(`[${SERVER.userAgent}] Server launch failed: ${err.message}`);
  });

  return { process: child, port, dir: setup.serverDir, startedAt, consoleLog: { path: logPath, offset: outputOffset } };
}

export type ServerWait =
  | { status: "ready" }
  | { status: "exited"; code: number | null; signal: NodeJS.Signals | null }
  | { status: "timeout" };

/** Whether the server process is still running. */
export function serverRunning(server: LaunchedServer): boolean {
  return server.process.exitCode === null && server.process.signalCode === null;
}

/** Why the server is not up after waitForServer: one line without a full stop. */
export function describeServerWait(wait: ServerWait): string {
  if (wait.status === "exited") {
    return wait.code !== null
      ? `the server exited with code ${wait.code} before it was up`
      : `the server was ended by signal ${wait.signal} before it was up`;
  }
  return "the server did not start within the timeout";
}

// The console output of this run: what the server wrote after the launcher's
// line for this launch. It is null when the file cannot be read.
function consoleOutput(server: LaunchedServer): string | null {
  let fd: number | null = null;
  try {
    fd = openSync(server.consoleLog.path, "r");
    const size = fstatSync(fd).size;
    if (size <= server.consoleLog.offset) return "";
    const buffer = Buffer.alloc(size - server.consoleLog.offset);
    const read = readSync(fd, buffer, 0, buffer.length, server.consoleLog.offset);
    return buffer.toString("utf-8", 0, read);
  } catch {
    return null;
  } finally {
    if (fd !== null) { try { closeSync(fd); } catch {} }
  }
}

// The game log of this run. The log of an earlier run says that the server
// is up as well, so one last written before this launch is not the server's.
function gameLog(server: LaunchedServer): string | null {
  const logPath = join(server.dir, "logs", "latest.log");
  try {
    if (statSync(logPath).mtimeMs < server.startedAt) return null;
    return readFileSync(logPath, "utf-8");
  } catch {
    return null;
  }
}

function saysItIsUp(text: string | null): boolean {
  return text !== null && text.includes("Done (") && text.includes("For help, type \"help\"");
}

/** The last lines the server wrote in this run; none when it wrote nothing. */
export function serverOutputTail(server: LaunchedServer, maxLines = 15): string[] {
  const output = consoleOutput(server);
  if (output === null || output.trim().length === 0) return [];
  return output.split(/\r?\n/).filter((line) => line.trim() !== "").slice(-maxLines);
}

/** Prints what the server wrote in this run, for a message about why it is not up. */
export function printServerOutput(server: LaunchedServer, maxLines = 15): void {
  const lines = serverOutputTail(server, maxLines);
  if (lines.length === 0) return;
  console.error("Last lines of the server output:");
  for (const line of lines) console.error(`  ${line}`);
}

/**
 * Waits until a log of this run says that the server is up, or until the
 * process ends, whichever comes first. A server that is still starting at
 * the end of the timeout answers "timeout" and is left running.
 */
export async function waitForServer(server: LaunchedServer, timeoutMs = 120_000): Promise<ServerWait> {
  let resolveExit: (wait: ServerWait) => void = () => {};
  const exit = new Promise<ServerWait>((resolve) => { resolveExit = resolve; });
  const onExit = (code: number | null, signal: NodeJS.Signals | null) => resolveExit({ status: "exited", code, signal });
  server.process.once("exit", onExit);
  try {
    if (!serverRunning(server)) {
      return { status: "exited", code: server.process.exitCode, signal: server.process.signalCode };
    }
    const start = Date.now();
    // The log is read every two seconds; the end of the process ends the wait at once.
    while (true) {
      if (saysItIsUp(gameLog(server)) || saysItIsUp(consoleOutput(server))) return { status: "ready" };
      const remaining = timeoutMs - (Date.now() - start);
      if (remaining <= 0) return { status: "timeout" };
      const ended = await Promise.race([exit, new Promise<undefined>(r => setTimeout(() => r(undefined), Math.min(2000, remaining)))]);
      if (ended) return ended;
    }
  } finally {
    // A server that goes on running carries nothing from the wait.
    server.process.removeListener("exit", onExit);
  }
}

export interface CompatPair {
  clientLoader: Loader;
  serverType: ServerType;
  valid: boolean;
  reason: string;
}

export function getCompatPairs(version: string): CompatPair[] {
  const data = loadVersionsData();
  const vi = getVersion(data, version);
  if (!vi) return [];

  const clientLoaders: Loader[] = [];
  if (vi.forge) clientLoaders.push("forge");
  if (hasFabric(vi)) clientLoaders.push("fabric");
  if (vi.neoforge) clientLoaders.push("neoforge");

  const parts = version.split(".").map(Number);
  const major = parts[0] ?? 0;
  const minor = parts[1] ?? 0;
  const patch = parts[2] ?? 0;
  const mcAtLeast = (maj: number, mn: number, pat: number) =>
    major > maj || (major === maj && minor > mn) || (major === maj && minor === mn && patch >= pat);

  const serverTypes: ServerType[] = ["vanilla"];
  if (mcAtLeast(1, 8, 0)) serverTypes.push("spigot", "craftbukkit");
  if (mcAtLeast(1, 8, 0)) serverTypes.push("paper");
  if (vi.forge) serverTypes.push("forge");
  if (hasFabric(vi)) serverTypes.push("fabric");
  if (vi.neoforge) serverTypes.push("neoforge");

  const pairs: CompatPair[] = [];

  for (const cl of clientLoaders) {
    for (const st of serverTypes) {
      const isModLoader = cl === "forge" || cl === "fabric" || cl === "neoforge";
      const isModServer = st === "forge" || st === "fabric" || st === "neoforge";
      const isPluginServer = st === "spigot" || st === "craftbukkit" || st === "paper";

      let valid = false;
      let reason = "";

      if (cl === st) {
        valid = true;
        reason = "Same framework, full compatibility";
      } else if (isModLoader && st === "vanilla") {
        valid = true;
        reason = "Vanilla server accepts any client (mods inactive)";
      } else if (isModLoader && isPluginServer) {
        valid = true;
        reason = "Plugin server accepts vanilla protocol clients";
      } else if (isModLoader && isModServer && cl !== st) {
        valid = false;
        reason = `${cl} client incompatible with ${st} server`;
      } else {
        valid = true;
        reason = "Compatible";
      }

      pairs.push({ clientLoader: cl, serverType: st, valid, reason });
    }
  }

  return pairs;
}
