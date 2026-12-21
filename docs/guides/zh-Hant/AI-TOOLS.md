# AI 工具整合指南

**[English](../en/AI-TOOLS.md)** &bull; **[简体中文](../zh-Hans/AI-TOOLS.md)** &bull; **繁體中文** &bull; **[日本語](../ja/AI-TOOLS.md)** &bull; **[한국어](../ko/AI-TOOLS.md)** &bull; **[Français](../fr/AI-TOOLS.md)** &bull; **[Español](../es/AI-TOOLS.md)** &bull; **[Русский](../ru/AI-TOOLS.md)**

> **致 AI Agent。** 當被要求連接 Minecraft 時，請依序遵循下方的設定流程。有一條規則不容妥協：遊戲必須透過 **`minecraft-mod-mcp` stdio 橋接器**連接，並以 `npx -y minecraft-mod-mcp` 啟動。遊戲內模組只講純 HTTP；它不是 MCP 伺服器，因此指向 `http://localhost:9876/…` 的 MCP 用戶端永遠無法列出或呼叫任何工具。
>
> **致使用者。** 把本頁的網址貼給你的 AI 代理，它會自行完成以下所有設定。

## 設定流程

1. **檢查執行環境。** `PATH` 上必須有 Node.js 20 或更新版本（以 `node --version` 確認）。其他一概不需要——不需要 Python、不需要 `just`、不需要複製本儲存庫。請忽略提及 `just daemon` 的舊指示：那個腳本只是內部測試用的工具。

2. **註冊橋接器。** 把下方「各工具設定」一節中的伺服器定義放進你的 AI 工具並重新載入，直到 `minecraft-mod-mcp` 的工具出現在你的工具清單中為止。

3. **找到執行中的遊戲。** 呼叫 `ping`。收到 `pong` 代表有裝著模組的遊戲正在執行，且橋接器已綁定到它。錯誤 `Mod not connected` 代表找不到任何遊戲：先呼叫 `list_supported_versions`，再以使用者要求的版本與模組載入器呼叫 `launch_minecraft`。橋接器會安裝該版本與模組，再用機器上找得到的 Java 啟動客戶端；缺少 JDK 時，只有下文的 CLI 命令 `launch` 與 `serve` 會下載。下載前先詢問：一個新版本可能有好幾 GB。

4. **驗證。** `get_minecraft_status` 應回傳 `connected: true`，以及模組回應所在的 `port`。

5. **開始操作。** 先觀察，再行動：`screenshot` → `get_screen_buttons` → `enter_control_mode` → 點擊與輸入 → 再次 `screenshot`。

## 各工具設定

每個 AI 工具使用的都是同一個 stdio 伺服器：`npx -y minecraft-mod-mcp`。差別只在定義所在的檔案。

### 讀取 `mcpServers` JSON 的工具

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

| 工具 | 專案範圍 | 使用者範圍 |
|------|---------------|------------|
| Claude Code | 專案根目錄下的 `.mcp.json` | `claude mcp add -s user minecraft-mod-mcp -- npx -y minecraft-mod-mcp` |
| Cursor | `.cursor/mcp.json` | `~/.cursor/mcp.json` |
| Roo Code | `.roo/mcp.json` | 全域 `mcp_settings.json`，透過 **Edit Global MCP** 開啟 |
| Cline | — | 透過 **MCP Servers → Configure → Configure MCP Servers** 開啟 |
| Gemini CLI | `.gemini/settings.json` | `~/.gemini/settings.json` |
| Qwen Code | `.qwen/settings.json` | `~/.qwen/settings.json` |
| iFlow CLI | `.iflow/settings.json` | `~/.iflow/settings.json` |
| Kimi Code CLI | `.kimi-code/mcp.json` | `~/.kimi-code/mcp.json` |
| Kiro | `.kiro/settings/mcp.json` | `~/.kiro/settings/mcp.json` |
| Claude Desktop | — | macOS：`~/Library/Application Support/Claude/claude_desktop_config.json`；Windows：`%APPDATA%\Claude\claude_desktop_config.json` |

