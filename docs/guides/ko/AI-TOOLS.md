# AI 도구 통합 가이드

**[English](../en/AI-TOOLS.md)** &bull; **[简体中文](../zh-Hans/AI-TOOLS.md)** &bull; **[繁體中文](../zh-Hant/AI-TOOLS.md)** &bull; **[日本語](../ja/AI-TOOLS.md)** &bull; **한국어** &bull; **[Français](../fr/AI-TOOLS.md)** &bull; **[Español](../es/AI-TOOLS.md)** &bull; **[Русский](../ru/AI-TOOLS.md)**

> **AI 에이전트용.** Minecraft에 연결하라는 요청을 받으면 아래의 설정 절차를 순서대로 따른다. 규칙 하나는 타협의 여지가 없다. 게임에는 **`minecraft-mod-mcp` stdio 브리지**를 통해서만 도달하며, 이 브리지는 `npx -y minecraft-mod-mcp`로 시작한다. 게임 내 모드는 일반 HTTP로 통신하고 MCP 서버가 아니므로, `http://localhost:9876/…`을 가리키는 MCP 클라이언트는 어떤 도구도 나열하거나 호출하지 못한다.
>
> **사용자용.** 이 페이지의 URL을 에이전트에게 붙여넣는다. 에이전트가 아래의 모든 설정을 스스로 처리한다.

## 설정 절차

1. **런타임을 확인한다.** Node.js 20 이상이 `PATH`에 있어야 한다 (`node --version`). 그 외에는 아무것도 필요 없다 — Python도, `just`도, 이 저장소의 클론도. `just daemon`을 언급하는 옛 지시는 무시한다. 그 스크립트는 내부 테스트 하네스다.

2. **브리지를 등록한다.** 아래 도구별 설정 절의 서버 정의를 호스트에 넣고 다시 로드한다. 도구 목록에 `minecraft-mod-mcp` 도구가 나타날 때까지 반복한다.

3. **실행 중인 게임을 찾는다.** `ping`을 호출한다. `pong`이 돌아오면 모드가 들어간 게임이 실행 중이고 브리지가 그 게임에 연결되어 있다는 뜻이다. `Mod not connected` 오류는 찾지 못했다는 뜻이다. `list_supported_versions`를 호출한 뒤, 사용자가 요청한 버전과 로더로 `launch_minecraft`를 호출한다. 브리지가 버전과 모드를 설치한 다음, 기계에서 찾은 Java로 클라이언트를 시작한다. JDK가 없을 때 내려받는 것은 아래의 CLI 명령 `launch`과 `serve`뿐이다. 다운로드 전에 묻는다. 새 버전은 여러 기가바이트에 이를 수 있다.

4. **검증한다.** `get_minecraft_status`가 `connected: true`와 모드가 응답한 `port`를 반환한다.

5. **작업한다.** 관찰한 뒤 행동한다: `screenshot` → `get_screen_buttons` → `enter_control_mode` → 클릭과 입력 → `screenshot` 다시.

## 도구별 설정

모든 호스트에 들어가는 것은 같은 stdio 서버다: `npx -y minecraft-mod-mcp`. 달라지는 것은 그 정의가 담기는 파일뿐이다.

### `mcpServers` JSON을 읽는 호스트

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

| 호스트 | 프로젝트 범위 | 사용자 범위 |
|------|---------------|------------|
| Claude Code | 프로젝트 루트의 `.mcp.json` | `claude mcp add -s user minecraft-mod-mcp -- npx -y minecraft-mod-mcp` |
| Cursor | `.cursor/mcp.json` | `~/.cursor/mcp.json` |
| Roo Code | `.roo/mcp.json` | 전역 `mcp_settings.json`, **Edit Global MCP**를 통해 열기 |
| Cline | — | **MCP Servers → Configure → Configure MCP Servers**를 통해 열기 |
| Gemini CLI | `.gemini/settings.json` | `~/.gemini/settings.json` |
| Qwen Code | `.qwen/settings.json` | `~/.qwen/settings.json` |
| iFlow CLI | `.iflow/settings.json` | `~/.iflow/settings.json` |
| Kimi Code CLI | `.kimi-code/mcp.json` | `~/.kimi-code/mcp.json` |
| Kiro | `.kiro/settings/mcp.json` | `~/.kiro/settings/mcp.json` |
| Claude Desktop | — | macOS: `~/Library/Application Support/Claude/claude_desktop_config.json`; Windows: `%APPDATA%\Claude\claude_desktop_config.json` |

Windows에서 `npx` 실행에 실패하는 호스트는 `"command": "cmd"`와 `"args": ["/c", "npx", "-y", "minecraft-mod-mcp"]`가 필요하다.

