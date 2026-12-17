# AIツール統合ガイド

**[English](../en/AI-TOOLS.md)** &bull; **[简体中文](../zh-Hans/AI-TOOLS.md)** &bull; **[繁體中文](../zh-Hant/AI-TOOLS.md)** &bull; **日本語** &bull; **[한국어](../ko/AI-TOOLS.md)** &bull; **[Français](../fr/AI-TOOLS.md)** &bull; **[Español](../es/AI-TOOLS.md)** &bull; **[Русский](../ru/AI-TOOLS.md)**

> **AIエージェント向け。** Minecraftへの接続を依頼されたら、下のセットアップ手順を順番に実行してください。例外を許さないルールが一つあります。ゲームへは **`minecraft-mod-mcp` stdioブリッジ** を通じて到達し、ブリッジは `npx -y minecraft-mod-mcp` で起動します。ゲーム内MODは素のHTTPで通信します。MCPサーバーではないため、`http://localhost:9876/…` を指したMCPクライアントはツールの一覧も呼び出しも決してできません。
>
> **ユーザー向け。** このページのURLをエージェントに貼り付けてください。以下の設定はすべてエージェントが自分で行います。

## セットアップ手順

1. **ランタイムを確認します。** Node.js 20以降が `PATH` 上に必要です（`node --version`）。それ以外に必要なものはありません — Pythonも `just` もこのリポジトリのクローンも不要です。`just daemon` に言及した古い指示は無視してください。そのスクリプトは内部テストハーネスです。

2. **ブリッジを登録します。** 下の「ツール別の設定」のサーバー定義をホストに登録してリロードし、`minecraft-mod-mcp` のツールがツール一覧に現れるまで繰り返します。

3. **動いているゲームを探します。** `ping` を呼び出します。`pong` が返れば、MOD入りのゲームが動いていて、ブリッジがそこに接続済みです。`Mod not connected` というエラーは、見つからなかったことを意味します。`list_supported_versions` を呼び出し、ユーザーが依頼したバージョンとMODローダーで `launch_minecraft` を呼び出します。ブリッジがバージョンとMODをインストールし、マシン上で見つけたJavaでクライアントを起動します。JDKが不足している場合にダウンロードするのは、下記のCLIコマンド `launch` と `serve` だけです。ダウンロードの前に確認を取ってください。新規バージョンは数GBになることがあります。

4. **検証します。** `get_minecraft_status` が `connected: true` と、MODが応答した `port` を返します。

5. **作業します。** まず観察し、それから行動します: `screenshot` → `get_screen_buttons` → `enter_control_mode` → クリックと入力 → もう一度 `screenshot`。

## ツール別の設定

すべてのホストで同じstdioサーバーを使います: `npx -y minecraft-mod-mcp`。違うのはその定義を置くファイルだけです。

### `mcpServers` JSON を読むホスト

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

| ホスト | プロジェクトスコープ | ユーザースコープ |
|------|---------------|------------|
| Claude Code | プロジェクトルートの `.mcp.json` | `claude mcp add -s user minecraft-mod-mcp -- npx -y minecraft-mod-mcp` |
| Cursor | `.cursor/mcp.json` | `~/.cursor/mcp.json` |
| Roo Code | `.roo/mcp.json` | グローバルの `mcp_settings.json`。**Edit Global MCP** から開く |
| Cline | — | **MCP Servers → Configure → Configure MCP Servers** から開く |
| Gemini CLI | `.gemini/settings.json` | `~/.gemini/settings.json` |
| Qwen Code | `.qwen/settings.json` | `~/.qwen/settings.json` |
| iFlow CLI | `.iflow/settings.json` | `~/.iflow/settings.json` |
| Kimi Code CLI | `.kimi-code/mcp.json` | `~/.kimi-code/mcp.json` |
| Kiro | `.kiro/settings/mcp.json` | `~/.kiro/settings/mcp.json` |
| Claude Desktop | — | macOS: `~/Library/Application Support/Claude/claude_desktop_config.json`; Windows: `%APPDATA%\Claude\claude_desktop_config.json` |

