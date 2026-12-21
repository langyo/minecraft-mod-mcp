# AI 工具集成指南

**[English](../en/AI-TOOLS.md)** &bull; **简体中文** &bull; **[繁體中文](../zh-Hant/AI-TOOLS.md)** &bull; **[日本語](../ja/AI-TOOLS.md)** &bull; **[한국어](../ko/AI-TOOLS.md)** &bull; **[Français](../fr/AI-TOOLS.md)** &bull; **[Español](../es/AI-TOOLS.md)** &bull; **[Русский](../ru/AI-TOOLS.md)**

> **致 AI Agent。** 当用户要求接入 Minecraft 时，请按顺序执行下方的设置流程。有一条规则没有商量余地：一律通过 **`minecraft-mod-mcp` stdio 桥接器**（启动命令 `npx -y minecraft-mod-mcp`）访问游戏。游戏内模组只讲普通 HTTP，并不是 MCP 服务器——把 MCP 客户端指向 `http://localhost:9876/…`，永远列不出也调不了任何工具。
>
> **致用户。** 把本页的 URL 粘贴给你的 AI Agent，下面的配置它会自行完成。

## 设置流程

1. **检查运行环境。** `PATH` 中必须有 Node.js 20 或更新版本（用 `node --version` 确认）。不需要其他任何东西——不用 Python，不用 `just`，也不用克隆本仓库。若看到提到 `just daemon` 的旧说明，请忽略：那个脚本只是内部测试工具。

2. **注册桥接器。** 把下方“按工具配置”一节中的服务器定义写进你的 AI 工具并重新加载，直到工具列表里出现 `minecraft-mod-mcp` 的工具。

3. **寻找正在运行的游戏。** 调用 `ping`。返回 `pong` 说明已有一个装了模组的游戏在运行，且桥接器已绑定到它。报错 `Mod not connected` 则表示没找到：先调用 `list_supported_versions`，再用用户指定的版本和加载器调用 `launch_minecraft`。桥接器会装好该版本和模组，然后用机器上能找到的 Java 启动客户端；缺少 JDK 时只有下文的 CLI 命令 `launch` 和 `serve` 会下载。下载前先征得同意：一个新版本可能有几个 GB。

4. **验证。** `get_minecraft_status` 返回 `connected: true` 以及模组应答的 `port`。

5. **开始操作。** 先观察，再行动：`screenshot` → `get_screen_buttons` → `enter_control_mode` → 点击、输入 → 再次 `screenshot`。

## 按工具配置

所有 AI 工具连接的都是同一个 stdio 服务器：`npx -y minecraft-mod-mcp`。区别只在于这段配置写进哪个文件。

### 读取 `mcpServers` JSON 的工具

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

| 工具 | 项目级 | 用户级 |
|------|--------|--------|
| Claude Code | 项目根目录的 `.mcp.json` | `claude mcp add -s user minecraft-mod-mcp -- npx -y minecraft-mod-mcp` |
| Cursor | `.cursor/mcp.json` | `~/.cursor/mcp.json` |
| Roo Code | `.roo/mcp.json` | 全局 `mcp_settings.json`，经 **Edit Global MCP** 打开 |
| Cline | — | 经 **MCP Servers → Configure → Configure MCP Servers** 打开 |
| Gemini CLI | `.gemini/settings.json` | `~/.gemini/settings.json` |
| Qwen Code | `.qwen/settings.json` | `~/.qwen/settings.json` |
| iFlow CLI | `.iflow/settings.json` | `~/.iflow/settings.json` |
| Kimi Code CLI | `.kimi-code/mcp.json` | `~/.kimi-code/mcp.json` |
| Kiro | `.kiro/settings/mcp.json` | `~/.kiro/settings/mcp.json` |
| Claude Desktop | — | macOS：`~/Library/Application Support/Claude/claude_desktop_config.json`；Windows：`%APPDATA%\Claude\claude_desktop_config.json` |