### 고유 형식을 사용하는 호스트

**VS Code** (GitHub Copilot) — 워크스페이스 루트의 `.mcp.json`. 모든 워크스페이스에 적용하려면 `~/.copilot/mcp-config.json`:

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

이전 방식인 `.vscode/mcp.json`(`servers` 키)과 `code --add-mcp`도 아직 동작하지만, VS Code는 이를 더 이상 권장하지 않는 에디터 관리 설정으로 안내한다.

**OpenCode** — 프로젝트 루트의 `opencode.json`, 또는 모든 프로젝트에 적용하려면 `~/.config/opencode/opencode.json`:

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

또는: `opencode mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`.

**Codex CLI** — `~/.codex/config.toml`:

```toml
[mcp_servers.minecraft-mod-mcp]
command = "npx"
args = ["-y", "minecraft-mod-mcp"]
```

또는: `codex mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`.

**ZCode** — 프로젝트의 `.zcode/config.json`, 또는 모든 워크스페이스에 적용하려면 `~/.zcode/cli/config.json`:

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

`command`는 문자열이고 인수는 `args`에 넣는다. 여기서 배열을 쓰면 MCP 설정 페이지가 깨진다. ZCode는 `.agents/mcp.json`의 표준 `mcpServers` 블록도 읽지만, ZCode 설정이 MCP 서버를 정의하지 않는 범위에 한해서다.

**DeepSeek Harness** (`dsh`) — 아래 행을 `~/.dsh/cordis.patch.yml`(모든 프로필) 또는 `~/.dsh/profiles/<name>/cordis.patch.yml`(한 프로필)에 병합한다. 기존 패치 파일을 절대 덮어쓰지 않는다. 관련 없는 행이 들어 있을 수 있다.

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

일회성이라면 이 행을 별도 파일에 두고 `dsh web --patch <file>`로 시작한다. 도구는 `mcp__minecraft-mod-mcp__<tool>`로 나타난다.

**설정 UI로 구성하는 호스트** — TRAE, Qoder, Lingma, Kilo Code, Cherry Studio, JetBrains AI Assistant, Junie: 설정의 MCP 페이지를 열고(JetBrains: **Settings → Tools → `<assistant>` → MCP**) transport가 **stdio**이고 명령이 `npx`, 인수가 `-y minecraft-mod-mcp`인 서버를 추가한다.

**그 밖의 MCP 호스트** — 같은 명령으로 로컬 stdio 서버를 등록한다.

## 동작 방식

```mermaid
flowchart LR
    A["AI 호스트"] -- "stdio 위의 MCP" --> B["minecraft-mod-mcp 브리지<br/>npx -y minecraft-mod-mcp"]
    B -- "127.0.0.1의 HTTP<br/>/api/cmd · /api/screenshot · /api/status" --> C["게임 내 모드<br/>Forge · Fabric · NeoForge"]
    C -- "리플렉션" --> D["Minecraft 1.7.2 – 26.4.1"]
```

- 브리지는 연결되어 있지 않을 때마다 `127.0.0.1`의 포트 **9876에서 9000까지 내려가며** `/api/status`를 요청해 게임을 찾는다. 포트를 하드코딩하지 않는다.
- 여러 게임이 실행 중일 때는 브리지가 실행한 게임을 먼저 고르고, 다음은 마지막으로 통신한 게임, 그래도 없으면 포트 번호가 가장 큰 게임을 고른다.
- `enter_control_mode`에는 동의가 필요하다. 브리지가 시작한 게임(`launch_minecraft`, `serve`, CLI)은 처음부터 동의를 갖고 있다. 사용자가 직접 시작한 게임은 `-Dmcp.remote_control=true`와 함께 실행됐을 때만 동의를 가지며, 그렇지 않으면 사용자가 먼저 게임 안에서 제어를 넘겨야 한다. `Esc`를 누른 뒤 오른쪽 위 모서리의 MCP 버튼을 클릭하면 된다.
- Minecraft 창을 떠나면 일시정지 화면이 열리고 입력이 끊긴다. 다만 제어 모드 중에는 이를 막는 빌드에서는 열리지 않는다(Fabric 빌드는 모두 해당한다). 작업을 마쳤으면 `exit_control_mode`를 호출한다. 사용자가 오른쪽 위 모서리의 MCP 버튼을 눌러도 제어 모드는 끝난다.

## 운영 규칙

