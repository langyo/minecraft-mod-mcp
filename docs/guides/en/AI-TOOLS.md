# AI tool integration guide

**English** &bull; **[简体中文](../zh-Hans/AI-TOOLS.md)** &bull; **[繁體中文](../zh-Hant/AI-TOOLS.md)** &bull; **[日本語](../ja/AI-TOOLS.md)** &bull; **[한국어](../ko/AI-TOOLS.md)** &bull; **[Français](../fr/AI-TOOLS.md)** &bull; **[Español](../es/AI-TOOLS.md)** &bull; **[Русский](../ru/AI-TOOLS.md)**

> **For AI agents.** When asked to connect to Minecraft, follow the setup procedure below in order. One rule is not negotiable: the game is reached through the **`minecraft-mod-mcp` stdio bridge**, started with `npx -y minecraft-mod-mcp`. The in-game mod speaks plain HTTP; it is not an MCP server, so an MCP client pointed at `http://localhost:9876/…` never lists or calls a tool.
>
> **For humans.** Paste the URL of this page to your agent. It configures everything below on its own.

## Setup procedure

1. **Check the runtime.** Node.js 20 or newer must be on `PATH` (`node --version`). Nothing else is required — no Python, no `just`, no clone of this repository. Ignore older instructions that mention `just daemon`: that script is an internal test harness.

2. **Register the bridge.** Put the server definition from the Config by tool section below into your host and reload it, until the `minecraft-mod-mcp` tools show up in your tool list.

3. **Find a running game.** Call `ping`. A `pong` means a game with the mod is running and the bridge is bound to it. The error `Mod not connected` means none was found: call `list_supported_versions`, then `launch_minecraft` with the version and loader the user asked for. The bridge installs the version and the mod, then starts the client with a Java it finds on the machine; a missing JDK is downloaded only by the CLI commands `launch` and `serve` (see the table below). Ask before downloading: a new version can be several gigabytes.

4. **Verify.** `get_minecraft_status` returns `connected: true` and the `port` the mod answered on.

5. **Work.** Observe, then act: `screenshot` → `get_screen_buttons` → `enter_control_mode` → click and type → `screenshot` again.

## Config by tool

Every host gets the same stdio server: `npx -y minecraft-mod-mcp`. Only the file it lives in differs.

### Hosts that read `mcpServers` JSON

```json
{
  "mcpServers": {
    "minecraft-mod-mcp": {
      "command": "npx",
      "args": ["-y", "minecraft-mod-mcp"]
    }
  }
}
```

| Host | Project scope | User scope |
|------|---------------|------------|
| Claude Code | `.mcp.json` in the project root | `claude mcp add -s user minecraft-mod-mcp -- npx -y minecraft-mod-mcp` |
| Cursor | `.cursor/mcp.json` | `~/.cursor/mcp.json` |
| Roo Code | `.roo/mcp.json` | global `mcp_settings.json`, opened through **Edit Global MCP** |
| Cline | — | opened through **MCP Servers → Configure → Configure MCP Servers** |
| Gemini CLI | `.gemini/settings.json` | `~/.gemini/settings.json` |
| Qwen Code | `.qwen/settings.json` | `~/.qwen/settings.json` |
| iFlow CLI | `.iflow/settings.json` | `~/.iflow/settings.json` |
| Kimi Code CLI | `.kimi-code/mcp.json` | `~/.kimi-code/mcp.json` |
| Kiro | `.kiro/settings/mcp.json` | `~/.kiro/settings/mcp.json` |
| Claude Desktop | — | macOS: `~/Library/Application Support/Claude/claude_desktop_config.json`; Windows: `%APPDATA%\Claude\claude_desktop_config.json` |

On Windows, a host that fails to spawn `npx` needs `"command": "cmd"` with `"args": ["/c", "npx", "-y", "minecraft-mod-mcp"]`.

### Hosts with their own format

**VS Code** (GitHub Copilot) — `.mcp.json` in the workspace root, or `~/.copilot/mcp-config.json` for every workspace:

```json
{
  "mcpServers": {
    "minecraft-mod-mcp": {
      "type": "stdio",
      "command": "npx",
      "args": ["-y", "minecraft-mod-mcp"]
    }
  }
}
```

The older `.vscode/mcp.json` (`servers` key) and `code --add-mcp` still work, but VS Code lists them as the deprecated editor-managed configuration.

**OpenCode** — `opencode.json` in the project root, or `~/.config/opencode/opencode.json` for every project:

```json
{
  "mcp": {
    "servers": {
      "minecraft-mod-mcp": {
        "type": "local",
        "command": ["npx", "-y", "minecraft-mod-mcp"]
      }
    }
  }
}
```

Or: `opencode mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`.

**Codex CLI** — `~/.codex/config.toml`:

```toml
[mcp_servers.minecraft-mod-mcp]
command = "npx"
args = ["-y", "minecraft-mod-mcp"]
```

