<!-- markdownlint-disable MD033 MD041 MD036 -->
<div align="center">

<img src="../logo.webp" alt="Minecraft Mod MCP logo" width="200"/>

# Minecraft Mod MCP

**AI支援のMod開発ツールキット**

[![License](https://img.shields.io/badge/license-MIT%20OR%20Apache--2.0-blue.svg)](https://github.com/langyo/minecraft-mod-mcp/blob/master/LICENSE-MIT)
[![Java](https://img.shields.io/badge/java-8--25-red.svg)](https://www.java.com/)
[![Release](https://img.shields.io/github/v/release/langyo/minecraft-mod-mcp)](https://github.com/langyo/minecraft-mod-mcp/releases)
[![npm](https://img.shields.io/npm/v/minecraft-mod-mcp)](https://www.npmjs.com/package/minecraft-mod-mcp)

**[English](https://github.com/langyo/minecraft-mod-mcp/blob/master/README.md)** &bull; **[简体中文](../zh-Hans/README.md)** &bull; **[繁體中文](../zh-Hant/README.md)** &bull; **日本語** &bull; **[한국어](../ko/README.md)** &bull; **[Français](../fr/README.md)** &bull; **[Español](../es/README.md)** &bull; **[Русский](../ru/README.md)**

</div>
<!-- markdownlint-enable MD033 MD041 MD036 -->

## 🤖 AIをMinecraftに接続

**以下のリンクをAIエージェントに貼り付けるだけで、自動的に設定されます：**

```
https://github.com/langyo/minecraft-mod-mcp/blob/master/docs/guides/ja/AI-TOOLS.md
```

AIがガイドを読み取り、MCP接続をセットアップし、ゲームの操作を開始します。手動設定は不要です。

> 既にModをインストール済みですか？そのリンク一つで十分です。

---

## Minecraft Mod MCPとは

Minecraft Mod MCPは、**Mod開発者向け**のAI支援ツールです。`mods`フォルダに入れてゲームを起動すると、AIが画面を見て、GUIボタンをクリックし、コマンドを入力し、ワールドと対話できるようになります——すべて標準のMCPプロトコルで。Modのテスト、動作検証、自動化ワークフローに最適です。

- **見る** — 座標グリッド付きのスクリーンショットを撮影
- **操作する** — クリック、入力、スクロール、ドラッグ、任意のキー入力
- **知る** — プレイヤーの位置、ワールド情報、画面ボタン、デバッグフィールドの照会
- **記録する** — SSEによるリアルタイムイベントのストリーミング

> AIにModのGUIをテストさせたい？スモークテストを実行したい？新しいブロックの動作を検証したい？Minecraft Mod MCPなら可能です。

---

## 対応バージョン

| MC バージョン | Forge | Fabric | NeoForge |
|------------|:-----:|:------:|:--------:|
| 26.2 | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.2-forge-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.2-fabric-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.2-neoforge-v0.4.3.jar) |
| 26.3 | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.3-forge-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.3-fabric-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.3-neoforge-v0.4.3.jar) |
| 26.4 | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.4-forge-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.4-fabric-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.4-neoforge-v0.4.3.jar) |
| 26.4.1 | — | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.4.1-fabric-v0.4.3.jar) | — |
| 26.1.2 | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.1.2-forge-v0.4.3.jar) | — | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-26.1.2-neoforge-v0.4.3.jar) |
| 1.21.11 | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-1.21.11-forge-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-1.21.11-fabric-v0.4.3.jar) | [⬇](https://github.com/langyo/minecraft-mod-mcp/releases/latest/download/minecraft-mcp-1.21.11-neoforge-v0.4.3.jar) |

> 古いバージョン（1.7.2 – 1.21.10）は [Releases ページ](https://github.com/langyo/minecraft-mod-mcp/releases) をご覧ください。

---

<a id="はじめに"></a>

## はじめに

### 1. Modをインストール

[GitHub Releases](https://github.com/langyo/minecraft-mod-mcp/releases)からJARファイルをダウンロードし、Minecraftの`mods`フォルダに配置してください。

- **Forge**、**Fabric**、または**NeoForge**が必要です（上記の対応バージョンをご確認ください）
- Minecraft **1.7.2**から**26.4.1**まで対応

### 2. MCPブリッジをインストール

```bash
npm install -g minecraft-mod-mcp
```

または、インストールせずに実行：

```bash
npx minecraft-mod-mcp
```

### 3. Minecraftを起動

Modローダーでゲームを起動します。Modは自動的にポート9876でHTTPサーバーを起動します。

### 4. AIを接続

**[→ AIツール統合ガイド](./AI-TOOLS.md)** — 5ステップのセットアップ手順と、Claude Code、Cursor、VS Code、ZCode、DeepSeek Harness、Codex、Gemini CLI など各MCPホストの設定。

または、以下のリンクをAIエージェントに貼り付けて自動設定させることもできます：

```
https://github.com/langyo/minecraft-mod-mcp/blob/master/docs/guides/ja/AI-TOOLS.md
```

### 5. CLI の使用

**[→ CLI 使用ガイド](./CLI.md)** —— クライアントやサーバーの起動、バージョン・アカウント管理、SDK ビルドをすべてコマンドラインから。

---

## 使い方のヒント

### ゲームとの並行作業

通常、Minecraft から他のウィンドウに切り替えると一時停止画面が開き、MCP コマンドが中断されることがあります。以下のいずれかの方法で回避できます：

- **一時停止画面**：`Esc` を押して一時停止画面を開き、MCP オーバーレイの**マウス解放**ボタンをクリックします。これにより、一時停止画面が再表示されることなく自由にウィンドウを切り替えられます。
- **ゲーム内オーバーレイ**：3D 視点で**右上隅**の MCP オーバーレイボタンをクリックすると、一時的にマウスカーソルが解放されます。解放後は `Alt+Tab` でゲームから切り替えても自動停止しません——MCP 接続を維持したまま IDE や AI ツールで作業を続けるのに最適です。

### ポートとHTTPサーバー

ゲーム起動時に、ModはHTTPサーバーを起動します。デフォルトではポート **9876** を試行し、使用中の場合は **9875 → 9874 → ... → 9000** まで空きポートを探してフォールバックします。JVM引数 `-Dmcp.port=XXXX` または環境変数 `MC_MCP_PORT` で固定ポートを指定できます。

選択されたポートの確認方法：
- `GET /api/status` が `version`、`loader`、`port`、`pid`、`uptime` を返します——Node.jsブリッジはこれで自動検出します
- ブラウザで `http://localhost:{port}/debug` を開くと、MCPログやSSEイベント、接続状態を表示するライブダッシュボードが確認できます

MCバージョンとローダー情報はハンドシェイク時に `/api/status` で確認され、ブリッジとデバッグページの両方がどのMC環境に接続しているかを認識します。

---

## 仕組み

<details>
<summary>📸 スクリーンショット — クリックで展開</summary>
<img src="../screenshot.webp" alt="Minecraft Mod MCP スクリーンショット" width="100%"/>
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

このModはMinecraft内でポート9876のHTTPサーバーを実行します。お使いのAIツールはMCPプロトコル（stdioトランスポート）で `minecraft-mod-mcp` ブリッジに接続し、ブリッジがクリック、入力、スクリーンショットなどのすべてのコマンドをModへ転送します。Javaリフレクションにより、バージョン固有のコードなしですべてのMinecraftバージョンで動作します。

---

## ソースからのビルド

> このセクションはコントリビューター向けです。Modを使用するだけの場合は、上記の[はじめに](#はじめに)をご覧ください。

[CONTRIBUTING.md](https://github.com/langyo/minecraft-mod-mcp/blob/master/CONTRIBUTING.md)で開発環境のセットアップ、プロジェクト構成、ガイドラインをご確認ください。

---

## ライセンス

以下のいずれかのライセンスの下で提供されます：

- Apache License, Version 2.0 ([LICENSE-APACHE](https://github.com/langyo/minecraft-mod-mcp/blob/master/LICENSE-APACHE) または http://www.apache.org/licenses/LICENSE-2.0)
- MIT License ([LICENSE-MIT](https://github.com/langyo/minecraft-mod-mcp/blob/master/LICENSE-MIT) または http://opensource.org/licenses/MIT)

お好みで選択してください。
