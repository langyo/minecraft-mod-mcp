# Guide d'intégration des outils d'IA

**[English](../en/AI-TOOLS.md)** &bull; **[简体中文](../zh-Hans/AI-TOOLS.md)** &bull; **[繁體中文](../zh-Hant/AI-TOOLS.md)** &bull; **[日本語](../ja/AI-TOOLS.md)** &bull; **[한국어](../ko/AI-TOOLS.md)** &bull; **Français** &bull; **[Español](../es/AI-TOOLS.md)** &bull; **[Русский](../ru/AI-TOOLS.md)**

> **Pour les agents IA.** Lorsqu'on vous demande de vous connecter à Minecraft, suivez la procédure de configuration ci-dessous dans l'ordre. Une règle n'est pas négociable : on accède au jeu par le **pont stdio `minecraft-mod-mcp`**, démarré avec `npx -y minecraft-mod-mcp`. Le mod en jeu parle HTTP simple ; ce n'est pas un serveur MCP, donc un client MCP pointé sur `http://localhost:9876/…` ne liste ni n'appelle jamais un outil.
>
> **Pour les humains.** Collez l'URL de cette page à votre agent. Il configure tout ce qui suit par lui-même.

## Procédure de configuration

1. **Vérifiez le runtime.** Node.js 20 ou plus récent doit être présent dans le `PATH` (`node --version`). Rien d'autre n'est requis — pas de Python, pas de `just`, pas de clone de ce dépôt. Ignorez les anciennes instructions qui mentionnent `just daemon` : ce script est un harnais de test interne.

2. **Enregistrez le pont.** Placez dans votre hôte la définition de serveur de la section Configuration par outil, ci-dessous, et rechargez-le, jusqu'à ce que les outils `minecraft-mod-mcp` apparaissent dans votre liste d'outils.

3. **Trouvez un jeu en cours d'exécution.** Appelez `ping`. Un `pong` signifie qu'un jeu avec le mod tourne et que le pont s'y est lié. L'erreur `Mod not connected` signifie qu'aucun jeu n'a été trouvé : appelez `list_supported_versions`, puis `launch_minecraft` avec la version et le chargeur de mods demandés par l'utilisateur. Le pont installe la version et le mod, puis démarre le client avec un Java trouvé sur la machine ; seules les commandes `launch` et `serve` de la CLI, plus bas, téléchargent un JDK manquant. Demandez avant de télécharger : une nouvelle version peut peser plusieurs gigaoctets.

4. **Vérifiez.** `get_minecraft_status` renvoie `connected: true` et le `port` sur lequel le mod a répondu.

5. **Travaillez.** Observez, puis agissez : `screenshot` → `get_screen_buttons` → `enter_control_mode` → cliquer et taper → `screenshot` à nouveau.

## Configuration par outil

Chaque hôte reçoit le même serveur stdio : `npx -y minecraft-mod-mcp`. Seul le fichier qui l'héberge change.

### Hôtes qui lisent un JSON `mcpServers`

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

| Hôte | Portée projet | Portée utilisateur |
|------|---------------|------------|
| Claude Code | `.mcp.json` à la racine du projet | `claude mcp add -s user minecraft-mod-mcp -- npx -y minecraft-mod-mcp` |
| Cursor | `.cursor/mcp.json` | `~/.cursor/mcp.json` |
| Roo Code | `.roo/mcp.json` | `mcp_settings.json` global, ouvert via **Edit Global MCP** |
| Cline | — | ouvert via **MCP Servers → Configure → Configure MCP Servers** |
| Gemini CLI | `.gemini/settings.json` | `~/.gemini/settings.json` |
| Qwen Code | `.qwen/settings.json` | `~/.qwen/settings.json` |
| iFlow CLI | `.iflow/settings.json` | `~/.iflow/settings.json` |
| Kimi Code CLI | `.kimi-code/mcp.json` | `~/.kimi-code/mcp.json` |
| Kiro | `.kiro/settings/mcp.json` | `~/.kiro/settings/mcp.json` |
| Claude Desktop | — | macOS : `~/Library/Application Support/Claude/claude_desktop_config.json` ; Windows : `%APPDATA%\Claude\claude_desktop_config.json` |