Windowsでは `npx` の起動に失敗するホスト向けに、`"command": "cmd"` と `"args": ["/c", "npx", "-y", "minecraft-mod-mcp"]` を使います。

### 独自形式を持つホスト

**VS Code**（GitHub Copilot）——ワークスペースルートの `.mcp.json`。すべてのワークスペース共通なら `~/.copilot/mcp-config.json`:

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

以前の `.vscode/mcp.json`（`servers` キー）と `code --add-mcp` もまだ使えますが、VS Codeはこれらを非推奨のエディター管理設定としています。

**OpenCode** — プロジェクトルートの `opencode.json`。全プロジェクト共通なら `~/.config/opencode/opencode.json`:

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

または: `opencode mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`。

**Codex CLI** — `~/.codex/config.toml`:

```toml
[mcp_servers.minecraft-mod-mcp]
command = "npx"
args = ["-y", "minecraft-mod-mcp"]
```

または: `codex mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`。

**ZCode** — プロジェクトなら `.zcode/config.json`、全ワークスペース共通なら `~/.zcode/cli/config.json`:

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

`command` は文字列で、引数は `args` に置きます。ここで配列にするとMCP設定ページが壊れます。ZCodeは `.agents/mcp.json` の標準的な `mcpServers` ブロックも読みますが、ZCode設定がMCPサーバーを定義していないスコープに限られます。

**DeepSeek Harness** (`dsh`) — この行を `~/.dsh/cordis.patch.yml`（全プロファイル）または `~/.dsh/profiles/<name>/cordis.patch.yml`（単一プロファイル）にマージしてください。既存のパッチファイルを上書きしてはいけません。無関係な行が含まれていることがあります。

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

一回きりの用途では、この行を専用のファイルに置き、`dsh web --patch <file>` で起動します。ツールは `mcp__minecraft-mod-mcp__<tool>` という形で現れます。

**設定UIから設定するホスト** — TRAE、Qoder、Lingma、Kilo Code、Cherry Studio、JetBrains AI Assistant、Junie: 設定のMCPページを開き（JetBrainsでは **Settings → Tools → `<assistant>` → MCP**）、トランスポート **stdio**、コマンド `npx`、引数 `-y minecraft-mod-mcp` でサーバーを追加します。

**その他のMCPホスト** — 同じコマンドでローカルのstdioサーバーを登録します。

## 仕組み

```mermaid
flowchart LR
    A["AIホスト"] -- "stdio上のMCP" --> B["minecraft-mod-mcp ブリッジ<br/>npx -y minecraft-mod-mcp"]
    B -- "127.0.0.1 上のHTTP<br/>/api/cmd · /api/screenshot · /api/status" --> C["ゲーム内MOD<br/>Forge · Fabric · NeoForge"]
    C -- "リフレクション" --> D["Minecraft 1.7.2 – 26.4.1"]
```

- 接続していないときはいつでも、ブリッジは `127.0.0.1` 上の **9876から9000まで** の各ポートに `/api/status` を要求してゲームを探します。ポートをハードコードしないでください。
- 複数のゲームが動いている場合、自分が起動したゲームを優先し、次に最後に通信したゲーム、それでもなければポート番号が最も大きいゲームを選びます。
- `enter_control_mode` には同意が必要です。ブリッジが起動したゲーム（`launch_minecraft`、`serve`、CLI）には最初から同意があります。ユーザーが手動で起動したゲームは、`-Dmcp.remote_control=true` を付けて起動された場合にだけ同意があり、それ以外ではユーザーが先にゲーム内で制御を引き渡します。`Esc` を押し、右上隅のMCPボタンをクリックします。
- Minecraftのウィンドウから離れると一時停止画面が開き、入力も中断されます。ただし、制御モード中はそれを抑えるビルドでは開きません（Fabricのビルドはすべて該当します）。作業が済んだら `exit_control_mode` を呼び出してください。ユーザーが右上隅のMCPボタンをクリックしても制御モードは終了します。

## 運用ルール