在 Windows 上，無法啟動 `npx` 的工具需改用 `"command": "cmd"` 搭配 `"args": ["/c", "npx", "-y", "minecraft-mod-mcp"]`。

### 使用自有格式的工具

**VS Code**（GitHub Copilot）——工作區根目錄的 `.mcp.json`；對所有工作區生效則用 `~/.copilot/mcp-config.json`：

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

舊式的 `.vscode/mcp.json`（頂層鍵為 `servers`）與 `code --add-mcp` 仍然可用，但 VS Code 已將它們列為棄用的編輯器托管設定。

**OpenCode**——專案根目錄中的 `opencode.json`，或適用於所有專案的 `~/.config/opencode/opencode.json`：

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

**Codex CLI**——`~/.codex/config.toml`：

```toml
[mcp_servers.minecraft-mod-mcp]
command = "npx"
args = ["-y", "minecraft-mod-mcp"]
```

或者：`codex mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`。

**ZCode**——專案中的 `.zcode/config.json`，或適用於所有工作區的 `~/.zcode/cli/config.json`：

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

`command` 是字串，參數放在 `args`；在這裡寫成陣列會弄壞 MCP 設定頁面。ZCode 也會從 `.agents/mcp.json` 讀取標準的 `mcpServers` 區塊，但僅限於 ZCode 設定中未定義任何 MCP 伺服器的範圍。

**DeepSeek Harness**（`dsh`）— 把下面這一列合併進 `~/.dsh/cordis.patch.yml`（所有 profile）或 `~/.dsh/profiles/<name>/cordis.patch.yml`（單一 profile）。切勿覆寫既有的 patch 檔案：裡面可能含有與此無關的其他列。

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

一次性使用時，把這一列放在獨立的檔案裡，並以 `dsh web --patch <file>` 啟動。工具會以 `mcp__minecraft-mod-mcp__<tool>` 的名稱出現。

**透過設定介面配置**——TRAE、Qoder、Lingma、Kilo Code、Cherry Studio、JetBrains AI Assistant 與 Junie：開啟設定中的 MCP 頁面（JetBrains 中為 **Settings → Tools → `<assistant>` → MCP**），新增一個傳輸方式為 **stdio**、命令為 `npx`、參數為 `-y minecraft-mod-mcp` 的伺服器。

**其他任何 MCP 宿主**——以相同命令註冊一個本地 stdio 伺服器。

## 運作原理

```mermaid
flowchart LR
    A["AI 工具"] -- "透過 stdio 的 MCP" --> B["minecraft-mod-mcp 橋接器<br/>npx -y minecraft-mod-mcp"]
    B -- "127.0.0.1 上的 HTTP<br/>/api/cmd · /api/screenshot · /api/status" --> C["遊戲內模組<br/>Forge · Fabric · NeoForge"]
    C -- "反射" --> D["Minecraft 1.7.2 – 26.4.1"]
```

- 橋接器未連線時，會在 `127.0.0.1` 上從連接埠 **9876 一路往下試到 9000**，逐一請求 `/api/status` 來尋找遊戲。絕不要把連接埠寫死。
- 同時有多個遊戲在執行時，它優先選擇自己啟動的那個，其次是它最後通訊過的那個，否則選連接埠最高的那個。
- `enter_control_mode` 需要授權：由橋接器啟動的遊戲（`launch_minecraft`、`serve`、CLI）自帶授權。使用者手動啟動的遊戲，只有在以 `-Dmcp.remote_control=true` 啟動時才自帶授權；否則必須先由使用者在遊戲內交出控制權——按 `Esc`，再點右上角的 MCP 按鈕。
- 離開 Minecraft 視窗會開啟暫停選單並中斷輸入，除非該建置在控制模式下會抑制它（所有 Fabric 建置都會）。完成後請呼叫 `exit_control_mode`；使用者也可以點擊右上角的 MCP 按鈕來結束控制。

## 操作規則

1. **先看再點。** `get_screen_buttons` 列出每個按鈕的標籤與範圍，`enumerate_widgets` 給每個控制項一個索引；依索引或按鈕的 x、y 座標點擊。`click_button_id` 只在 1.13.2 及以前可用：從 1.14 起按鈕沒有 ID，工具會直接說明。