Sous Windows, un hôte qui n'arrive pas à lancer `npx` a besoin de `"command": "cmd"` avec `"args": ["/c", "npx", "-y", "minecraft-mod-mcp"]`.

### Hôtes avec leur propre format

**VS Code** (GitHub Copilot) — `.mcp.json` à la racine de l'espace de travail, ou `~/.copilot/mcp-config.json` pour tous les espaces de travail :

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

L'ancien `.vscode/mcp.json` (clé `servers`) et `code --add-mcp` fonctionnent toujours, mais VS Code les présente comme la configuration obsolète gérée par l'éditeur.

**OpenCode** — `opencode.json` à la racine du projet, ou `~/.config/opencode/opencode.json` pour tous les projets :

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

Ou : `opencode mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`.

**Codex CLI** — `~/.codex/config.toml` :

```toml
[mcp_servers.minecraft-mod-mcp]
command = "npx"
args = ["-y", "minecraft-mod-mcp"]
```

Ou : `codex mcp add minecraft-mod-mcp -- npx -y minecraft-mod-mcp`.

**ZCode** — `.zcode/config.json` dans le projet, ou `~/.zcode/cli/config.json` pour tous les espaces de travail :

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

`command` est une chaîne et les arguments vont dans `args` ; un tableau ici casse la page de configuration MCP. ZCode lit aussi le bloc standard `mcpServers` de `.agents/mcp.json`, mais uniquement pour une portée dont la configuration ZCode ne définit aucun serveur MCP.

**DeepSeek Harness** (`dsh`) — fusionnez cette ligne dans `~/.dsh/cordis.patch.yml` (tous les profils) ou `~/.dsh/profiles/<name>/cordis.patch.yml` (un seul profil). N'écrasez jamais un fichier de patch existant : il peut contenir des lignes sans rapport.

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

Pour un usage ponctuel, gardez la ligne dans son propre fichier et démarrez avec `dsh web --patch <file>`. Les outils apparaissent sous la forme `mcp__minecraft-mod-mcp__<tool>`.

**Configurés via une interface de paramétrage** — TRAE, Qoder, Lingma, Kilo Code, Cherry Studio, JetBrains AI Assistant et Junie : ouvrez la page MCP des paramètres (dans JetBrains : **Settings → Tools → `<assistant>` → MCP**) et ajoutez un serveur avec le transport **stdio**, la commande `npx` et les arguments `-y minecraft-mod-mcp`.

**Tout autre hôte MCP** — enregistrez un serveur stdio local avec la même commande.

## Fonctionnement

```mermaid
flowchart LR
    A["Hôte IA"] -- "MCP sur stdio" --> B["Pont minecraft-mod-mcp<br/>npx -y minecraft-mod-mcp"]
    B -- "HTTP sur 127.0.0.1<br/>/api/cmd · /api/screenshot · /api/status" --> C["Mod en jeu<br/>Forge · Fabric · NeoForge"]
    C -- "réflexion" --> D["Minecraft 1.7.2 – 26.4.1"]
```

- Le pont trouve le jeu en interrogeant `/api/status` sur `127.0.0.1`, en descendant les ports **de 9876 à 9000**, chaque fois qu'il n'est pas connecté. Ne codez jamais un port en dur.
- Lorsque plusieurs jeux tournent, il préfère celui qu'il a lancé, puis celui auquel il a parlé en dernier, sinon celui qui occupe le port le plus haut.
- `enter_control_mode` exige un accord : un jeu démarré par le pont (`launch_minecraft`, `serve`, la CLI) l'a d'emblée. Un jeu démarré à la main par l'utilisateur ne l'a que s'il est lancé avec `-Dmcp.remote_control=true` ; sinon l'utilisateur doit d'abord donner le contrôle en jeu : `Esc`, puis le bouton MCP en haut à droite.
- Quitter la fenêtre Minecraft ouvre le menu de pause et interrompt la saisie, sauf sur les builds qui le suppriment en mode de contrôle (tous les builds Fabric le font). Appelez `exit_control_mode` quand vous avez terminé ; l'utilisateur peut aussi y mettre fin en cliquant sur le bouton MCP en haut à droite.

## Règles d'utilisation