1. **クリックの前に見る。** `get_screen_buttons` は各ボタンをラベルと位置付きで一覧し、`enumerate_widgets` は各ウィジェットにインデックスを付けます。そのインデックスか、ボタンの x・y 座標でクリックしてください。`click_button_id` が使えるのは 1.13.2 までです。1.14 以降のボタンには ID がなく、ツールはその旨を返します。

2. **入力には制御モードが必要。** 下の *制御* 付きのツールはすべて、`enter_control_mode` が成功するまで失敗します。`exit_control_mode` はキーボードとマウスをユーザーに返します。

3. **スクリーンショットは二方向に使える。** `screenshot` は、画像を表示できるホスト向けに座標グリッド付きの画像を返します。`screenshot_to_file` は外部のビジョンツール向けにPNGを書き出します。

4. **ロード時間を見込む。** 起動後、ワールド切り替え後、画面を開くクリックの後は、盲目的に再試行するのではなく、`wait` を数秒実行してからもう一度確認します。

5. **自分が起動したものだけ止める。** `kill_minecraft` はブリッジが起動したゲームを終了させます。ユーザーが起動したゲームの後始末はユーザーのものです。

## ツール

ホストは各ツールのパラメータを表示します。*制御* は制御モードを必要とするツールの印です。

| グループ | ツール |
|-------|-------|
| セッション | `ping`, `get_minecraft_status`, `wait` |
| 画面の読み取り | `screenshot`, `screenshot_to_file`, `get_screen_buttons`, `enumerate_widgets` |
| ワールドの読み取り | `get_player_info`, `get_world_info`, `debug_fields` |
| 制御モード | `enter_control_mode`, `exit_control_mode`, `release_mouse`, `overlay_click` |
| 画面 (*制御*) | `click_button_id`, `click_button_index`, `click`, `scroll`, `scroll_at`, `mouse_drag`, `type_text`, `paste_text`, `press_key`, `hotkey`, `switch_tab` |
| ゲームプレイ (*制御*) | `right_click`, `use_item`, `place_block`, `set_view_angle`, `look_delta`, `execute_command` |
| チャットと画面 | `open_chat`, `close_screen` |
| ゲーム状態 | `set_gamemode`, `pause_game` |
| インスタンス | `list_supported_versions`, `list_installed_versions`, `install_version`, `launch_minecraft`, `kill_minecraft`, `detect_java` |
| サーバー | `install_server`, `launch_server`, `serve` |
| アカウント | `list_accounts`, `create_offline_account` |

## ゲームの起動と管理

| 目的 | MCPツール | CLI |
|------|----------|-----|
| 対応バージョンの一覧 | `list_supported_versions` | `npx -y minecraft-mod-mcp list` |
| MODローダーを指定してバージョンをインストール | `install_version` | `npx -y minecraft-mod-mcp install <version> --loader <forge\|fabric\|neoforge>` |
| クライアントを起動 | `launch_minecraft` | `npx -y minecraft-mod-mcp launch <version> --loader <forge\|fabric\|neoforge>` |
| 専用サーバーを起動 | `launch_server` | `npx -y minecraft-mod-mcp server <version>` |
| サーバーと、それに参加するクライアントを起動 | `serve` | `npx -y minecraft-mod-mcp serve <version>` |
| オフラインアカウントを作成 | `create_offline_account` | `npx -y minecraft-mod-mcp auth offline <name>` |
| 接続状態を表示 | `get_minecraft_status` | `npx -y minecraft-mod-mcp status` |

バージョンは通常の Minecraft ディレクトリ（`~/.minecraft`、Windows では存在すれば `%APPDATA%\.minecraft`）の `versions` フォルダにインストールされます。ランチャーが管理するほかのもの（JDK、MODを格納するゲームディレクトリ、専用サーバー）は同じディレクトリ内の `mcp_launcher` フォルダに置かれます。完全なリファレンス: [CLI使用ガイド](./CLI.md)。

## ヘッドレス Linux

- ブリッジはstdioプロセスで、Nodeが動く場所ならどこでも動きます。SSH越し、コンテナ内、WSL内でも。
- クライアントにはディスプレイが必要です。X11またはWaylandのセッションを使うか、起動をXvfbで包んでください — スクリーンショットはそこでも機能し続けます:

