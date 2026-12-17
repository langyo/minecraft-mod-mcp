# Руководство по интеграции с AI-инструментами

**[English](../en/AI-TOOLS.md)** &bull; **[简体中文](../zh-Hans/AI-TOOLS.md)** &bull; **[繁體中文](../zh-Hant/AI-TOOLS.md)** &bull; **[日本語](../ja/AI-TOOLS.md)** &bull; **[한국어](../ko/AI-TOOLS.md)** &bull; **[Français](../fr/AI-TOOLS.md)** &bull; **[Español](../es/AI-TOOLS.md)** &bull; **Русский**

> **Для ИИ-агентов.** Когда вас просят подключиться к Minecraft, выполняйте описанный ниже порядок настройки шаг за шагом. Одно правило не подлежит обсуждению: игра достижима только через **stdio-мост `minecraft-mod-mcp`**, запускаемый командой `npx -y minecraft-mod-mcp`. Внутриигровой мод говорит по обычному HTTP; это не MCP-сервер, поэтому MCP-клиент, направленный на `http://localhost:9876/…`, никогда не увидит и не вызовет ни один инструмент.
>
> **Для людей.** Вставьте своему агенту URL этой страницы — он сам настроит всё описанное ниже.

## Порядок настройки

1. **Проверьте окружение.** На `PATH` должен быть Node.js 20 или новее (`node --version`). Больше ничего не требуется — ни Python, ни `just`, ни клона этого репозитория. Игнорируйте старые инструкции, упоминающие `just daemon`: этот скрипт — внутренний тестовый стенд.

2. **Зарегистрируйте мост.** Пропишите в своём хосте определение сервера из описанного ниже раздела «Настройка по инструментам» и перезагрузите его; повторяйте, пока инструменты `minecraft-mod-mcp` не появятся в списке ваших инструментов.

3. **Найдите запущенную игру.** Вызовите `ping`. Ответ `pong` означает, что игра с модом запущена и мост привязан к ней. Ошибка `Mod not connected` означает, что игр не нашлось: вызовите `list_supported_versions`, затем `launch_minecraft` с версией и загрузчиком модов, которые попросил пользователь. Мост установит версию и мод, после чего запустит клиент на Java, найденном на машине; недостающий JDK скачивают только команды `launch` и `serve` CLI, описанные ниже. Прежде чем скачивать, спросите: новая версия может занимать несколько гигабайт.

4. **Проверьте результат.** `get_minecraft_status` возвращает `connected: true` и `port`, на котором ответил мод.

5. **Работайте.** Сначала наблюдайте, затем действуйте: `screenshot` → `get_screen_buttons` → `enter_control_mode` → кликните и введите текст → снова `screenshot`.

## Настройка по инструментам

Каждый хост получает один и тот же stdio-сервер: `npx -y minecraft-mod-mcp`. Различается только файл, в котором он прописан.

### Хосты, читающие JSON `mcpServers`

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

| Хост | Уровень проекта | Уровень пользователя |
|------|---------------|------------|
| Claude Code | `.mcp.json` в корне проекта | `claude mcp add -s user minecraft-mod-mcp -- npx -y minecraft-mod-mcp` |
| Cursor | `.cursor/mcp.json` | `~/.cursor/mcp.json` |
| Roo Code | `.roo/mcp.json` | глобальный `mcp_settings.json`, открывается через **Edit Global MCP** |
| Cline | — | открывается через **MCP Servers → Configure → Configure MCP Servers** |
| Gemini CLI | `.gemini/settings.json` | `~/.gemini/settings.json` |
| Qwen Code | `.qwen/settings.json` | `~/.qwen/settings.json` |
| iFlow CLI | `.iflow/settings.json` | `~/.iflow/settings.json` |
| Kimi Code CLI | `.kimi-code/mcp.json` | `~/.kimi-code/mcp.json` |
| Kiro | `.kiro/settings/mcp.json` | `~/.kiro/settings/mcp.json` |
| Claude Desktop | — | macOS: `~/Library/Application Support/Claude/claude_desktop_config.json`; Windows: `%APPDATA%\Claude\claude_desktop_config.json` |

