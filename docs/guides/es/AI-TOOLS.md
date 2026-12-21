# Guía de Integración de Herramientas de IA

**[English](../en/AI-TOOLS.md)** &bull; **[简体中文](../zh-Hans/AI-TOOLS.md)** &bull; **[繁體中文](../zh-Hant/AI-TOOLS.md)** &bull; **[日本語](../ja/AI-TOOLS.md)** &bull; **[한국어](../ko/AI-TOOLS.md)** &bull; **[Français](../fr/AI-TOOLS.md)** &bull; **Español** &bull; **[Русский](../ru/AI-TOOLS.md)**

> **Para agentes de IA.** Cuando te pidan que te conectes a Minecraft, sigue el procedimiento de configuración de abajo en orden. Una regla no es negociable: se llega al juego a través del **puente stdio `minecraft-mod-mcp`**, iniciado con `npx -y minecraft-mod-mcp`. El mod dentro del juego habla HTTP puro; no es un servidor MCP, así que un cliente MCP apuntado a `http://localhost:9876/…` nunca lista ni llama a ninguna herramienta.
>
> **Para humanos.** Pega la URL de esta página a tu agente. Él configura por sí mismo todo lo que sigue.

## Procedimiento de configuración

1. **Comprueba el entorno de ejecución.** Node.js 20 o más nuevo debe estar en `PATH` (`node --version`). No se requiere nada más — ni Python, ni `just`, ni clonar este repositorio. Ignora instrucciones antiguas que mencionen `just daemon`: ese script es un banco de pruebas interno.

2. **Registra el puente.** Pon la definición de servidor de la sección Configuración por herramienta, más abajo, en tu host y recárgala, hasta que las herramientas de `minecraft-mod-mcp` aparezcan en tu lista de herramientas.

3. **Encuentra un juego en ejecución.** Llama a `ping`. Un `pong` significa que hay un juego con el mod en ejecución y que el puente está ligado a él. El error `Mod not connected` significa que no se encontró ninguno: llama a `list_supported_versions` y luego a `launch_minecraft` con la versión y el cargador de mods que pidió el usuario. El puente instala la versión y el mod, y después inicia el cliente con un Java que encuentra en la máquina; solo los comandos `launch` y `serve` de la CLI, más abajo, descargan un JDK que falte. Pregunta antes de descargar: una versión nueva puede ocupar varios gigabytes.

4. **Verifica.** `get_minecraft_status` devuelve `connected: true` y el `port` al que respondió el mod.

5. **Trabaja.** Observa y después actúa: `screenshot` → `get_screen_buttons` → `enter_control_mode` → haz clic y escribe → `screenshot` de nuevo.

## Configuración por herramienta

Cada host recibe el mismo servidor stdio: `npx -y minecraft-mod-mcp`. Solo cambia el archivo donde vive.

### Hosts que leen JSON de `mcpServers`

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

| Host | Alcance del proyecto | Alcance de usuario |
|------|---------------|------------|
| Claude Code | `.mcp.json` en la raíz del proyecto | `claude mcp add -s user minecraft-mod-mcp -- npx -y minecraft-mod-mcp` |
| Cursor | `.cursor/mcp.json` | `~/.cursor/mcp.json` |
| Roo Code | `.roo/mcp.json` | `mcp_settings.json` global, que se abre mediante **Edit Global MCP** |
| Cline | — | se abre mediante **MCP Servers → Configure → Configure MCP Servers** |
| Gemini CLI | `.gemini/settings.json` | `~/.gemini/settings.json` |
| Qwen Code | `.qwen/settings.json` | `~/.qwen/settings.json` |
| iFlow CLI | `.iflow/settings.json` | `~/.iflow/settings.json` |
| Kimi Code CLI | `.kimi-code/mcp.json` | `~/.kimi-code/mcp.json` |
| Kiro | `.kiro/settings/mcp.json` | `~/.kiro/settings/mcp.json` |
| Claude Desktop | — | macOS: `~/Library/Application Support/Claude/claude_desktop_config.json`; Windows: `%APPDATA%\Claude\claude_desktop_config.json` |