```bash
xvfb-run -a -s "-screen 0 1280x720x24" npx -y minecraft-mod-mcp launch 1.21.11 --loader forge
```

- 専用サーバー（`launch_server`、`serve`）にはディスプレイが不要です。
- ブリッジ単体を確認するには: `npx -y minecraft-mod-mcp status`。ゲームを動かさないのなら `npx -y minecraft-mod-mcp mcp --no-discover` で起動します。

## ビジョンモデル

ビジョンモデルに画面を読ませるには、`screenshot_to_file` を呼び出し、返された `file` パスをビジョンツール（ホスト自身の画像入力、または [GLM Vision MCP Server](https://docs.bigmodel.cn/cn/coding-plan/mcp/vision-mcp-server) のようなビジョンMCPサーバー）に渡します。ファイルはゲームの `screenshots` ディレクトリ内に置かれます。相対パスはそこで解決され、その外側のパスは拒否されます。

## トラブルシューティング

| 症状 | 原因と対処 |
|---------|---------------|
| `Mod not connected` | MOD入りのゲームが動いていないか、まだロード中です。待ってから `ping` をもう一度呼び出す — または `launch_minecraft`。 |
| ホストがサーバーの起動に失敗したと報告する | `npx` が見つからない（Node.js 20以降をインストール）か、初回実行がまだパッケージをダウンロード中です。ターミナルで `npx -y minecraft-mod-mcp --help` を実行し、本当のエラーを確認します。 |
| `enter_control_mode` が拒否される | ゲームがブリッジから起動されていません。ユーザーに `Esc` を押して右上隅のMCPボタンをクリックするよう依頼するか、`launch_minecraft` で再起動します。このボタンを持たないビルドは多く、1.21以降のすべてのForgeビルド、Forge 1.13.2–1.16.5および1.20.6が該当します。それらでは再起動するしかありません。 |
| 間違ったゲームを操作している | 複数のインスタンスが動いています。余分なものを閉じるか、`MC_MCP_PORT` か `-Dmcp.port` で対象のゲームに一番大きいポートを割り当てます（ブリッジは自分が起動したゲームを優先します）。 |
| Linuxでクライアントが起動しない | ディスプレイがありません。「ヘッドレス Linux」の節を参照。 |
| ポート9876が使用中 | 対処は不要です。MODは9875、9874、… 9000へ下がり、ブリッジは範囲全体を走査します。 |
| ポート9876を指す `sse` や `url` の設定が何もしない | MODはMCPサーバーではありません。削除してstdioブリッジを使います。 |

## 環境変数

ユーザーが手動で起動するゲーム向けに、それぞれ同等のJVMフラグがあります。

| 変数 | JVMフラグ | 効果 |
|----------|----------|--------|
| `MC_MCP_PORT` | `-Dmcp.port` | 9876 → 9000 のフォールバックの代わりに、MODのポートを固定します。この範囲内にしてください。ブリッジは他をスキャンしません。 |
| `MC_MCP_TOKEN` | `-Dmcp.token` | MODがすべてのコマンドで要求するベアラートークン。ランチャーは自分で一つを設定します。 |
| `MC_MCP_REMOTE_CONTROL` | `-Dmcp.remote_control` | 手動起動のゲームがリモートの `enter_control_mode` を受け付けられるようにします。 |
| `MC_MCP_SCREENSHOT_DIR` | `-Dmcp.screenshot.dir` | `screenshot_to_file` の作業ディレクトリを移動します。 |
| `MC_MCP_BACKGROUND_INPUT` | `-Dmcp.background_input` | エージェントの入力が実際のデスクトップカーソルを動かさないようにします（Windows）。 |
| `MC_MCP_BIND` | `-Dmcp.bind` | MODをループバックの外に公開します。トークンが必要です。 |

MCP非対応のホストは、同じコマンドをHTTP経由でMODに送れます（`{"cmd":"screenshot"}` を付けた `POST /api/cmd`）。トークンの規則はREADMEの *Security of the HTTP API* の節にあります。

> ほかに何か必要ですか？ [GitHubリポジトリ](https://github.com/langyo/minecraft-mod-mcp) でIssueを開いてください。
