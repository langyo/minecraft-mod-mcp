# Contributing to Minecraft Mod MCP

Thanks for your interest in contributing! This guide covers the development setup.

> **Just want to use the mod?** See the [README](README.md) for installation and AI connection instructions.

## Development Setup

### Prerequisites

- JDK 21 (Corretto recommended)
- Python 3.11+
- Node.js 20+

### Build

```bash
# Build everything (mods + MCP bridge)
just full
```

### Run

```bash
# Start the MCP daemon
just daemon

# Launch Minecraft with the mod for a specific version
just launch 1.21.7 forge

# Run an end-to-end smoke test
just smoke 1.21.7
```

## Project Structure

```
minecraft-mcp/
├── packages/
│   ├── common/                  # Shared Java library (HTTP server, reflection, input injection)
│   │   └── src/main/java/xyz/langyo/minecraft/mcp/common/
│   ├── mods/<version>/          # Per-version mod entry points (1.7.2 – 26.4.1)
│   └── minecraft-mod-mcp/       # TypeScript MCP bridge (npm package)
│       └── src/                 # MCP server, port discovery, transport handlers
├── scripts/                     # Python build/test/launch scripts
├── docs/
│   ├── guides/                  # User documentation, one directory per language (8 languages);
│   │                            # also the source tree of the Lagrange docs site
│   └── research/                # Technical research per version/loader
└── tests/                       # Test metadata and reference screenshots
```

### Documentation site