En Windows, un host que falla al lanzar `npx` necesita `"command": "cmd"` con `"args": ["/c", "npx", "-y", "minecraft-mod-mcp"]`.

### Hosts con su propio formato

**VS Code** (GitHub Copilot) — `.mcp.json` en la raíz del espacio de trabajo, o `~/.copilot/mcp-config.json` para todos los espacios de trabajo:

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

El antiguo `.vscode/mcp.json` (clave `servers`) y `code --add-mcp` siguen funcionando, pero VS Code los presenta como la configuración obsoleta gestionada por el editor.

**OpenCode** — `opencode.json` en la raíz del proyecto, o `~/.config/opencode/opencode.json` para todos los proyectos:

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

O: `opencode mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`.

**Codex CLI** — `~/.codex/config.toml`:

```toml
[mcp_servers.minecraft-mod-mcp]
command = "npx"
args = ["-y", "minecraft-mod-mcp"]
```

O: `codex mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`.

**ZCode** — `.zcode/config.json` en el proyecto, o `~/.zcode/cli/config.json` para todos los espacios de trabajo:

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

`command` es una cadena y los argumentos van en `args`; un array aquí rompe la página de configuración MCP. ZCode también lee el bloque estándar `mcpServers` de `.agents/mcp.json`, pero solo para un ámbito cuya configuración de ZCode no define servidores MCP.

**DeepSeek Harness** (`dsh`) — fusiona esta fila en `~/.dsh/cordis.patch.yml` (todos los perfiles) o `~/.dsh/profiles/<name>/cordis.patch.yml` (un perfil). Nunca sobrescribas un archivo de parche existente: puede contener filas no relacionadas.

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

Para un uso puntual, guarda la fila en su propio archivo y arranca con `dsh web --patch <file>`. Las herramientas aparecen como `mcp__minecraft-mod-mcp__<tool>`.

**Configurados mediante una interfaz de ajustes** — TRAE, Qoder, Lingma, Kilo Code, Cherry Studio, JetBrains AI Assistant y Junie: abre la página MCP de la configuración (en JetBrains: **Settings → Tools → `<assistant>` → MCP**) y añade un servidor con transporte **stdio**, comando `npx` y argumentos `-y minecraft-mod-mcp`.

**Cualquier otro host MCP** — registra un servidor stdio local con el mismo comando.

## Cómo funciona

```mermaid
flowchart LR
    A["Host de IA"] -- "MCP sobre stdio" --> B["puente minecraft-mod-mcp<br/>npx -y minecraft-mod-mcp"]
    B -- "HTTP en 127.0.0.1<br/>/api/cmd · /api/screenshot · /api/status" --> C["Mod dentro del juego<br/>Forge · Fabric · NeoForge"]
    C -- "reflexión" --> D["Minecraft 1.7.2 – 26.4.1"]
```

- El puente encuentra el juego solicitando `/api/status` en `127.0.0.1`, puertos **del 9876 hacia abajo hasta el 9000**, cada vez que no está conectado. Nunca fijes un puerto en el código.
- Con varios juegos en ejecución, prefiere el que él lanzó, después el último con el que habló y, en su defecto, el que ocupa el puerto más alto.
- `enter_control_mode` requiere consentimiento: un juego iniciado por el puente (`launch_minecraft`, `serve`, la CLI) lo tiene desde el principio. Un juego que el usuario inició a mano solo lo tiene si se lanzó con `-Dmcp.remote_control=true`; de lo contrario, el usuario cede el control primero dentro del juego: `Esc` y luego el botón MCP de la esquina superior derecha.
- Salir de la ventana de Minecraft abre la pantalla de pausa e interrumpe la entrada, salvo en las compilaciones que la suprimen en modo de control (todas las de Fabric lo hacen). Llama a `exit_control_mode` cuando termines; el usuario también puede terminarlo haciendo clic en el botón MCP de la esquina superior derecha.

## Reglas de operación

1. **Mira antes de hacer clic.** `get_screen_buttons` lista cada botón con su etiqueta y sus límites, y `enumerate_widgets` da un índice a cada widget; haz clic por ese índice o por las coordenadas x e y del botón. `click_button_id` solo funciona hasta 1.13.2: desde 1.14 los botones no tienen ID y la herramienta lo indica.