Or: `codex mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`.

**ZCode** — `.zcode/config.json` in the project, or `~/.zcode/cli/config.json` for every workspace:

```json
{
  "mcp": {
    "servers": {
      "minecraft-mod-mcp": {
        "type": "stdio",
        "command": "npx",
        "args": ["-y", "minecraft-mod-mcp"]
      }
    }
  }
}
```

`command` is a string and the arguments go in `args`; an array here breaks the MCP settings page. ZCode also reads the standard `mcpServers` block from `.agents/mcp.json`, but only for a scope whose ZCode config defines no MCP servers.

**DeepSeek Harness** (`dsh`) — merge this row into `~/.dsh/cordis.patch.yml` (all profiles) or `~/.dsh/profiles/<name>/cordis.patch.yml` (one profile). Never overwrite an existing patch file: it may hold unrelated rows.

```yaml
- insert:
    - id: minecraft-mod-mcp
      name: '@deepseek-ai/dsh-mcp-client'
      config:
        serverName: minecraft-mod-mcp
        transport: stdio
        command: npx
        args: ['-y', 'minecraft-mod-mcp']
        env: {}
        cwd: !!js process.cwd()
```

For a one-off, keep the row in its own file and start with `dsh web --patch <file>`. The tools show up as `mcp__minecraft-mod-mcp__<tool>`.

**Configured through a settings UI** — TRAE, Qoder, Lingma, Kilo Code, Cherry Studio, JetBrains AI Assistant and Junie: open the MCP page of the settings (in JetBrains: **Settings → Tools → `<assistant>` → MCP**) and add a server with transport **stdio**, command `npx` and arguments `-y minecraft-mod-mcp`.

**Any other MCP host** — register a local stdio server with the same command.

## How it works

```mermaid
flowchart LR
    A["AI host"] -- "MCP over stdio" --> B["minecraft-mod-mcp bridge<br/>npx -y minecraft-mod-mcp"]
    B -- "HTTP on 127.0.0.1<br/>/api/cmd · /api/screenshot · /api/status" --> C["In-game mod<br/>Forge · Fabric · NeoForge"]
    C -- "reflection" --> D["Minecraft 1.7.2 – 26.4.1"]
```

- The bridge finds the game by requesting `/api/status` on `127.0.0.1`, ports **9876 down to 9000**, whenever it is not connected. Never hard-code a port.
- With several games running, it prefers the one it launched, then the one it talked to last, otherwise the one on the highest port.
- `enter_control_mode` needs consent: a game started by the bridge (`launch_minecraft`, `serve`, the CLI) carries it from the start. A game the user started by hand carries it only when launched with `-Dmcp.remote_control=true`; otherwise the user hands control over in game first — `Esc`, then the MCP button in the top-right corner.
- Leaving the Minecraft window opens the pause screen and interrupts input, unless the build suppresses it in control mode (every Fabric build does). Call `exit_control_mode` when you are done; the user can also end it by clicking the top-right MCP button.

## Operating rules

1. **Look before you click.** `get_screen_buttons` lists every button with its label and bounds, and `enumerate_widgets` gives each widget an index; click by that index or by the x and y of a button. `click_button_id` works only up to 1.13.2: buttons have no id from 1.14 on, and the tool says so there.

2. **Input needs control mode.** Every tool marked *control* below fails until `enter_control_mode` succeeds, and `exit_control_mode` hands keyboard and mouse back to the user.

3. **Screenshots go both ways.** `screenshot` returns an image with a coordinate grid for hosts that can view images; `screenshot_to_file` writes a PNG for an external vision tool.

4. **Allow for loading.** After a launch, a world change or a click that opens a screen, `wait` a few seconds and look again instead of firing blind retries.

5. **Stop only what you started.** `kill_minecraft` ends the game the bridge launched; a game the user started is theirs to close.

## Tools

The host shows each tool's parameters. *Control* marks tools that need control mode.

| Group | Tools |
|-------|-------|
| Session | `ping`, `get_minecraft_status`, `wait` |
| Read the screen | `screenshot`, `screenshot_to_file`, `get_screen_buttons`, `enumerate_widgets` |
| Read the world | `get_player_info`, `get_world_info`, `debug_fields` |
| Control mode | `enter_control_mode`, `exit_control_mode`, `release_mouse`, `overlay_click` |
| Screens (*control*) | `click_button_id`, `click_button_index`, `click`, `scroll`, `scroll_at`, `mouse_drag`, `type_text`, `paste_text`, `press_key`, `hotkey`, `switch_tab` |
| Gameplay (*control*) | `right_click`, `use_item`, `place_block`, `set_view_angle`, `look_delta`, `execute_command` |
| Chat and screens | `open_chat`, `close_screen` |
| Game state | `set_gamemode`, `pause_game` |
| Instances | `list_supported_versions`, `list_installed_versions`, `install_version`, `launch_minecraft`, `kill_minecraft`, `detect_java` |
| Servers | `install_server`, `launch_server`, `serve` |
| Accounts | `list_accounts`, `create_offline_account` |