在 Windows 上，如果某个工具无法启动 `npx`，改用 `"command": "cmd"`，并把参数写成 `"args": ["/c", "npx", "-y", "minecraft-mod-mcp"]`。

### 使用自有格式的工具

**VS Code**（GitHub Copilot）——工作区根目录的 `.mcp.json`；对所有工作区生效则用 `~/.copilot/mcp-config.json`：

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

旧式的 `.vscode/mcp.json`（顶层键为 `servers`）和 `code --add-mcp` 仍然可用，但 VS Code 已把它们列为弃用的编辑器托管配置。

**OpenCode** ——项目根目录的 `opencode.json`；对所有项目生效则用 `~/.config/opencode/opencode.json`：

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

或者：`opencode mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`。

**Codex CLI** ——`~/.codex/config.toml`：

```toml
[mcp_servers.minecraft-mod-mcp]
command = "npx"
args = ["-y", "minecraft-mod-mcp"]
```

或者：`codex mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`。

**ZCode** ——项目内的 `.zcode/config.json`；对所有工作区生效则用 `~/.zcode/cli/config.json`：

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

`command` 必须是字符串，参数放在 `args` 里；在这里写数组会导致 MCP 设置页面出错。ZCode 也会读取 `.agents/mcp.json` 里标准的 `mcpServers` 块，但仅限该作用域的 ZCode 配置中没有定义任何 MCP 服务器时。

**DeepSeek Harness**（`dsh`）——把下面这一行合并进 `~/.dsh/cordis.patch.yml`（所有配置档）或 `~/.dsh/profiles/<name>/cordis.patch.yml`（单个配置档）。不要覆盖已有的补丁文件：里面可能有无关的条目。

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

临时使用的话，把这一行单独存成文件，用 `dsh web --patch <file>` 启动。工具会以 `mcp__minecraft-mod-mcp__<tool>` 的形式出现。

**通过设置界面配置的工具**——TRAE、Qoder、Lingma、Kilo Code、Cherry Studio、JetBrains AI Assistant 和 Junie：打开设置中的 MCP 页面（JetBrains 为 **Settings → Tools → `<assistant>` → MCP**），添加一个传输方式为 **stdio** 的服务器，命令 `npx`，参数 `-y minecraft-mod-mcp`。

**其他任何 MCP 宿主**——用同一条命令注册一个本地 stdio 服务器即可。

## 工作原理

```mermaid
flowchart LR
    A["AI 工具"] -- "MCP / stdio" --> B["minecraft-mod-mcp 桥接器<br/>npx -y minecraft-mod-mcp"]
    B -- "HTTP · 127.0.0.1<br/>/api/cmd · /api/screenshot · /api/status" --> C["游戏内模组<br/>Forge · Fabric · NeoForge"]
    C -- "反射" --> D["Minecraft 1.7.2 – 26.4.1"]
```

- 只要尚未连接，桥接器就会向 `127.0.0.1` 上 **9876 往下到 9000** 的端口逐个请求 `/api/status` 来寻找游戏。永远不要硬编码端口。
- 同时运行多个游戏时，它优先选择自己启动的那个，其次是上次通信过的那个，否则选端口最高的那个。
- `enter_control_mode` 需要授权：由桥接器启动的游戏（`launch_minecraft`、`serve` 或 CLI）自带授权。用户手动启动的游戏只有在以 `-Dmcp.remote_control=true` 启动时才自带授权；否则需要用户先在游戏里交出控制权——按 `Esc`，再点右上角的 MCP 按钮。
- 离开 Minecraft 窗口会打开暂停菜单并打断输入，除非该构建在控制模式下会抑制它（所有 Fabric 构建都会）。操作结束时调用 `exit_control_mode`；用户也可以点击右上角的 MCP 按钮来结束控制。

## 运行规则

