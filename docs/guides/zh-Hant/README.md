<!-- markdownlint-disable MD033 MD041 MD036 -->
<div align="center">

<img src="../logo.webp" alt="Minecraft Mod MCP logo" width="200"/>

# Minecraft Mod MCP

**AI 驅動的模組開發工具鏈**

[![License](https://img.shields.io/badge/license-MIT%20OR%20Apache--2.0-blue.svg)](https://github.com/langyo/minecraft-mod-mcp/blob/master/LICENSE-MIT)
[![Java](https://img.shields.io/badge/java-8--25-red.svg)](https://www.java.com/)
[![Release](https://img.shields.io/github/v/release/langyo/minecraft-mod-mcp)](https://github.com/langyo/minecraft-mod-mcp/releases)
[![npm](https://img.shields.io/npm/v/minecraft-mod-mcp)](https://www.npmjs.com/package/minecraft-mod-mcp)

**[English](https://github.com/langyo/minecraft-mod-mcp/blob/master/README.md)** &bull; **[简体中文](../zh-Hans/README.md)** &bull; **繁體中文** &bull; **[日本語](../ja/README.md)** &bull; **[한국어](../ko/README.md)** &bull; **[Français](../fr/README.md)** &bull; **[Español](../es/README.md)** &bull; **[Русский](../ru/README.md)**

</div>
<!-- markdownlint-enable MD033 MD041 MD036 -->

## 🤖 讓你的 AI 接入 Minecraft

**複製這個連結貼給你的 AI Agent——它會自動完成設定：**

```
https://github.com/langyo/minecraft-mod-mcp/blob/master/docs/guides/zh-Hant/AI-TOOLS.md
```

你的 AI 會自行閱讀指南、設定 MCP 連接，然後開始操控遊戲。無需手動設定。

> 已經安裝了模組？只需這一個連結就夠了。

---

## 什麼是 Minecraft Mod MCP

Minecraft Mod MCP 是一個**面向模組開發**的 AI 輔助工具。放入你的 `mods` 資料夾，啟動遊戲，你的 AI 就能看到遊戲畫面、點擊 GUI 按鈕、輸入指令、與世界互動——全部透過標準的 MCP 協定。專為測試模組、驗證行為、自動化重複流程而設計。

- **觀察** —— 擷取帶有座標網格的螢幕截圖
- **操作** —— 點擊、輸入、滾動、拖曳及按下任意按鍵
- **了解** —— 查詢玩家位置、世界資訊、畫面按鈕及除錯欄位
- **記錄** —— 透過 SSE 即時串流事件

> 想要讓你的 AI 測試你的模組 GUI？跑一遍煙霧測試？驗證新方塊的互動邏輯？Minecraft Mod MCP 讓這一切成為可能。

---

## 支援的版本

| MC 版本 | Forge | Fabric | NeoForge |
|------------|:-----:|:------:|:--------:|
| 26.2 | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.2-forge-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.2-fabric-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.2-neoforge-v0.4.3.jar) |
| 26.3 | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.3-forge-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.3-fabric-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.3-neoforge-v0.4.3.jar) |
| 26.4 | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.4-forge-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.4-fabric-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.4-neoforge-v0.4.3.jar) |
| 26.4.1 | — | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.4.1-fabric-v0.4.3.jar) | — |
| 26.1.2 | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.1.2-forge-v0.4.3.jar) | — | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.1.2-neoforge-v0.4.3.jar) |
| 1.21.11 | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-1.21.11-forge-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-1.21.11-fabric-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-1.21.11-neoforge-v0.4.3.jar) |

> 早期版本（1.7.2 – 1.21.10）請前往 [Releases 頁面](https://github.com/langyo/minecraft-mod-mcp/releases) 下載。

---

<a id="快速開始"></a>

## 快速開始

### 1. 安裝模組

從 [GitHub Releases](https://github.com/langyo/minecraft-mod-mcp/releases) 下載 JAR 檔案，放入你的 Minecraft `mods` 資料夾。

- 需要 **Forge** / **Fabric** / **NeoForge**（見上方支援版本）
- 相容 Minecraft **1.7.2** 至 **26.4.1**

### 2. 安裝 MCP 橋接

```bash
npm install -g minecraft-mod-mcp
```

或無需安裝直接執行：

```bash
npx minecraft-mod-mcp
```

### 3. 啟動 Minecraft

透過你的模組載入器啟動遊戲。模組會自動在 9876 連接埠啟動 HTTP 伺服器。

### 4. 連接你的 AI

**[→ AI 工具整合指南](./AI-TOOLS.md)** —— 五步設定流程，以及 Claude Code、Cursor、VS Code、ZCode、DeepSeek Harness、Codex、Gemini CLI 等 MCP 宿主的設定方式。

或者直接把這段連結貼給你的 AI Agent，讓它自動設定：

```
https://github.com/langyo/minecraft-mod-mcp/blob/master/docs/guides/zh-Hant/AI-TOOLS.md
```

### 5. 使用 CLI

**[→ CLI 使用指南](./CLI.md)** —— 啟動用戶端、伺服器端，管理版本和帳戶，構建模組 SDK，一切盡在命令列。

---

## 使用技巧

### 與模組協同工作

通常情況下，從 Minecraft 切換視窗會彈出暫停選單，從而打斷 MCP 指令。使用以下任一方法可以解決此問題：

- **暫停選單**：按 `Esc` 開啟暫停選單，點擊 MCP 懸浮按鈕中的**釋放滑鼠**按鈕。這樣你就可以自由切換視窗而不會重新觸發暫停選單。
- **遊戲內懸浮按鈕**：在 3D 視角中，點擊**右上角**的 MCP 懸浮按鈕即可暫時脫離滑鼠。釋放後，你可以 `Alt+Tab` 切出遊戲，遊戲不會自動暫停——非常適合在 IDE 或 AI 工具中繼續工作，同時 MCP 連線保持活躍。

### 連接埠與 HTTP 服務

模組啟動時會在遊戲內開啟一個 HTTP 伺服器。預設嘗試 **9876** 連接埠，若被佔用則依次回退到 **9875 → 9874 → ... → 9000** 直到找到空閒連接埠。可透過 JVM 參數 `-Dmcp.port=XXXX` 或環境變數 `MC_MCP_PORT` 指定固定連接埠。

確認模組選擇的連接埠：
- `GET /api/status` 回傳 `version`、`loader`、`port`、`pid`、`uptime` 等欄位——Node.js 橋接器據此自動發現模組
- 在瀏覽器開啟 `http://localhost:{port}/debug` 可看到即時儀表板，包含 MCP 日誌、SSE 事件和連線狀態

MC 版本和模組載入器資訊在握手階段透過 `/api/status` 確認，橋接器和除錯頁面均可獲知當前連線的 MC 環境。

---

## 運作原理

<details>
<summary>📸 截圖 — 點擊展開</summary>
<img src="../screenshot.webp" alt="Minecraft Mod MCP 遊戲內截圖" width="100%"/>
</details>

```mermaid
flowchart LR
    A["🧠 AI Tool<br/>(Claude Code, Cursor, etc.)<br/>.mcp.json → stdio"]
    B["🌉 minecraft-mod-mcp bridge<br/>(npm package via npx)<br/>speaks MCP over stdio"]
    C["🔌 Minecraft Mod MCP<br/>(in-game mod)<br/>HTTP + SSE server"]
    D["🎮 Minecraft Client<br/>(1.7.2 – 26.4.1)"]

    A <-- "MCP / stdio" --> B
    B -- "HTTP" --> C
    C -- "reflection" --> D
```

此模組在 Minecraft 內部於連接埠 9876 執行一個 HTTP 伺服器。你的 AI 工具透過 MCP 協定（stdio 傳輸）連接 `minecraft-mod-mcp` 橋接器，橋接器將每個指令——點擊、輸入、截圖等——轉發給模組；藉助 Java 反射技術，無需針對特定版本編寫程式碼即可在所有 Minecraft 版本上運作。

---

## 從原始碼建置

> 本節面向貢獻者。如果你只想使用模組，請查看上方的[快速開始](#快速開始)。

詳見 [CONTRIBUTING.md](https://github.com/langyo/minecraft-mod-mcp/blob/master/CONTRIBUTING.md)，了解開發環境搭建、專案結構和貢獻指南。

---

## 授權條款

依據以下任一授權條款：

- Apache License, Version 2.0（[LICENSE-APACHE](https://github.com/langyo/minecraft-mod-mcp/blob/master/LICENSE-APACHE) 或 http://www.apache.org/licenses/LICENSE-2.0）
- MIT License（[LICENSE-MIT](https://github.com/langyo/minecraft-mod-mcp/blob/master/LICENSE-MIT) 或 http://opensource.org/licenses/MIT）

任君選擇。