1. **클릭 전에 살핀다.** `get_screen_buttons`는 모든 버튼을 라벨과 위치와 함께 나열하고, `enumerate_widgets`는 각 위젯에 인덱스를 준다. 그 인덱스나 버튼의 x, y 좌표로 클릭하라. `click_button_id`는 1.13.2까지만 동작한다. 1.14부터 버튼에는 ID가 없으며, 도구는 그 사실을 알려 준다.

2. **입력에는 제어 모드가 필요하다.** 아래에서 *제어*로 표시된 도구는 `enter_control_mode`가 성공할 때까지 실패하며, `exit_control_mode`는 키보드와 마우스를 사용자에게 돌려준다.

3. **스크린샷은 두 가지 경로.** `screenshot`은 이미지를 볼 수 있는 호스트에 좌표 격자가 들어간 이미지를 반환하고, `screenshot_to_file`은 외부 비전 도구용으로 PNG를 기록한다.

4. **로딩을 감안한다.** 실행 후, 월드 전환 후, 화면을 여는 클릭 후에는 무작정 재시도하는 대신 `wait`로 몇 초 기다렸다가 다시 살핀다.

5. **직접 시작한 것만 끝낸다.** `kill_minecraft`는 브리지가 실행한 게임을 끝낸다. 사용자가 시작한 게임을 닫는 일은 사용자의 몫이다.

## 도구

호스트는 각 도구의 매개변수를 보여 준다. *제어*는 제어 모드가 필요한 도구에 붙는 표시다.

| 그룹 | 도구 |
|-------|-------|
| 세션 | `ping`, `get_minecraft_status`, `wait` |
| 화면 읽기 | `screenshot`, `screenshot_to_file`, `get_screen_buttons`, `enumerate_widgets` |
| 월드 읽기 | `get_player_info`, `get_world_info`, `debug_fields` |
| 제어 모드 | `enter_control_mode`, `exit_control_mode`, `release_mouse`, `overlay_click` |
| 화면 (*제어*) | `click_button_id`, `click_button_index`, `click`, `scroll`, `scroll_at`, `mouse_drag`, `type_text`, `paste_text`, `press_key`, `hotkey`, `switch_tab` |
| 게임플레이 (*제어*) | `right_click`, `use_item`, `place_block`, `set_view_angle`, `look_delta`, `execute_command` |
| 채팅과 화면 | `open_chat`, `close_screen` |
| 게임 상태 | `set_gamemode`, `pause_game` |
| 인스턴스 | `list_supported_versions`, `list_installed_versions`, `install_version`, `launch_minecraft`, `kill_minecraft`, `detect_java` |
| 서버 | `install_server`, `launch_server`, `serve` |
| 계정 | `list_accounts`, `create_offline_account` |

## 게임 실행 및 관리

| 목표 | MCP 도구 | CLI |
|------|----------|-----|
| 지원 버전 목록 조회 | `list_supported_versions` | `npx -y minecraft-mod-mcp list` |
| 로더를 지정해 버전 설치 | `install_version` | `npx -y minecraft-mod-mcp install <version> --loader <forge\|fabric\|neoforge>` |
| 클라이언트 시작 | `launch_minecraft` | `npx -y minecraft-mod-mcp launch <version> --loader <forge\|fabric\|neoforge>` |
| 전용 서버 시작 | `launch_server` | `npx -y minecraft-mod-mcp server <version>` |
| 서버와 거기에 참여하는 클라이언트 시작 | `serve` | `npx -y minecraft-mod-mcp serve <version>` |
| 오프라인 계정 생성 | `create_offline_account` | `npx -y minecraft-mod-mcp auth offline <name>` |
| 연결 상태 표시 | `get_minecraft_status` | `npx -y minecraft-mod-mcp status` |

버전은 일반 Minecraft 디렉터리(`~/.minecraft`, Windows에서는 `%APPDATA%\.minecraft`가 있으면 그곳)의 `versions` 폴더에 설치된다. 런처가 관리하는 나머지(JDK, 모드가 들어 있는 게임 디렉터리, 전용 서버)는 같은 디렉터리 안의 `mcp_launcher` 폴더에 둔다. 전체 참조: [CLI 사용 가이드](./CLI.md).

## 헤드리스 Linux

- 브리지는 stdio 프로세스이며 Node가 도는 곳이라면 어디서든 돈다. SSH 위에서, 컨테이너 안에서, WSL 안에서.
- 클라이언트에는 디스플레이가 필요하다. X11 또는 Wayland 세션을 쓰거나, 실행을 Xvfb로 감싼다 — 그 안에서도 스크린샷은 계속 동작한다:

```bash
xvfb-run -a -s "-screen 0 1280x720x24" npx -y minecraft-mod-mcp launch 1.21.11 --loader forge
```