Если хост под Windows не может запустить `npx`, укажите `"command": "cmd"` с `"args": ["/c", "npx", "-y", "minecraft-mod-mcp"]`.

### Хосты с собственным форматом

**VS Code** (GitHub Copilot) — `.mcp.json` в корне рабочей области или `~/.copilot/mcp-config.json` для всех рабочих областей:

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

Прежние `.vscode/mcp.json` (ключ `servers`) и `code --add-mcp` ещё работают, но VS Code называет их устаревшей конфигурацией, управляемой редактором.

**OpenCode** — `opencode.json` в корне проекта или `~/.config/opencode/opencode.json` для всех проектов:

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

Или: `opencode mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`.

**Codex CLI** — `~/.codex/config.toml`:

```toml
[mcp_servers.minecraft-mod-mcp]
command = "npx"
args = ["-y", "minecraft-mod-mcp"]
```

Или: `codex mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`.

**ZCode** — `.zcode/config.json` в проекте или `~/.zcode/cli/config.json` для всех рабочих пространств:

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

Здесь `command` — строка, а аргументы идут в `args`; массив на этом месте ломает страницу настроек MCP. ZCode также читает стандартный блок `mcpServers` из `.agents/mcp.json`, но только для области, конфиг ZCode которой не определяет MCP-серверов.

**DeepSeek Harness** (`dsh`) — допишите эту запись в `~/.dsh/cordis.patch.yml` (все профили) или `~/.dsh/profiles/<name>/cordis.patch.yml` (один профиль). Ни в коем случае не перезаписывайте существующий patch-файл: в нём могут быть посторонние записи.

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

Для разовой задачи держите запись в отдельном файле и запускайте с `dsh web --patch <file>`. Инструменты появятся как `mcp__minecraft-mod-mcp__<tool>`.

**Настраиваются через интерфейс настроек** — TRAE, Qoder, Lingma, Kilo Code, Cherry Studio, JetBrains AI Assistant и Junie: откройте страницу MCP в настройках (в JetBrains: **Settings → Tools → `<assistant>` → MCP**) и добавьте сервер с транспортом **stdio**, командой `npx` и аргументами `-y minecraft-mod-mcp`.

**Любой другой MCP-хост** — зарегистрируйте локальный stdio-сервер с той же командой.

## Как это работает

```mermaid
flowchart LR
    A["ИИ-хост"] -- "MCP поверх stdio" --> B["мост minecraft-mod-mcp<br/>npx -y minecraft-mod-mcp"]
    B -- "HTTP на 127.0.0.1<br/>/api/cmd · /api/screenshot · /api/status" --> C["Внутриигровой мод<br/>Forge · Fabric · NeoForge"]
    C -- "рефлексия" --> D["Minecraft 1.7.2 – 26.4.1"]
```

- Мост находит игру, опрашивая `/api/status` на `127.0.0.1` по портам **от 9876 вниз до 9000**, всякий раз, когда он не подключён. Никогда не зашивайте порт в код.
- Когда запущено несколько игр, мост предпочитает ту, которую запустил сам, затем ту, с которой общался последним, иначе — ту, что занимает самый высокий порт.
- Для `enter_control_mode` нужно согласие: игра, запущенная мостом (`launch_minecraft`, `serve`, CLI), получает его сразу. Игра, запущенная пользователем вручную, получает его только при запуске с `-Dmcp.remote_control=true`; иначе пользователь сначала передаёт управление в самой игре — `Esc`, затем кнопка MCP в правом верхнем углу.
- Если выйти из окна Minecraft, откроется экран паузы и ввод прервётся, кроме сборок, которые подавляют его в режиме управления (все сборки Fabric так делают). Закончив работу, вызовите `exit_control_mode`; пользователь тоже может завершить режим, нажав кнопку MCP в правом верхнем углу.

## Правила работы