1. **Regardez avant de cliquer.** `get_screen_buttons` liste chaque bouton avec son libellé et ses dimensions, et `enumerate_widgets` donne un index à chaque widget ; cliquez par cet index ou par les x et y du bouton. `click_button_id` ne fonctionne que jusqu'en 1.13.2 : depuis la 1.14, les boutons n'ont pas d'ID et l'outil le dit.

2. **La saisie exige le mode de contrôle.** Chaque outil marqué *contrôle* ci-dessous échoue tant que `enter_control_mode` n'a pas réussi, et `exit_control_mode` rend le clavier et la souris à l'utilisateur.

3. **Les captures d'écran vont dans les deux sens.** `screenshot` renvoie une image avec une grille de coordonnées pour les hôtes capables d'afficher des images ; `screenshot_to_file` écrit un PNG pour un outil de vision externe.

4. **Tenez compte du chargement.** Après un lancement, un changement de monde ou un clic qui ouvre un écran, faites un `wait` de quelques secondes et regardez à nouveau au lieu d'enchaîner des tentatives à l'aveugle.

5. **N'arrêtez que ce que vous avez démarré.** `kill_minecraft` termine le jeu lancé par le pont ; c'est à l'utilisateur de fermer un jeu qu'il a démarré.

## Outils

L'hôte affiche les paramètres de chaque outil. *Contrôle* marque les outils qui exigent le mode de contrôle.

| Groupe | Outils |
|-------|-------|
| Session | `ping`, `get_minecraft_status`, `wait` |
| Lire l'écran | `screenshot`, `screenshot_to_file`, `get_screen_buttons`, `enumerate_widgets` |
| Lire le monde | `get_player_info`, `get_world_info`, `debug_fields` |
| Mode de contrôle | `enter_control_mode`, `exit_control_mode`, `release_mouse`, `overlay_click` |
| Écrans (*contrôle*) | `click_button_id`, `click_button_index`, `click`, `scroll`, `scroll_at`, `mouse_drag`, `type_text`, `paste_text`, `press_key`, `hotkey`, `switch_tab` |
| Gameplay (*contrôle*) | `right_click`, `use_item`, `place_block`, `set_view_angle`, `look_delta`, `execute_command` |
| Chat et écrans | `open_chat`, `close_screen` |
| État du jeu | `set_gamemode`, `pause_game` |
| Instances | `list_supported_versions`, `list_installed_versions`, `install_version`, `launch_minecraft`, `kill_minecraft`, `detect_java` |
| Serveurs | `install_server`, `launch_server`, `serve` |
| Comptes | `list_accounts`, `create_offline_account` |

## Lancement et gestion du jeu

| Objectif | Outil MCP | CLI |
|------|----------|-----|
| Lister les versions prises en charge | `list_supported_versions` | `npx -y minecraft-mod-mcp list` |
| Installer une version avec un chargeur de mods | `install_version` | `npx -y minecraft-mod-mcp install <version> --loader <forge\|fabric\|neoforge>` |
| Démarrer un client | `launch_minecraft` | `npx -y minecraft-mod-mcp launch <version> --loader <forge\|fabric\|neoforge>` |
| Démarrer un serveur dédié | `launch_server` | `npx -y minecraft-mod-mcp server <version>` |
| Démarrer un serveur et un client qui le rejoint | `serve` | `npx -y minecraft-mod-mcp serve <version>` |
| Créer un compte hors ligne | `create_offline_account` | `npx -y minecraft-mod-mcp auth offline <name>` |
| Afficher l'état de la connexion | `get_minecraft_status` | `npx -y minecraft-mod-mcp status` |