## Launching and managing the game

| Goal | MCP tool | CLI |
|------|----------|-----|
| List supported versions | `list_supported_versions` | `npx -y minecraft-mod-mcp list` |
| Install a version with a loader | `install_version` | `npx -y minecraft-mod-mcp install <version> --loader <forge\|fabric\|neoforge>` |
| Start a client | `launch_minecraft` | `npx -y minecraft-mod-mcp launch <version> --loader <forge\|fabric\|neoforge>` |
| Start a dedicated server | `launch_server` | `npx -y minecraft-mod-mcp server <version>` |
| Start a server and a client joined to it | `serve` | `npx -y minecraft-mod-mcp serve <version>` |
| Create an offline account | `create_offline_account` | `npx -y minecraft-mod-mcp auth offline <name>` |
| Show the connection status | `get_minecraft_status` | `npx -y minecraft-mod-mcp status` |

Versions are installed into the `versions` folder of the regular Minecraft directory (`~/.minecraft`; `%APPDATA%\.minecraft` when it exists on Windows). Everything else the launcher owns — JDKs, the game directory that holds the mod, dedicated servers — lives in the `mcp_launcher` folder of that same directory. Full reference: [CLI usage guide](./CLI.md).

## Headless Linux

- The bridge is a stdio process and runs wherever Node does: over SSH, in a container, in WSL.
- The client needs a display. Use an X11 or Wayland session, or wrap the launch in Xvfb — screenshots keep working there:

```bash
xvfb-run -a -s "-screen 0 1280x720x24" npx -y minecraft-mod-mcp launch 1.21.11 --loader forge
```

- A dedicated server (`launch_server`, `serve`) needs no display.
- To check the bridge alone: `npx -y minecraft-mod-mcp status`, or start it as `npx -y minecraft-mod-mcp mcp --no-discover` when no game will be running.

## Vision

To let a vision model read the screen, call `screenshot_to_file` and pass the returned `file` path to the vision tool — the host's own image input, or a vision MCP server such as the [GLM Vision MCP Server](https://docs.bigmodel.cn/cn/coding-plan/mcp/vision-mcp-server). Files land inside the game's `screenshots` directory; relative paths resolve there and paths outside it are rejected.

## Troubleshooting

| Symptom | Cause and fix |
|---------|---------------|
| `Mod not connected` | No game with the mod is running, or it is still loading. Wait, then call `ping` again — or `launch_minecraft`. |
| The host reports that the server failed to start | `npx` is missing (install Node.js 20 or newer), or the first run is still downloading the package. Run `npx -y minecraft-mod-mcp --help` in a terminal to see the real error. |
| `enter_control_mode` is refused | The game was not started by the bridge. Ask the user to press `Esc` and click the top-right MCP button, or relaunch through `launch_minecraft`. Many builds have no such button: every Forge build from 1.21 up, Forge 1.13.2–1.16.5 and 1.20.6. There, relaunching is the only way. |
| The wrong game is being controlled | Several instances are running. Close the extras, or give the wanted game the highest port with `MC_MCP_PORT` or `-Dmcp.port` (the bridge prefers a game it launched itself). |
| The client will not start on Linux | There is no display. See the Headless Linux section. |
| Port 9876 is taken | Nothing to fix: the mod moves down to 9875, 9874, … 9000 and the bridge scans the whole range. |
| An `sse` or `url` config that points at port 9876 does nothing | The mod is not an MCP server. Delete it and use the stdio bridge. |

## Environment variables

Each one has a JVM flag equivalent for games the user starts by hand.

| Variable | JVM flag | Effect |
|----------|----------|--------|
| `MC_MCP_PORT` | `-Dmcp.port` | Pins the mod's port instead of the 9876 → 9000 fallback. Stay inside that range: the bridge scans nowhere else. |
| `MC_MCP_TOKEN` | `-Dmcp.token` | Bearer token the mod demands on every command. The launcher sets one itself. |
| `MC_MCP_REMOTE_CONTROL` | `-Dmcp.remote_control` | Lets a hand-started game accept remote `enter_control_mode`. |
| `MC_MCP_SCREENSHOT_DIR` | `-Dmcp.screenshot.dir` | Moves the `screenshot_to_file` workspace. |
| `MC_MCP_BACKGROUND_INPUT` | `-Dmcp.background_input` | Keeps the agent's input from moving the real desktop cursor (Windows). |
| `MC_MCP_BIND` | `-Dmcp.bind` | Exposes the mod beyond loopback. Needs a token. |

Hosts without MCP support can send the same commands to the mod over HTTP (`POST /api/cmd` with `{"cmd":"screenshot"}`); the README section *Security of the HTTP API* has the token rules.

> Anything else? Open an issue on the [GitHub repository](https://github.com/langyo/minecraft-mod-mcp).