1. **Смотрите, прежде чем кликать.** `get_screen_buttons` перечисляет все кнопки с подписями и границами, а `enumerate_widgets` даёт каждому виджету индекс; кликайте по этому индексу или по x и y кнопки. `click_button_id` работает только до 1.13.2: с 1.14 у кнопок нет ID, и инструмент так и отвечает.

2. **Ввод требует режима управления.** Каждый инструмент с пометкой *управление* ниже не сработает, пока не выполнится `enter_control_mode`, а `exit_control_mode` возвращает клавиатуру и мышь пользователю.

3. **Скриншоты работают в обе стороны.** `screenshot` возвращает изображение с координатной сеткой для хостов, которые умеют просматривать изображения; `screenshot_to_file` записывает PNG для внешнего визуального инструмента.

4. **Учитывайте загрузку.** После запуска, смены мира или клика, открывшего экран, выполните `wait` на несколько секунд и посмотрите ещё раз, вместо того чтобы слепо повторять попытки.

5. **Останавливайте только то, что запустили.** `kill_minecraft` завершает игру, запущенную мостом; игру, запущенную пользователем, закрывает он сам.

## Инструменты

Хост показывает параметры каждого инструмента. Пометка *управление* означает инструменты, требующие режима управления.

| Группа | Инструменты |
|-------|-------|
| Сессия | `ping`, `get_minecraft_status`, `wait` |
| Чтение экрана | `screenshot`, `screenshot_to_file`, `get_screen_buttons`, `enumerate_widgets` |
| Чтение мира | `get_player_info`, `get_world_info`, `debug_fields` |
| Режим управления | `enter_control_mode`, `exit_control_mode`, `release_mouse`, `overlay_click` |
| Экраны (*управление*) | `click_button_id`, `click_button_index`, `click`, `scroll`, `scroll_at`, `mouse_drag`, `type_text`, `paste_text`, `press_key`, `hotkey`, `switch_tab` |
| Геймплей (*управление*) | `right_click`, `use_item`, `place_block`, `set_view_angle`, `look_delta`, `execute_command` |
| Чат и экраны | `open_chat`, `close_screen` |
| Состояние игры | `set_gamemode`, `pause_game` |
| Экземпляры | `list_supported_versions`, `list_installed_versions`, `install_version`, `launch_minecraft`, `kill_minecraft`, `detect_java` |
| Серверы | `install_server`, `launch_server`, `serve` |
| Аккаунты | `list_accounts`, `create_offline_account` |

## Запуск и управление игрой

| Задача | Инструмент MCP | CLI |
|------|----------|-----|
| Список поддерживаемых версий | `list_supported_versions` | `npx -y minecraft-mod-mcp list` |
| Установить версию с загрузчиком модов | `install_version` | `npx -y minecraft-mod-mcp install <version> --loader <forge\|fabric\|neoforge>` |
| Запустить клиент | `launch_minecraft` | `npx -y minecraft-mod-mcp launch <version> --loader <forge\|fabric\|neoforge>` |
| Запустить выделенный сервер | `launch_server` | `npx -y minecraft-mod-mcp server <version>` |
| Запустить сервер и подключённый к нему клиент | `serve` | `npx -y minecraft-mod-mcp serve <version>` |
| Создать офлайн-аккаунт | `create_offline_account` | `npx -y minecraft-mod-mcp auth offline <name>` |
| Показать статус подключения | `get_minecraft_status` | `npx -y minecraft-mod-mcp status` |

Версии устанавливаются в папку `versions` обычного каталога Minecraft (`~/.minecraft`; в Windows — `%APPDATA%\.minecraft`, если он существует). Всё остальное, чем владеет лаунчер — JDK, игровой каталог с модом, выделенные серверы — лежит в папке `mcp_launcher` того же каталога. Полный справочник: [руководство по CLI](./CLI.md).

## Linux без графического интерфейса

- Мост — это stdio-процесс и работает везде, где работает Node: по SSH, в контейнере, в WSL.
- Клиенту нужен дисплей. Используйте сессию X11 или Wayland либо оберните запуск в Xvfb — скриншоты там продолжают работать:

```bash
xvfb-run -a -s "-screen 0 1280x720x24" npx -y minecraft-mod-mcp launch 1.21.11 --loader forge
```

- Выделенному серверу (`launch_server`, `serve`) дисплей не нужен.
- Чтобы проверить сам мост: `npx -y minecraft-mod-mcp status`, либо запустите его командой `npx -y minecraft-mod-mcp mcp --no-discover`, если игра запускаться не будет.

## Визуальные модели

Чтобы визуальная модель могла читать экран, вызовите `screenshot_to_file` и передайте возвращённый путь `file` визуальному инструменту — встроенному вводу изображений хоста или визуальному MCP-серверу, например [GLM Vision MCP Server](https://docs.bigmodel.cn/cn/coding-plan/mcp/vision-mcp-server). Файлы попадают в каталог `screenshots` игры; относительные пути разрешаются внутри него, пути вне его отклоняются.

## Устранение неполадок

| Симптом | Причина и решение |
|---------|---------------|
| `Mod not connected` | Игра с модом не запущена или ещё загружается. Подождите и снова вызовите `ping` — или `launch_minecraft`. |
| Хост сообщает, что не удалось запустить сервер | `npx` отсутствует (установите Node.js 20 или новее) либо первый запуск ещё скачивает пакет. Выполните `npx -y minecraft-mod-mcp --help` в терминале, чтобы увидеть настоящую ошибку. |
| `enter_control_mode` отклоняется | Игра была запущена не мостом. Попросите пользователя нажать `Esc` и щёлкнуть кнопку MCP в правом верхнем углу либо перезапустите игру через `launch_minecraft`. Во многих сборках такой кнопки нет: во всех сборках Forge начиная с 1.21, в Forge 1.13.2–1.16.5 и 1.20.6. Там остаётся только перезапуск. |
| Управляется не та игра | Запущено несколько экземпляров. Закройте лишние либо назначьте нужной игре самый высокий порт через `MC_MCP_PORT` или `-Dmcp.port` (мост предпочитает игру, которую запустил сам). |
| Клиент не запускается на Linux | Нет дисплея. См. раздел «Linux без графического интерфейса». |
| Порт 9876 занят | Исправлять нечего: мод смещается вниз на 9875, 9874, … 9000, а мост сканирует весь диапазон. |
| Конфиг с `sse` или `url`, указывающий на порт 9876, ничего не делает | Мод — не MCP-сервер. Удалите его и используйте stdio-мост. |

## Переменные окружения

У каждой есть эквивалент в виде JVM-флага для игр, которые пользователь запускает вручную.

| Переменная | JVM-флаг | Действие |
|----------|----------|--------|
| `MC_MCP_PORT` | `-Dmcp.port` | Фиксирует порт мода вместо перебора 9876 → 9000. Оставайтесь в этом диапазоне: мост больше нигде не ищет. |
| `MC_MCP_TOKEN` | `-Dmcp.token` | Bearer-токен, который мод требует на каждой команде. Лаунчер задаёт его сам. |
| `MC_MCP_REMOTE_CONTROL` | `-Dmcp.remote_control` | Позволяет запущенной вручную игре принимать удалённый `enter_control_mode`. |
| `MC_MCP_SCREENSHOT_DIR` | `-Dmcp.screenshot.dir` | Переносит рабочую папку `screenshot_to_file`. |
| `MC_MCP_BACKGROUND_INPUT` | `-Dmcp.background_input` | Не даёт вводу агента двигать реальный курсор рабочего стола (Windows). |
| `MC_MCP_BIND` | `-Dmcp.bind` | Открывает мод за пределы loopback. Требуется токен. |

Хосты без поддержки MCP могут отправлять те же команды моду по HTTP (`POST /api/cmd` с `{"cmd":"screenshot"}`); правила обращения с токеном описаны в разделе README *Security of the HTTP API*.

> Что-нибудь ещё? Откройте issue в [GitHub-репозитории](https://github.com/langyo/minecraft-mod-mcp).
