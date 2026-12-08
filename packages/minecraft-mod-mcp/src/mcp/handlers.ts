import { TOOLS } from "./tools.js";
import type { ModClient } from "../api/modClient.js";
import type { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { GAME, PLAYER, SERVER } from "../mc/defaults.js";
import { assertAllowedProgram, JAVA_ALLOWLIST, spawnDetached } from "../mc/spawnGuard.js";
import type { ChildProcess } from "node:child_process";
import { openSync, closeSync } from "node:fs";
import { join } from "node:path";
import { loadVersionsData } from "../mc/versionsData.js";
import { getVersion, getVersionForLoader, getVersions, loaders, type Loader, DEFAULT_FABRIC_LOADER_VERSION } from "../mc/versions.js";
import { loadVersionMerged } from "../mc/versionJson.js";
import { buildLaunchCommand } from "../mc/launch.js";
import { loadConfig, saveConfig, addAccount, selectedAccount, gameDirPath, javaExecPath, accountUuid, accountUsername, accountAccessToken, accountUserType, launchUuid, ensureMcpToken, type Account } from "../mc/settings.js";
import { findFreePort } from "../discovery/scanner.js";
import { fetchVersionManifest, fetchVersionJson, downloadVersion, listInstalledVersions, downloadLoaderVersion, ensureVersionInstalled } from "../mc/download.js";
import { detectJavas } from "../mc/javaDetect.js";
import { createOfflineUuid } from "../mc/auth.js";
import { versionsDir, ensureModJar, deployModJar } from "../mc/platform.js";
import { existsSync, mkdirSync } from "node:fs";

function mcVersionGte(version: string, target: string): boolean {
  const parse = (v: string) => v.split(".").map(Number);
  const a = parse(version), b = parse(target);
  for (let i = 0; i < Math.max(a.length, b.length); i++) {
    const x = a[i] ?? 0, y = b[i] ?? 0;
    if (x > y) return true;
    if (x < y) return false;
  }
  return true;
}

function buildServerConnectArgs(host: string, port: number, mcVersion: string): string {
  if (mcVersionGte(mcVersion, "1.20.5")) {
    return `--quickPlayMultiplayer ${host}:${port}`;
  }
  return `--server ${host} --port ${port}`;
}

const MANAGEMENT_TOOLS = new Set([
  "launch_minecraft", "kill_minecraft", "get_minecraft_status",
  "install_version", "list_supported_versions", "list_installed_versions",
  "detect_java", "create_offline_account", "list_accounts", "wait",
  "install_server", "launch_server", "serve",
]);

export function registerHandlers(server: McpServer, mod: ModClient) {
  for (const tool of TOOLS) {
    server.registerTool(tool.name, {
      description: tool.description,
      inputSchema: tool.inputSchema as any,
    }, async (params: any) => {
      try {
        if (!mod.connected && !MANAGEMENT_TOOLS.has(tool.name)) {
          await mod.discover();
        }
        const result = await handleTool(tool.name, params, mod);
        return { content: [{ type: "text" as const, text: formatResult(result) }] };
      } catch (err: any) {
        return {
          content: [{ type: "text" as const, text: `Error: ${err.message}` }],
          isError: true,
        };
      }
    });
  }
}

async function handleTool(name: string, params: Record<string, unknown>, mod: ModClient): Promise<unknown> {
  switch (name) {
    case "ping":
      return mod.sendCommand("ping");
    case "screenshot":
      return mod.screenshot();
    case "screenshot_to_file":
      return mod.sendCommand("screenshot_to_file", params);
    case "get_player_info":
      return mod.sendCommand("get_player_info");
    case "get_world_info":
      return mod.sendCommand("get_world_info");
    case "debug_fields":
      return mod.sendCommand("debug_fields");
    case "get_screen_buttons":
      return mod.sendCommand("get_screen_buttons");
    case "enumerate_widgets":
      return mod.sendCommand("enumerate_widgets");
    case "enter_control_mode":
      return mod.sendCommand("enter_control_mode");
    case "exit_control_mode":
      return mod.sendCommand("exit_control_mode");
    case "release_mouse":
      return mod.sendCommand("release_mouse");
    case "pause_game":
      return mod.sendCommand("pause_game");
    case "close_screen":
      return mod.sendCommand("close_screen");
    case "open_chat":
      return mod.sendCommand("open_chat");
    case "set_gamemode":
      return mod.sendCommand("set_gamemode", params);
    case "click":
      return mod.sendCommand("click", params);
    case "right_click":
      return mod.sendCommand("right_click");
    case "mouse_drag":
      return mod.sendCommand("mouse_drag", mapDragParams(params));
    case "scroll":
      return mod.sendCommand("scroll", params);
    case "scroll_at":
      return mod.sendCommand("scroll_at", params);
    case "press_key":
      return mod.sendCommand("press_key", params);
    case "type_text":
      return mod.sendCommand("type_text", params);
    case "paste_text":
      return mod.sendCommand("paste_text", params);
    case "hotkey":
      return mod.sendCommand("hotkey", params);
    case "click_button_id":
      return mod.sendCommand("click_button_id", params);
    case "click_button_index":
      return mod.sendCommand("click_button_index", params);
    case "switch_tab":
      return mod.sendCommand("switch_tab", params);
    case "execute_command":
      return mod.sendCommand("execute_command", params);
    case "set_view_angle":
      return mod.sendCommand("set_view_angle", params);
    case "look_delta":
      return mod.sendCommand("look_delta", params);
    case "use_item":
      return mod.sendCommand("use_item");
    case "place_block":
      return mod.sendCommand("place_block");
    case "overlay_click":
      return mod.sendCommand("overlay_click", params);
    case "wait": {
      const seconds = Number(params.seconds) || 1;
      await new Promise((r) => setTimeout(r, seconds * 1000));
      return { waited: seconds };
    }
    case "launch_minecraft": {
      return await launchMinecraft(params, mod);
    }
    case "kill_minecraft": {
      mod.killMc();
      return { killed: true };
    }
    case "get_minecraft_status": {
      await mod.checkAlive();
      return mod.getStatus();
    }
    case "install_version": {
      return await installVersion(params);
    }
    case "list_supported_versions": {
      return listSupportedVersions();
    }
    case "list_installed_versions": {
      const installed = listInstalledVersions();
      return { versions: installed, count: installed.length };
    }
    case "detect_java": {
      const javas = detectJavas();
      return javas.map((j) => ({
        version: j.version,
        vendor: j.vendor,
        isJdk: j.isJdk,
        path: j.path,
      }));
    }
    case "create_offline_account": {
      const username = String(params.username || "");
      if (!username) throw new Error("Parameter 'username' is required.");
      const uuid = createOfflineUuid(username);
      const account: Account = { type: "offline", uuid, username };
      const config = loadConfig();
      addAccount(config, account);
      if (!config.selected_account) config.selected_account = uuid;
      saveConfig(config);
      return { created: true, username, uuid };
    }
    case "list_accounts": {
      const config = loadConfig();
      return config.accounts.map((a) => ({
        username: accountUsername(a),
        uuid: accountUuid(a),
        type: a.type,
        selected: accountUuid(a) === config.selected_account,
      }));
    }
    case "install_server": {
      return await installServerTool(params);
    }
    case "launch_server": {
      return await launchServerTool(params, mod);
    }
    case "serve": {
      return await serveTool(params, mod);
    }
    default:
      throw new Error(`Unknown tool: ${name}`);
  }
}

async function launchMinecraft(params: Record<string, unknown>, mod: ModClient): Promise<unknown> {
  const version = String(params.version || "");
  const loader = String(params.loader || "forge") as Loader;
  if (!version) throw new Error("Parameter 'version' is required. Use list_supported_versions to see available versions.");

  const logs: string[] = [];
  const versionId = await ensureVersionInstalled(version, loader, (msg) => logs.push(msg));
  const vj = loadVersionMerged(versionId);
  const config = loadConfig();
  const account = selectedAccount(config);
  const mcpPort = config.mcp_port ?? await findFreePort();
  const mcpToken = ensureMcpToken();

  const extraJvmParts: string[] = [];
  if (config.java_args) extraJvmParts.push(config.java_args);
  if (params.jvm_args) extraJvmParts.push(String(params.jvm_args));

  const extraGameParts: string[] = [];
  if (config.game_args) extraGameParts.push(config.game_args);
  if (params.game_args) extraGameParts.push(String(params.game_args));
  if (params.server) {
    extraGameParts.push(`--server`, String(params.server));
    extraGameParts.push(`--port`, String(params.server_port ?? GAME.defaultServerPort));
  }

  const modJar = await ensureModJar(version, loader);

  const cmd = buildLaunchCommand({
    versionId,
    loader,
    mcpPort,
    mcpToken,
    modJar: modJar ?? undefined,
    maxMemoryMb: Number(params.memory) || config.max_memory_mb,
    minMemoryMb: Number(params.min_memory) || config.min_memory_mb,
    extraJvmArgs: extraJvmParts.length > 0 ? extraJvmParts.join(" ") : undefined,
    extraGameArgs: extraGameParts.length > 0 ? extraGameParts.join(" ") : undefined,
    javaPath: javaExecPath(config) ?? undefined,
    playerName: account ? accountUsername(account) : PLAYER.defaultName,
    uuid: account ? launchUuid(account) : PLAYER.defaultUuid,
    accessToken: account ? accountAccessToken(account) : PLAYER.defaultAccessToken,
    userType: account ? accountUserType(account) : PLAYER.defaultUserType,
    width: Number(params.width) || config.width,
    height: Number(params.height) || config.height,
    fullscreen: params.fullscreen === true || config.fullscreen,
  }, vj, loadVersionsData());

  const mcDir_ = gameDirPath(config);
  if (!existsSync(mcDir_)) mkdirSync(mcDir_, { recursive: true });

  assertAllowedProgram(cmd.java, JAVA_ALLOWLIST);
  // Keep the game's output on disk (issue #81): a JVM that dies before
  // logging otherwise vanishes without a trace. Truncated per launch.
  const logsDir = join(mcDir_, "logs");
  if (!existsSync(logsDir)) mkdirSync(logsDir, { recursive: true });
  const stderrFd = openSync(join(logsDir, "mc-stderr.log"), "w");
  const stdoutFd = openSync(join(logsDir, "mc-stdout.log"), "w");
  let child: ChildProcess | undefined;
  try {
    // Only a process the operating system started is reported as launched.
    child = await spawnDetached(cmd.java, cmd.args, {
      cwd: mcDir_,
      stdio: ["ignore", stdoutFd, stderrFd],
      env: { ...process.env, ...cmd.env },
    });
  } catch (err) {
    throw new Error(`Could not start the game: ${(err as Error).message}`);
  } finally {
    try { closeSync(stderrFd); closeSync(stdoutFd); } catch {}
  }
  child.unref();

  child.on("error", (err) => {
    console.error(`[minecraft-mod-mcp] Launch failed: ${err.message}`);
  });
  child.on("exit", (code, signal) => {
    console.error(`[minecraft-mod-mcp] Game exited (pid ${child.pid}): code=${code} signal=${signal}`);
  });

  mod.setMcProcess(child);
  return { launched: true, version: versionId, loader, pid: child.pid, mcpPort, javaVersion: cmd.javaVersion, logs };
}

async function installVersion(params: Record<string, unknown>): Promise<unknown> {
  const version = String(params.version || "");
  const loader = String(params.loader || "forge") as Loader;
  if (!version) throw new Error("Parameter 'version' is required. Use list_supported_versions to see available versions.");

  const data = loadVersionsData();
  const vi = getVersion(data, version);
  if (!vi) {
    const available = getVersions(data).map((v) => v.mc_version).join(", ");
    throw new Error(`Unknown version: "${version}". Available: ${available}`);
  }

  const mcVersion = vi.mc_version;
  const baseVersionDir = join(versionsDir(), mcVersion);
  const baseJsonPath = join(baseVersionDir, `${mcVersion}.json`);

  const logs: string[] = [];

  if (!existsSync(baseJsonPath)) {
    logs.push(`Downloading base MC ${mcVersion}...`);
    const manifest = await fetchVersionManifest();
    const mv = manifest.versions.find((v) => v.id === mcVersion);
    if (!mv) throw new Error(`Base MC version ${mcVersion} not found in manifest.`);
    const baseVj = await fetchVersionJson(mv.url);
    await downloadVersion(baseVj, (msg) => logs.push(msg));
  } else {
    logs.push(`Base MC ${mcVersion} already installed.`);
  }

  let loaderVersion: string | undefined;
  if (loader === "forge" && vi.forge) loaderVersion = vi.forge;
  else if (loader === "neoforge" && vi.neoforge) loaderVersion = vi.neoforge;
  else if (loader === "fabric") loaderVersion = DEFAULT_FABRIC_LOADER_VERSION;

  if (loaderVersion) {
    logs.push(`Installing ${loader} ${loaderVersion}...`);
    await downloadLoaderVersion(mcVersion, loader, loaderVersion, (msg) => logs.push(msg));
  }

  const versionId = getVersionForLoader(data, version, loader) ?? vi.version_id;

  return { installed: true, versionId, loader, loaderVersion, logs };
}

function listSupportedVersions(): unknown {
  const data = loadVersionsData();
  const versions = getVersions(data);
  return versions.map((v) => ({
    mc_version: v.mc_version,
    java: v.java,
    loaders: loaders(v),
    version_id: v.version_id,
  }));
}

function mapDragParams(params: Record<string, unknown>): Record<string, unknown> {
  return {
    x1: params.x_start,
    y1: params.y_start,
    x2: params.x_end,
    y2: params.y_end,
    button: params.button,
  };
}

function formatResult(result: unknown): string {
  if (result === null || result === undefined) return "null";
  if (typeof result === "string") return result;
  return JSON.stringify(result, null, 2);
}

async function installServerTool(params: Record<string, unknown>): Promise<unknown> {
  const { installServer } = await import("../mc/server.js");
  const version = String(params.version || "");
  const loader = String(params.loader || "forge") as Loader;
  const serverType = (params.server_type || "vanilla") as import("../mc/defaults.js").ServerType;
  if (!version) throw new Error("Parameter 'version' is required.");

  const serverProps: Partial<import("../mc/server.js").ServerProperties> = {};
  if (params.port) serverProps.serverPort = Number(params.port);
  if (params.motd) serverProps.motd = String(params.motd);
  if (params.max_players) serverProps.maxPlayers = Number(params.max_players);
  if (params.gamemode) serverProps.gamemode = String(params.gamemode);
  if (params.difficulty) serverProps.difficulty = String(params.difficulty);
  if (params.online_mode != null) serverProps.onlineMode = params.online_mode === true;
  if (params.level_seed) serverProps.levelSeed = String(params.level_seed);
  if (params.level_name) serverProps.levelName = String(params.level_name);
  if (params.level_type) serverProps.levelType = String(params.level_type);
  if (params.white_list != null) serverProps.whiteList = params.white_list === true;

  const logs: string[] = [];
  const setup = await installServer(version, loader, (msg) => logs.push(msg), serverType, serverProps);
  return { installed: true, serverDir: setup.serverDir, jarPath: setup.jarPath, versionId: setup.versionId, serverType: setup.serverType, logs };
}

async function launchServerTool(params: Record<string, unknown>, _mod: ModClient): Promise<unknown> {
  const { installServer, launchServer } = await import("../mc/server.js");
  const version = String(params.version || "");
  const loader = String(params.loader || "forge") as Loader;
  const serverType = (params.server_type || "vanilla") as import("../mc/defaults.js").ServerType;
  const memory = Number(params.memory) || GAME.defaultServerMemoryMb;
  if (!version) throw new Error("Parameter 'version' is required.");

  const serverProps: Partial<import("../mc/server.js").ServerProperties> = {};
  if (params.port) serverProps.serverPort = Number(params.port);
  if (params.motd) serverProps.motd = String(params.motd);
  if (params.max_players) serverProps.maxPlayers = Number(params.max_players);
  if (params.gamemode) serverProps.gamemode = String(params.gamemode);
  if (params.difficulty) serverProps.difficulty = String(params.difficulty);

  const setup = await installServer(version, loader, undefined, serverType, serverProps);
  const srv = await launchServer(setup, {
    maxMemoryMb: memory,
    minMemoryMb: params.min_memory ? Number(params.min_memory) : undefined,
    extraJvmArgs: params.jvm_args ? String(params.jvm_args) : undefined,
    extraGameArgs: params.game_args ? String(params.game_args) : undefined,
    port: params.port ? Number(params.port) : undefined,
    javaVersion: setup.javaVersion,
  });
  return { launched: true, pid: srv.process.pid, port: srv.port, dir: srv.dir, serverType: setup.serverType };
}

async function serveTool(params: Record<string, unknown>, mod: ModClient): Promise<unknown> {
  const { installServer, launchServer } = await import("../mc/server.js");
  const version = String(params.version || "");
  const loader = String(params.loader || "forge") as Loader;
  const serverType = (params.server_type || "vanilla") as import("../mc/defaults.js").ServerType;
  const clientMem = Number(params.memory) || GAME.defaultMaxMemoryMb;
  const serverMem = Number(params.server_memory) || GAME.defaultServerMemoryMb;
  if (!version) throw new Error("Parameter 'version' is required.");

  const serverProps: Partial<import("../mc/server.js").ServerProperties> = {};
  if (params.port) serverProps.serverPort = Number(params.port);
  if (params.motd) serverProps.motd = String(params.motd);
  if (params.max_players) serverProps.maxPlayers = Number(params.max_players);
  if (params.gamemode) serverProps.gamemode = String(params.gamemode);
  if (params.difficulty) serverProps.difficulty = String(params.difficulty);

  const setup = await installServer(version, loader, undefined, serverType, serverProps);

  const modJar = await ensureModJar(version, loader);
  if (modJar && existsSync(modJar)) {
    deployModJar(join(setup.serverDir, SERVER.modsDirName), modJar);
  }

  const serverPort = Number(params.port) || GAME.defaultServerPort;
  const srv = await launchServer(setup, { maxMemoryMb: serverMem, port: serverPort, javaVersion: setup.javaVersion });

  const { waitForServer, describeServerWait, serverOutputTail } = await import("../mc/server.js");
  // The client has nothing to connect to. A server that is still starting is
  // left running, so that its log can be read.
  const wait = await waitForServer(srv);
  if (wait.status !== "ready") {
    let message = `Server failed: ${describeServerWait(wait)}.`;
    if (wait.status === "timeout") message += ` It is still running (pid ${srv.process.pid}, port ${srv.port}).`;
    const output = serverOutputTail(srv).join("\n");
    if (output) message += `\nLast lines of the server output:\n${output}`;
    throw new Error(message);
  }

  const versionId = await ensureVersionInstalled(version, loader);
  const vj = loadVersionMerged(versionId);
  const config = loadConfig();
  const account = selectedAccount(config);
  const mcpPort = config.mcp_port ?? await findFreePort();
  const mcpToken = ensureMcpToken();

  const cmd = buildLaunchCommand({
    versionId,
    loader,
    mcpPort,
    mcpToken,
    modJar: modJar ?? undefined,
    maxMemoryMb: clientMem,
    minMemoryMb: config.min_memory_mb,
    extraJvmArgs: config.java_args,
    extraGameArgs: buildServerConnectArgs(SERVER.connectHost, srv.port, version),
    javaPath: javaExecPath(config) ?? undefined,
    playerName: account ? accountUsername(account) : PLAYER.defaultName,
    uuid: account ? launchUuid(account) : PLAYER.defaultUuid,
    accessToken: account ? accountAccessToken(account) : PLAYER.defaultAccessToken,
    userType: account ? accountUserType(account) : PLAYER.defaultUserType,
    width: Number(params.width) || config.width,
    height: Number(params.height) || config.height,
    fullscreen: params.fullscreen === true || config.fullscreen,
  }, vj, loadVersionsData());

  const mcDir_ = gameDirPath(config);
  if (!existsSync(mcDir_)) mkdirSync(mcDir_, { recursive: true });

  assertAllowedProgram(cmd.java, JAVA_ALLOWLIST);
  // Same on-disk output capture as launch_minecraft (issue #81).
  const clientLogsDir = join(mcDir_, "logs");
  if (!existsSync(clientLogsDir)) mkdirSync(clientLogsDir, { recursive: true });
  const cErrFd = openSync(join(clientLogsDir, "mc-stderr.log"), "w");
  const cOutFd = openSync(join(clientLogsDir, "mc-stdout.log"), "w");
  let child: ChildProcess | undefined;
  try {
    // Only a process the operating system started is reported as launched.
    child = await spawnDetached(cmd.java, cmd.args, {
      cwd: mcDir_,
      stdio: ["ignore", cOutFd, cErrFd],
      env: { ...process.env, ...cmd.env },
    });
  } catch (err) {
    throw new Error(
      `Could not start the client: ${(err as Error).message} The server is running (pid ${srv.process.pid}, port ${srv.port}).`,
    );
  } finally {
    try { closeSync(cErrFd); closeSync(cOutFd); } catch {}
  }
  child.unref();
  child.on("error", (err) => {
    console.error(`[minecraft-mod-mcp] Client launch failed: ${err.message}`);
  });
  child.on("exit", (code, signal) => {
    console.error(`[minecraft-mod-mcp] Client exited (pid ${child.pid}): code=${code} signal=${signal}`);
  });

  mod.setMcProcess(child);
  return {
    server: { pid: srv.process.pid, port: srv.port, dir: srv.dir, serverType: setup.serverType },
    client: { pid: child.pid, version: versionId, mcpPort, connectingTo: `${SERVER.connectHost}:${srv.port}` },
  };
}