2. **輸入需要控制模式。** 下方標示為 *控制* 的工具在 `enter_control_mode` 成功之前都會失敗，而 `exit_control_mode` 會把鍵盤與滑鼠交還給使用者。

3. **螢幕截圖有兩種取法。** `screenshot` 回傳帶座標網格的圖片，供能檢視圖片的 AI 工具使用；`screenshot_to_file` 則寫出 PNG，供外部視覺工具使用。

4. **預留載入時間。** 啟動之後、切換世界之後，或點擊開啟某個畫面之後，先 `wait` 幾秒再看一次，不要盲目地連環重試。

5. **只停掉自己啟動的東西。** `kill_minecraft` 結束的是橋接器啟動的遊戲；使用者自己啟動的遊戲由使用者自行關閉。

## 工具

每個工具的參數由 AI 工具顯示。*控制* 標示需要控制模式的工具。

| 分組 | 工具 |
|-------|-------|
| 工作階段 | `ping`, `get_minecraft_status`, `wait` |
| 讀取畫面 | `screenshot`, `screenshot_to_file`, `get_screen_buttons`, `enumerate_widgets` |
| 讀取世界 | `get_player_info`, `get_world_info`, `debug_fields` |
| 控制模式 | `enter_control_mode`, `exit_control_mode`, `release_mouse`, `overlay_click` |
| 畫面（*控制*） | `click_button_id`, `click_button_index`, `click`, `scroll`, `scroll_at`, `mouse_drag`, `type_text`, `paste_text`, `press_key`, `hotkey`, `switch_tab` |
| 遊戲操作（*控制*） | `right_click`, `use_item`, `place_block`, `set_view_angle`, `look_delta`, `execute_command` |
| 聊天與畫面 | `open_chat`, `close_screen` |
| 遊戲狀態 | `set_gamemode`, `pause_game` |
| 實例 | `list_supported_versions`, `list_installed_versions`, `install_version`, `launch_minecraft`, `kill_minecraft`, `detect_java` |
| 伺服器 | `install_server`, `launch_server`, `serve` |
| 帳號 | `list_accounts`, `create_offline_account` |

## 啟動與管理遊戲

| 目標 | MCP 工具 | CLI |
|------|----------|-----|
| 列出支援的版本 | `list_supported_versions` | `npx -y minecraft-mod-mcp list` |
| 安裝指定模組載入器的版本 | `install_version` | `npx -y minecraft-mod-mcp install <version> --loader <forge\|fabric\|neoforge>` |
| 啟動客戶端 | `launch_minecraft` | `npx -y minecraft-mod-mcp launch <version> --loader <forge\|fabric\|neoforge>` |
| 啟動獨立伺服器 | `launch_server` | `npx -y minecraft-mod-mcp server <version>` |
| 啟動伺服器及加入該伺服器的客戶端 | `serve` | `npx -y minecraft-mod-mcp serve <version>` |
| 建立離線帳號 | `create_offline_account` | `npx -y minecraft-mod-mcp auth offline <name>` |
| 顯示連線狀態 | `get_minecraft_status` | `npx -y minecraft-mod-mcp status` |

版本會安裝到一般 Minecraft 目錄的 `versions` 資料夾（`~/.minecraft`；Windows 上若存在 `%APPDATA%\.minecraft` 則使用它）。啟動器自己的其餘內容——JDK、存放模組的遊戲目錄、獨立伺服器——都放在同一目錄下的 `mcp_launcher` 資料夾裡。完整參考文件：[CLI 使用指南](./CLI.md)。

## 無頭 Linux

- 橋接器是一個 stdio 處理程序，Node 能執行的地方它就能執行：透過 SSH、在容器中、在 WSL 裡。
- 客戶端需要顯示器。請使用 X11 或 Wayland 工作階段，或用 Xvfb 包住啟動命令——螢幕截圖在那個環境下仍能正常運作：