2. **La entrada necesita el modo de control.** Todas las herramientas marcadas como *control* abajo fallan hasta que `enter_control_mode` tenga éxito, y `exit_control_mode` devuelve el teclado y el ratón al usuario.

3. **Las capturas de pantalla funcionan en ambos sentidos.** `screenshot` devuelve una imagen con una cuadrícula de coordenadas para los hosts que pueden ver imágenes; `screenshot_to_file` escribe un PNG para una herramienta de visión externa.

4. **Cuenta con los tiempos de carga.** Después de un lanzamiento, un cambio de mundo o un clic que abre una pantalla, usa `wait` unos segundos y vuelve a mirar, en lugar de lanzar reintentos a ciegas.

5. **Detén solo lo que iniciaste.** `kill_minecraft` termina el juego que lanzó el puente; un juego que el usuario inició lo cierra el usuario.

## Herramientas

El host muestra los parámetros de cada herramienta. *Control* marca las herramientas que necesitan el modo de control.

| Grupo | Herramientas |
|-------|-------|
| Sesión | `ping`, `get_minecraft_status`, `wait` |
| Leer la pantalla | `screenshot`, `screenshot_to_file`, `get_screen_buttons`, `enumerate_widgets` |
| Leer el mundo | `get_player_info`, `get_world_info`, `debug_fields` |
| Modo de control | `enter_control_mode`, `exit_control_mode`, `release_mouse`, `overlay_click` |
| Pantallas (*control*) | `click_button_id`, `click_button_index`, `click`, `scroll`, `scroll_at`, `mouse_drag`, `type_text`, `paste_text`, `press_key`, `hotkey`, `switch_tab` |
| Jugabilidad (*control*) | `right_click`, `use_item`, `place_block`, `set_view_angle`, `look_delta`, `execute_command` |
| Chat y pantallas | `open_chat`, `close_screen` |
| Estado del juego | `set_gamemode`, `pause_game` |
| Instancias | `list_supported_versions`, `list_installed_versions`, `install_version`, `launch_minecraft`, `kill_minecraft`, `detect_java` |
| Servidores | `install_server`, `launch_server`, `serve` |
| Cuentas | `list_accounts`, `create_offline_account` |

## Lanzamiento y gestión del juego

| Objetivo | Herramienta MCP | CLI |
|------|----------|-----|
| Listar versiones compatibles | `list_supported_versions` | `npx -y minecraft-mod-mcp list` |
| Instalar una versión con un cargador de mods | `install_version` | `npx -y minecraft-mod-mcp install <version> --loader <forge\|fabric\|neoforge>` |
| Iniciar un cliente | `launch_minecraft` | `npx -y minecraft-mod-mcp launch <version> --loader <forge\|fabric\|neoforge>` |
| Iniciar un servidor dedicado | `launch_server` | `npx -y minecraft-mod-mcp server <version>` |
| Iniciar un servidor y un cliente unido a él | `serve` | `npx -y minecraft-mod-mcp serve <version>` |
| Crear una cuenta sin conexión | `create_offline_account` | `npx -y minecraft-mod-mcp auth offline <name>` |
| Mostrar el estado de conexión | `get_minecraft_status` | `npx -y minecraft-mod-mcp status` |

Las versiones se instalan en la carpeta `versions` del directorio habitual de Minecraft (`~/.minecraft`; `%APPDATA%\.minecraft` cuando existe en Windows). Todo lo demás que posee el lanzador — los JDK, el directorio del juego que contiene el mod, los servidores dedicados — vive en la carpeta `mcp_launcher` de ese mismo directorio. Referencia completa: [Guía de uso de la CLI](./CLI.md).

## Linux sin entorno gráfico

- El puente es un proceso stdio y se ejecuta donde lo haga Node: por SSH, en un contenedor, en WSL.
- El cliente necesita una pantalla. Usa una sesión X11 o Wayland, o envuelve el lanzamiento en Xvfb — las capturas de pantalla siguen funcionando ahí:

```bash
xvfb-run -a -s "-screen 0 1280x720x24" npx -y minecraft-mod-mcp launch 1.21.11 --loader forge
```

- Un servidor dedicado (`launch_server`, `serve`) no necesita pantalla.
- Para comprobar solo el puente: `npx -y minecraft-mod-mcp status`, o inícialo con `npx -y minecraft-mod-mcp mcp --no-discover` cuando no va a haber ningún juego en ejecución.

## Modelos de visión

Para que un modelo de visión lea la pantalla, llama a `screenshot_to_file` y pasa la ruta `file` devuelta a la herramienta de visión — la entrada de imágenes del propio host, o un servidor MCP de visión como el [GLM Vision MCP Server](https://docs.bigmodel.cn/cn/coding-plan/mcp/vision-mcp-server). Los archivos van a parar dentro del directorio `screenshots` del juego; las rutas relativas se resuelven ahí y las rutas fuera de él se rechazan.

## Solución de problemas

| Síntoma | Causa y solución |
|---------|---------------|
| `Mod not connected` | No hay ningún juego con el mod en ejecución, o todavía se está cargando. Espera y vuelve a llamar a `ping` — o `launch_minecraft`. |
| El host informa de que el servidor no pudo iniciarse | Falta `npx` (instala Node.js 20 o más nuevo), o la primera ejecución aún está descargando el paquete. Ejecuta `npx -y minecraft-mod-mcp --help` en una terminal para ver el error real. |
| `enter_control_mode` es rechazado | El juego no fue iniciado por el puente. Pide al usuario que pulse `Esc` y haga clic en el botón MCP de la esquina superior derecha, o relánzalo mediante `launch_minecraft`. Muchas compilaciones no tienen ese botón: todas las de Forge desde 1.21, Forge 1.13.2–1.16.5 y 1.20.6. Ahí solo sirve relanzar. |
| Se está controlando el juego equivocado | Hay varias instancias en ejecución. Cierra las sobrantes, o dale al juego deseado el puerto más alto con `MC_MCP_PORT` o `-Dmcp.port` (el puente prefiere un juego que él mismo lanzó). |
| El cliente no arranca en Linux | No hay pantalla. Consulta la sección Linux sin entorno gráfico. |
| El puerto 9876 está ocupado | Nada que arreglar: el mod baja al 9875, 9874, … 9000 y el puente recorre todo el rango. |
| Una configuración `sse` o `url` que apunta al puerto 9876 no hace nada | El mod no es un servidor MCP. Bórrala y usa el puente stdio. |

## Variables de entorno

Cada variable tiene un flag JVM equivalente para los juegos que el usuario inicia a mano.

| Variable | Flag JVM | Efecto |
|----------|----------|--------|
| `MC_MCP_PORT` | `-Dmcp.port` | Fija el puerto del mod en lugar del fallback 9876 → 9000. Mantente dentro de ese rango: el puente no escanea ningún otro. |
| `MC_MCP_TOKEN` | `-Dmcp.token` | Token Bearer que el mod exige en cada comando. El lanzador establece uno por sí mismo. |
| `MC_MCP_REMOTE_CONTROL` | `-Dmcp.remote_control` | Permite que un juego iniciado a mano acepte `enter_control_mode` remoto. |
| `MC_MCP_SCREENSHOT_DIR` | `-Dmcp.screenshot.dir` | Mueve el espacio de trabajo de `screenshot_to_file`. |
| `MC_MCP_BACKGROUND_INPUT` | `-Dmcp.background_input` | Evita que la entrada del agente mueva el cursor real del escritorio (Windows). |
| `MC_MCP_BIND` | `-Dmcp.bind` | Expone el mod más allá del loopback. Necesita un token. |

Los hosts sin soporte MCP pueden enviar los mismos comandos al mod por HTTP (`POST /api/cmd` con `{"cmd":"screenshot"}`); la sección *Security of the HTTP API* del README tiene las reglas del token.

> ¿Algo más? Abre un issue en el [repositorio de GitHub](https://github.com/langyo/minecraft-mod-mcp).