Les versions s'installent dans le dossier `versions` du répertoire Minecraft habituel (`~/.minecraft` ; `%APPDATA%\.minecraft` lorsqu'il existe sous Windows). Tout le reste qui appartient au lanceur — les JDK, le répertoire du jeu qui contient le mod, les serveurs dédiés — vit dans le dossier `mcp_launcher` de ce même répertoire. Référence complète : [Guide d'utilisation de la CLI](./CLI.md).

## Linux sans écran

- Le pont est un processus stdio et s'exécute partout où Node s'exécute : via SSH, dans un conteneur, dans WSL.
- Le client a besoin d'un écran. Utilisez une session X11 ou Wayland, ou enveloppez le lancement dans Xvfb — les captures d'écran continuent d'y fonctionner :

```bash
xvfb-run -a -s "-screen 0 1280x720x24" npx -y minecraft-mod-mcp launch 1.21.11 --loader forge
```

- Un serveur dédié (`launch_server`, `serve`) n'a besoin d'aucun écran.
- Pour vérifier le pont seul : `npx -y minecraft-mod-mcp status`, ou démarrez-le avec `npx -y minecraft-mod-mcp mcp --no-discover` quand aucun jeu ne sera lancé.

## Vision

Pour permettre à un modèle de vision de lire l'écran, appelez `screenshot_to_file` et transmettez le chemin `file` renvoyé à l'outil de vision — l'entrée d'images native de l'hôte, ou un serveur MCP de vision comme le [GLM Vision MCP Server](https://docs.bigmodel.cn/cn/coding-plan/mcp/vision-mcp-server). Les fichiers atterrissent dans le répertoire `screenshots` du jeu ; les chemins relatifs s'y résolvent et les chemins extérieurs sont refusés.

## Dépannage

| Symptôme | Cause et correction |
|---------|---------------|
| `Mod not connected` | Aucun jeu avec le mod ne tourne, ou il est encore en cours de chargement. Attendez, puis appelez à nouveau `ping` — ou `launch_minecraft`. |
| L'hôte signale que le serveur n'a pas démarré | `npx` est absent (installez Node.js 20 ou plus récent), ou la première exécution est encore en train de télécharger le paquet. Exécutez `npx -y minecraft-mod-mcp --help` dans un terminal pour voir la vraie erreur. |
| `enter_control_mode` est refusé | Le jeu n'a pas été démarré par le pont. Demandez à l'utilisateur d'appuyer sur `Esc` et de cliquer sur le bouton MCP en haut à droite, ou relancez via `launch_minecraft`. Beaucoup de builds n'ont pas ce bouton : tous les builds Forge à partir de 1.21, Forge 1.13.2–1.16.5 et 1.20.6. Là, seul le relancement fonctionne. |
| Le mauvais jeu est contrôlé | Plusieurs instances tournent. Fermez les instances en trop, ou donnez au jeu voulu le port le plus haut avec `MC_MCP_PORT` ou `-Dmcp.port` (le pont préfère un jeu qu'il a lancé lui-même). |
| Le client ne démarre pas sous Linux | Il n'y a pas d'écran. Voir la section Linux sans écran. |
| Le port 9876 est occupé | Rien à corriger : le mod descend à 9875, 9874, … 9000 et le pont balaye toute la plage. |
| Une configuration `sse` ou `url` pointant vers le port 9876 ne fait rien | Le mod n'est pas un serveur MCP. Supprimez-la et utilisez le pont stdio. |

## Variables d'environnement

Chacune a un drapeau JVM équivalent pour les jeux que l'utilisateur démarre à la main.

| Variable | Drapeau JVM | Effet |
|----------|----------|--------|
| `MC_MCP_PORT` | `-Dmcp.port` | Épingle le port du mod au lieu du repli 9876 → 9000. Restez dans cette plage : le pont ne scanne nulle part ailleurs. |
| `MC_MCP_TOKEN` | `-Dmcp.token` | Jeton bearer exigé par le mod sur chaque commande. Le lanceur en définit un lui-même. |
| `MC_MCP_REMOTE_CONTROL` | `-Dmcp.remote_control` | Permet à un jeu démarré à la main d'accepter un `enter_control_mode` distant. |
| `MC_MCP_SCREENSHOT_DIR` | `-Dmcp.screenshot.dir` | Déplace l'espace de travail de `screenshot_to_file`. |
| `MC_MCP_BACKGROUND_INPUT` | `-Dmcp.background_input` | Empêche la saisie de l'agent de déplacer le vrai curseur du bureau (Windows). |
| `MC_MCP_BIND` | `-Dmcp.bind` | Expose le mod au-delà de la boucle locale. Exige un jeton. |

Les hôtes sans prise en charge de MCP peuvent envoyer les mêmes commandes au mod en HTTP (`POST /api/cmd` avec `{"cmd":"screenshot"}`) ; la section *Security of the HTTP API* du README contient les règles relatives au jeton.

> Autre chose ? Ouvrez une issue sur le [dépôt GitHub](https://github.com/langyo/minecraft-mod-mcp).