```bash
xvfb-run -a -s "-screen 0 1280x720x24" npx -y minecraft-mod-mcp launch 1.21.11 --loader forge
```

- 獨立伺服器（`launch_server`、`serve`）不需要顯示器。
- 若只要檢查橋接器本身：執行 `npx -y minecraft-mod-mcp status`；或在確定不會有遊戲執行時，以 `npx -y minecraft-mod-mcp mcp --no-discover` 啟動。

## 視覺

要讓視覺模型讀取畫面，請呼叫 `screenshot_to_file`，並把回傳的 `file` 路徑交給視覺工具——可以是 AI 工具自帶的圖片輸入，也可以是視覺 MCP 伺服器，例如 [GLM Vision MCP Server](https://docs.bigmodel.cn/cn/coding-plan/mcp/vision-mcp-server)。檔案會落在遊戲的 `screenshots` 目錄內；相對路徑會在該目錄內解析，目錄之外的路徑會被拒絕。

## 疑難排解

| 症狀 | 原因與解法 |
|---------|---------------|
| `Mod not connected` | 沒有裝著模組的遊戲正在執行，或它還在載入。稍候再呼叫一次 `ping`——或改呼叫 `launch_minecraft`。 |
| AI 工具回報伺服器無法啟動 | 缺少 `npx`（請安裝 Node.js 20 或更新版本），或第一次執行仍在下載套件。在終端機執行 `npx -y minecraft-mod-mcp --help` 查看真正的錯誤。 |
| `enter_control_mode` 被拒絕 | 遊戲不是由橋接器啟動的。請使用者按 `Esc` 並點擊右上角的 MCP 按鈕，或改用 `launch_minecraft` 重新啟動。很多建置沒有這個按鈕：1.21 起的所有 Forge 建置、Forge 1.13.2–1.16.5 與 1.20.6。這些建置只能重新啟動。 |
| 控制到了錯的遊戲 | 同時有多個實例在執行。關掉多餘的實例，或用 `MC_MCP_PORT` 或 `-Dmcp.port` 給目標遊戲分配最高的連接埠（橋接器優先選擇自己啟動的遊戲）。 |
| 客戶端在 Linux 上無法啟動 | 沒有顯示器。參見「無頭 Linux」一節。 |
| 連接埠 9876 已被占用 | 無需修正：模組會往下移到 9875、9874、… 9000，橋接器會掃描整個範圍。 |
| 指向連接埠 9876 的 `sse` 或 `url` 設定毫無作用 | 模組不是 MCP 伺服器。刪掉它，改用 stdio 橋接器。 |

## 環境變數

每個變數都有等效的 JVM 旗標，適用於使用者手動啟動的遊戲。

| 變數 | JVM 旗標 | 效果 |
|----------|----------|--------|
| `MC_MCP_PORT` | `-Dmcp.port` | 釘選模組的連接埠，取代 9876 → 9000 的後備機制。必須留在這個範圍內：橋接器只掃描這裡。 |
| `MC_MCP_TOKEN` | `-Dmcp.token` | 模組在每個命令上都要求的 bearer token。啟動器會自行設定一個。 |
| `MC_MCP_REMOTE_CONTROL` | `-Dmcp.remote_control` | 讓手動啟動的遊戲接受遠端 `enter_control_mode`。 |
| `MC_MCP_SCREENSHOT_DIR` | `-Dmcp.screenshot.dir` | 搬移 `screenshot_to_file` 的工作區。 |
| `MC_MCP_BACKGROUND_INPUT` | `-Dmcp.background_input` | 防止代理的輸入移動真實的桌面游標（Windows）。 |
| `MC_MCP_BIND` | `-Dmcp.bind` | 讓模組暴露於 loopback 之外。需要 token。 |

不支援 MCP 的工具可以透過 HTTP 把相同的命令直接送給模組（`POST /api/cmd`，內容為 `{"cmd":"screenshot"}`）；token 規則見 README 的 *Security of the HTTP API* 一節。

> 還有其他問題？請到 [GitHub 儲存庫](https://github.com/langyo/minecraft-mod-mcp) 提出 issue。