`docs/guides` is rendered into a multilingual static site by [Lagrange](https://github.com/celestia-island/lagrange). Four conventions keep that build green:

- Every subdirectory of `docs/guides` is one language book, and its name must be spelled exactly as in `[languages] order` of `docs/guides/lagrange.toml` — use the standard codes (`en`, `zh-Hans`, `zh-Hant`, `ja`, `ko`, `fr`, `es`, `ru`), never abbreviations such as `zhs`/`zht`. A directory missing from the list is dropped from the build.
- Each language carries a `SUMMARY.md` that drives the sidebar.
- Shared assets live at the docs root (`docs/guides/logo.webp`, `screenshot.webp`) and are referenced from a language page as `../<file>`; files outside the tree (the root README, licenses) are linked by absolute URL, because they are not pages of the site.
- Headings are rendered without an `id`, so a link to a section of the same page works on GitHub but is dead on the site. Refer to the section by name instead; where the link has to stay, precede the target heading with an anchor line such as `<a id="getting-started"></a>`. The site check refuses an in-page link without a target.

The eight guides must stay in step: the same sections in the same order, with code blocks, tool names and commands copied verbatim. To preview the site locally (Node.js ≥ 22.18, pnpm, Rust and Python 3.11 or newer are required — the engine runs its build scripts as TypeScript, and the check reads `lagrange.toml` with the standard library):

```bash
git clone --depth 1 --branch v0.3.44 https://github.com/celestia-island/lagrange.git ../lagrange
pnpm --dir ../lagrange/packages/webui install --no-frozen-lockfile
pnpm --dir ../lagrange/packages/webui build:docs:all
LAGRANGE_WEBUI_DIR="$PWD/../lagrange/packages/webui" cargo run --release --manifest-path ../lagrange/Cargo.toml -- build --src docs/guides --out _site
python scripts/check_docs_site.py _site
```

## How It Works

1. The Java mod runs an HTTP server on port 9876 inside Minecraft
2. Java reflection handles cross-version compatibility (same code works for 1.7.2 through 26.4.1)
3. The TypeScript MCP bridge discovers the mod on localhost and exposes MCP tools
4. AI tools connect to the MCP bridge over stdio

## Testing

```bash
# Smoke test a specific version
just smoke 1.21.7

# TypeScript unit tests
cd packages/minecraft-mod-mcp && npm test

# Check the common mod code offline, against stand-ins for the game classes
python scripts/test_common_offline.py
```

`python scripts/test_common_offline.py` compiles `packages/common` and runs
`scripts/offline_common/OfflineCheck.java` against it. The stand-ins there
carry the field and method names of the official mappings, of the Forge SRG
names and of a production Fabric game, so that a name the common code looks
a game up by is checked without a game. CI runs it in `Build Common`. It
needs the Gson jar from the Gradle cache, which a build of the common module
puts there.

### CI build scope

Pull requests only build the mod modules they touch (`scripts/select_mods.py`).
Changes to shared inputs (`packages/common/`, `gradle/`, `scripts/modgen/`, the
CI workflow, ...) and every push to `master` build all modules.

Each lane builds its modules with `scripts/build_mods.ps1`. A module whose
build fails is built once more; the runner failures seen so far (a dependency
that did not resolve, a Gradle configuration step, the Minecraft mavenizer)
went away on the second attempt. The output of every failed attempt is kept
in the `build-errors` artifact of the lane, also when the second attempt
passed. `python scripts/test_build_mods.py` checks the script against fake
modules; CI runs it before the lanes start.

## Release Process

1. Update version in `packages/minecraft-mod-mcp/package.json`
2. Run `just full` to build all artifacts
3. Tag and push: `git tag vX.Y.Z && git push --tags`
4. GitHub Actions publishes the npm package and GitHub Release

## Commit Conventions

All commit subjects and PR titles follow one format:

```
<gitmoji> <Capitalized English one-sentence summary ending with a period.>
```

- **Gitmoji** — from the [gitmoji.dev](https://gitmoji.dev) canonical set (e.g. `✨` new feature, `🐛` bugfix, `📝` docs, `🔧` config, `👷` CI), followed by exactly one space
- **Summary** — one plain English sentence: capitalized, ends with exactly one `.`, no CJK, **no conventional-commit prefix** (`feat:`, `fix:`, …), **no `Topic phrase:` colon-prefix shape**, **no version number**, **no filler**; detailed context belongs in the commit body
- **PR titles follow the same rule** — PRs are squash-merged into `master`, so the PR title becomes the permanent commit subject
- `Revert "..."` subjects (from `git revert`) are exempt; squash suffixes ` (#123)` are allowed but count toward the 100-character limit, so keep PR titles to 93 characters — the PR lint checks the title with its suffix

Examples:

```
✨ AI-generated mod code can now control the game via MCP tools.
🐛 Fix crash when switching dimensions on Forge 1.21.7.
📝 Restructure documentation for modder-first experience.
```

Development commits on feature branches may still use a conventional-commit prefix for internal clarity (`feat:`, `fix:`, `docs:`, etc.) — they are squashed away at merge time anyway; the gitmoji format is preferred everywhere.

Check before pushing:

```bash
just lint-commits   # validates origin/master..HEAD
python scripts/commit_lint.py --subject "<PR title>" --pr-number 123   # a PR title as the squash merge lands it
```

CI enforces the same rules on every PR title and on every new commit pushed to `master`, merge-commit subjects included — master is squash-merge only (see `scripts/commit_lint.py`). AI coding agents must additionally follow [AGENTS.md](AGENTS.md).

---

## Issues & Pull Requests

### Reporting Bugs

Use the [Bug Report](https://github.com/langyo/minecraft-mod-mcp/issues/new?template=bug_report.md) template. Include:

- Minecraft version, modloader, and mod version
- Clear steps to reproduce
- Expected vs. actual behavior
- Relevant logs or screenshots

### Suggesting Features

Use the [Feature Request](https://github.com/langyo/minecraft-mod-mcp/issues/new?template=feature_request.md) template. Describe the problem first, then your proposed solution.

### Pull Requests

1. Create a feature branch from `master` (`feat/<name>` / `fix/<name>` / `chore/<name>`)
2. Make your changes, following existing code style
3. Ensure `just full` builds successfully
4. Run `just smoke <version>` on at least one Minecraft version
5. Open a PR against `master` using the [PR template](https://github.com/langyo/minecraft-mod-mcp/blob/master/.github/PULL_REQUEST_TEMPLATE.md), with the title in the commit format above
6. Once checks pass, the PR is **squash-merged** into `master` and the branch deleted

PRs target `master` and are squash-merged, keeping its history linear — one reviewed, gitmoji-formatted commit per change. The `master` branch is protected by the `protect-master` repository ruleset: PRs are required (0 approvals — self-merge is fine), the required checks (`lint` plus `Build Common` and the four `Build (JDK …)` matrix jobs) must pass on a branch that is up to date with `master` (`gh pr update-branch <n>` if `master` moved), and force-pushes/deletions are blocked for everyone. Merged head branches are deleted automatically.

> **Since 2026-09-03** all changes land through squash-merged PRs into `master`, including maintainer and agent changes. The former `dev` integration branch is retired (its history lives on in `master`, which was fast-forwarded to the final `dev` tip before deletion).

### Code Style

- **Java**: Follow standard conventions, use reflection utilities from `common/` for cross-version compatibility
- **TypeScript**: Run `npm run lint` in `packages/minecraft-mod-mcp/`
- **Python**: Follow PEP 8
- No commented-out code; no secret/credential in commits

Please check existing issues and PRs before opening a new one to avoid duplicates.