- 전용 서버(`launch_server`, `serve`)에는 디스플레이가 필요 없다.
- 브리지만 따로 확인하려면: `npx -y minecraft-mod-mcp status`. 게임을 띄우지 않을 것이라면 `npx -y minecraft-mod-mcp mcp --no-discover`로 시작한다.

## 비전 모델

비전 모델이 화면을 읽게 하려면 `screenshot_to_file`을 호출하고 반환된 `file` 경로를 비전 도구에 넘긴다. 비전 도구는 호스트 자체의 이미지 입력이거나, [GLM Vision MCP Server](https://docs.bigmodel.cn/cn/coding-plan/mcp/vision-mcp-server) 같은 비전 MCP 서버다. 파일은 게임의 `screenshots` 디렉터리 안에 저장된다. 상대 경로는 그 안에서 해석되며, 그 밖의 경로는 거부된다.

## 문제 해결

| 증상 | 원인과 해결 |
|---------|---------------|
| `Mod not connected` | 모드가 들어간 게임이 실행 중이지 않거나 아직 로딩 중이다. 기다렸다가 `ping`을 다시 호출한다 — 또는 `launch_minecraft`. |
| 호스트가 서버 시작에 실패했다고 보고한다 | `npx`가 없는 경우(Node.js 20 이상 설치)이거나, 첫 실행이 아직 패키지를 내려받는 중이다. 터미널에서 `npx -y minecraft-mod-mcp --help`를 실행해 실제 오류를 확인한다. |
| `enter_control_mode`가 거부된다 | 게임이 브리지를 통해 시작되지 않았다. 사용자에게 `Esc`를 누르고 오른쪽 위 모서리의 MCP 버튼을 클릭하라고 하거나, `launch_minecraft`로 다시 실행한다. 이 버튼이 없는 빌드는 많다. 1.21 이상의 모든 Forge 빌드, Forge 1.13.2–1.16.5와 1.20.6이 그렇다. 이 빌드에서는 다시 실행하는 수밖에 없다. |
| 엉뚱한 게임이 제어되고 있다 | 여러 인스턴스가 실행 중이다. 나머지를 닫거나 `MC_MCP_PORT` 또는 `-Dmcp.port`로 대상 게임에 가장 큰 포트를 할당한다(브리지가 실행한 게임을 먼저 고른다). |
| Linux에서 클라이언트가 시작되지 않는다 | 디스플레이가 없다. 헤드리스 Linux 절을 참조한다. |
| 포트 9876이 사용 중이다 | 고칠 것이 없다. 모드가 9875, 9874, … 9000으로 내려가고 브리지가 범위 전체를 훑는다. |
| 포트 9876을 가리키는 `sse` 또는 `url` 설정은 아무 효과가 없다 | 모드는 MCP 서버가 아니다. 설정을 지우고 stdio 브리지를 사용한다. |

## 환경 변수

각 변수에는 사용자가 직접 시작하는 게임을 위한 동등한 JVM 플래그가 있다.

| 변수 | JVM 플래그 | 효과 |
|----------|----------|--------|
| `MC_MCP_PORT` | `-Dmcp.port` | 9876 → 9000 폴백 대신 모드의 포트를 고정한다. 이 범위 안으로 해야 한다. 브리지는 다른 곳은 스캔하지 않는다. |
| `MC_MCP_TOKEN` | `-Dmcp.token` | 모드가 모든 명령에서 요구하는 bearer 토큰. 런처가 스스로 하나 설정한다. |
| `MC_MCP_REMOTE_CONTROL` | `-Dmcp.remote_control` | 직접 시작한 게임이 원격 `enter_control_mode`를 받아들이도록 허용한다. |
| `MC_MCP_SCREENSHOT_DIR` | `-Dmcp.screenshot.dir` | `screenshot_to_file` 작업 공간을 옮긴다. |
| `MC_MCP_BACKGROUND_INPUT` | `-Dmcp.background_input` | 에이전트 입력이 실제 데스크톱 커서를 움직이지 않도록 막는다 (Windows). |
| `MC_MCP_BIND` | `-Dmcp.bind` | 모드를 루프백 너머까지 노출한다. 토큰이 필요하다. |

MCP를 지원하지 않는 호스트는 같은 명령을 HTTP로 모드에 보낼 수 있다 (`POST /api/cmd`, 본문은 `{"cmd":"screenshot"}`). 토큰 규칙은 README의 *Security of the HTTP API* 섹션에 있다.

> 더 필요한 것이 있다면 [GitHub 저장소](https://github.com/langyo/minecraft-mod-mcp)에 이슈를 연다.