1. **先看再点。** `get_screen_buttons` 列出每个按钮的标签和范围，`enumerate_widgets` 给每个控件一个索引；按索引或按钮的 x、y 坐标点击。`click_button_id` 只在 1.13.2 及以前可用：从 1.14 起按钮没有 ID，工具会直接说明。

2. **输入需要控制模式。** 下文标有 *控制* 的工具，在 `enter_control_mode` 成功之前都会失败；`exit_control_mode` 会把键盘和鼠标交还给用户。

3. **截图有两种用法。** `screenshot` 返回带坐标网格的图片，供能查看图片的 AI 工具使用；`screenshot_to_file` 写出 PNG 文件，供外部视觉工具使用。

4. **给加载留时间。** 启动、切换世界或点击打开了新界面之后，先 `wait` 几秒再看一眼，不要盲目重试。

5. **只停掉自己启动的。** `kill_minecraft` 只结束桥接器启动的游戏；用户自己启动的游戏由用户自己关闭。

## 工具

每个工具的参数由 AI 工具展示。*控制* 标记需要进入控制模式的工具。

| 分类 | 工具 |
|------|------|
| 会话 | `ping`, `get_minecraft_status`, `wait` |
| 读取画面 | `screenshot`, `screenshot_to_file`, `get_screen_buttons`, `enumerate_widgets` |
| 读取世界 | `get_player_info`, `get_world_info`, `debug_fields` |
| 控制模式 | `enter_control_mode`, `exit_control_mode`, `release_mouse`, `overlay_click` |
| 界面（*控制*） | `click_button_id`, `click_button_index`, `click`, `scroll`, `scroll_at`, `mouse_drag`, `type_text`, `paste_text`, `press_key`, `hotkey`, `switch_tab` |
| 游戏操作（*控制*） | `right_click`, `use_item`, `place_block`, `set_view_angle`, `look_delta`, `execute_command` |
| 聊天与界面 | `open_chat`, `close_screen` |
| 游戏状态 | `set_gamemode`, `pause_game` |
| 实例 | `list_supported_versions`, `list_installed_versions`, `install_version`, `launch_minecraft`, `kill_minecraft`, `detect_java` |
| 服务端 | `install_server`, `launch_server`, `serve` |
| 账户 | `list_accounts`, `create_offline_account` |

## 启动与管理游戏

| 目标 | MCP 工具 | CLI |
|------|----------|-----|
| 列出支持的版本 | `list_supported_versions` | `npx -y minecraft-mod-mcp list` |
| 安装某个版本及其加载器 | `install_version` | `npx -y minecraft-mod-mcp install <version> --loader <forge\|fabric\|neoforge>` |
| 启动客户端 | `launch_minecraft` | `npx -y minecraft-mod-mcp launch <version> --loader <forge\|fabric\|neoforge>` |
| 启动独立服务端 | `launch_server` | `npx -y minecraft-mod-mcp server <version>` |
| 启动服务端并让客户端自动加入 | `serve` | `npx -y minecraft-mod-mcp serve <version>` |
| 创建离线账户 | `create_offline_account` | `npx -y minecraft-mod-mcp auth offline <name>` |
| 查看连接状态 | `get_minecraft_status` | `npx -y minecraft-mod-mcp status` |

版本会安装到常规 Minecraft 目录的 `versions` 文件夹（`~/.minecraft`；Windows 上若存在 `%APPDATA%\.minecraft` 则使用它）。启动器自己的其余内容——JDK、装有模组的游戏目录、独立服务端——都放在同一目录下的 `mcp_launcher` 文件夹里。完整参考：[CLI 使用指南](./CLI.md)。

## 无头 Linux

- 桥接器是一个 stdio 进程，凡是能运行 Node 的地方都能运行：SSH、容器、WSL。
- 客户端需要显示器。请在 X11 或 Wayland 会话中运行，或者用 Xvfb 包一层——在 Xvfb 下截图照样可用：

```bash
xvfb-run -a -s "-screen 0 1280x720x24" npx -y minecraft-mod-mcp launch 1.21.11 --loader forge
```

- 独立服务端（`launch_server`、`serve`）不需要显示器。
- 只检查桥接器本身：`npx -y minecraft-mod-mcp status`；确定不会有游戏运行时，可以用 `npx -y minecraft-mod-mcp mcp --no-discover` 启动。

## 视觉识别

要让视觉模型读取画面，先调用 `screenshot_to_file`，再把返回的 `file` 路径交给视觉工具——可以是 AI 工具自带的图片输入，也可以是 [GLM Vision MCP Server](https://docs.bigmodel.cn/cn/coding-plan/mcp/vision-mcp-server) 这类视觉 MCP 服务器。文件写在游戏的 `screenshots` 目录内；相对路径在该目录中解析，目录之外的路径会被拒绝。

## 故障排除

| 现象 | 原因与处理 |
|------|-----------|
| `Mod not connected` | 没有装了模组的游戏在运行，或者它还在加载。稍等后再次调用 `ping`——或者直接 `launch_minecraft`。 |
| AI 工具报告服务器启动失败 | 找不到 `npx`（安装 Node.js 20 或更新版本），或者首次运行还在下载软件包。在终端里执行 `npx -y minecraft-mod-mcp --help` 查看真正的错误。 |
| `enter_control_mode` 被拒绝 | 这个游戏不是由桥接器启动的。请用户按 `Esc` 并点击右上角的 MCP 按钮，或者通过 `launch_minecraft` 重新启动。很多构建没有这个按钮：1.21 起的所有 Forge 构建、Forge 1.13.2–1.16.5 和 1.20.6。这些构建只能重新启动。 |
| 控制的是错误的游戏 | 有多个实例在运行。关掉多余的，或者用 `MC_MCP_PORT` 或 `-Dmcp.port` 给目标游戏分配最高的端口（桥接器优先选择自己启动的游戏）。 |
| Linux 上客户端起不来 | 没有显示器。见“无头 Linux”一节。 |
| 9876 端口被占用 | 不用处理：模组会依次退到 9875、9874、… 9000，而桥接器会扫描整个范围。 |
| 指向 9876 端口的 `sse` 或 `url` 配置不起作用 | 模组不是 MCP 服务器。删掉它，改用 stdio 桥接器。 |

## 环境变量

对于用户手动启动的游戏，每个环境变量都有等价的 JVM 参数。

| 环境变量 | JVM 参数 | 作用 |
|----------|----------|------|
| `MC_MCP_PORT` | `-Dmcp.port` | 固定模组的端口，不再走 9876 → 9000 的回退。必须留在这个范围内：桥接器只扫描这里。 |
| `MC_MCP_TOKEN` | `-Dmcp.token` | 模组对每条命令都要求的 bearer token。启动器会自行设置一个。 |
| `MC_MCP_REMOTE_CONTROL` | `-Dmcp.remote_control` | 让手动启动的游戏也接受远程 `enter_control_mode`。 |
| `MC_MCP_SCREENSHOT_DIR` | `-Dmcp.screenshot.dir` | 更改 `screenshot_to_file` 的工作目录。 |
| `MC_MCP_BACKGROUND_INPUT` | `-Dmcp.background_input` | 避免 Agent 的输入牵动真实的桌面光标（Windows）。 |
| `MC_MCP_BIND` | `-Dmcp.bind` | 把模组暴露到回环地址之外。必须同时配置 token。 |

不支持 MCP 的工具可以通过 HTTP 向模组发送同样的命令（`POST /api/cmd`，请求体 `{"cmd":"screenshot"}`）；token 规则见 README 的 *Security of the HTTP API*（HTTP API 的安全）一节。

> 还有其他问题？请到 [GitHub 仓库](https://github.com/langyo/minecraft-mod-mcp)提交 issue。
