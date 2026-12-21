"""Single source of truth for ALL version/dependency mappings.

Every script imports from this module. No version strings hardcoded elsewhere.

FG Era Definitions:
  FG 2.1  → MC 1.8-1.8.9 → Gradle 2.14.1  → JDK 8  → buildscript + apply "net.minecraftforge.gradle.forge"
  FG 2.2  → MC 1.9-1.11  → Gradle 2.14.1  → JDK 8  → buildscript + apply "net.minecraftforge.gradle.forge"
  FG 2.3  → MC 1.12.x    → Gradle 4.10  → JDK 8  → buildscript + apply "net.minecraftforge.gradle.forge"
  FG 3.x  → MC 1.13-1.14 → Gradle 4.10  → JDK 8  → buildscript + apply "net.minecraftforge.gradle"
  FG 4.1  → MC 1.15-1.16 → Gradle 6.9   → JDK 8  → buildscript + apply "net.minecraftforge.gradle"
  FG 5.1  → MC 1.17-1.19 → Gradle 7.6   → JDK 17 → buildscript + apply "net.minecraftforge.gradle"
  FG 6.x  → MC 1.19.3-1.21.3 → Gradle 8.5 → JDK 17/21 → buildscript + apply "net.minecraftforge.gradle"
  FG 7.x  → MC 1.21.4+   → Gradle 9.3   → JDK 21/25 → buildscript + apply "net.minecraftforge.gradle"
    Note: MC 26.x requires JDK 25; override per-version in ALL_VERSIONS
"""

import os

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MODS_DIR = os.path.join(BASE_DIR, "packages", "mods")

# WebSocket bridge dependency declared by every mod build.gradle template
# (scripts/modgen/*.py). Swept 1.5.4 -> 1.6.0 on 2026-12-02: the 1.6.0 jar
# carries the same bytecode as 1.5.4 (Java 7 class files, one ignored
# module-info.class), so the JDK 8 legacy lanes are unaffected.
JAVA_WEBSOCKET_VERSION = "1.6.0"

# ============================================================
# FG ERA DEFINITIONS (structural, not per-version)
# ============================================================

FG_ERAS = {
    "fg12_gtnh": {
        "fg_version": "1.2.11",
        "gradle": "4.4.1",
        "plugin_id": "forge",
        "apply_method": "buildscript_gtnh",
        "java": 8,
        "min_mc": "1.7.2",
        "max_mc": "1.7.10",
        "extra_repo": "https://jitpack.io",
    },
    "fg21": {
        "fg_version": "2.1-SNAPSHOT",
        "gradle": "2.14.1",
        "plugin_id": "net.minecraftforge.gradle.forge",
        "apply_method": "buildscript",
        "java": 8,
        "min_mc": "1.8",
        "max_mc": "1.8.9",
    },
    "fg22": {
        "fg_version": "2.2-SNAPSHOT",
        "gradle": "2.14.1",
        "plugin_id": "net.minecraftforge.gradle.forge",
        "apply_method": "buildscript",
        "java": 8,
        "min_mc": "1.9",
        "max_mc": "1.11.2",
    },
    "fg23": {
        "fg_version": "2.3-SNAPSHOT",
        "gradle": "4.10.3",
        "plugin_id": "net.minecraftforge.gradle.forge",
        "apply_method": "buildscript",
        "java": 8,
        "min_mc": "1.12",
        "max_mc": "1.12.2",
    },
    "fg3": {
        "fg_version": "3.+",
        "gradle": "4.10.3",
        "plugin_id": "net.minecraftforge.gradle",
        "apply_method": "buildscript",
        "java": 8,
        "min_mc": "1.13.2",
        "max_mc": "1.14.4",
    },
    "fg41": {
        "fg_version": "[4.1,4.2)",
        "gradle": "6.9.4",
        "plugin_id": "net.minecraftforge.gradle",
        "apply_method": "buildscript",
        "java": 8,
        "min_mc": "1.15",
        "max_mc": "1.16.5",
    },
    "fg51": {
        "fg_version": "5.1.+",
        "gradle": "7.6.6",
        "plugin_id": "net.minecraftforge.gradle",
        "apply_method": "buildscript",
        "java": 17,
        "min_mc": "1.17.1",
        "max_mc": "1.19.2",
    },
    "fg6": {
        "fg_version": "[6.0,6.2)",
        "gradle": "8.5",
        "plugin_id": "net.minecraftforge.gradle",
        "apply_method": "buildscript",
        "java": 17,
        "min_mc": "1.19.3",
        "max_mc": "1.21.3",
    },
    "fg7": {
        "fg_version": "7.0.40",
        "gradle": "9.6.1",
        "plugin_id": "net.minecraftforge.gradle",
        "apply_method": "buildscript",
        "java": 21,
        "min_mc": "1.21.4",
        "max_mc": "99.99.99",
    },
}

# ============================================================
# PER-VERSION DATA
# ============================================================
# Each entry: mc_version → {forge, fg_era, java, mappings,
#                              neoforge?, mdg?, fabric_yarn?,
#                              forge_max?/neoforge_max?/fabric_max?}
#
# The loader pins are floor builds, not exact ones: the mod jar is compiled
# against the build a pin names, and the launcher runs that build when it is
# installed or, else, the newest installed build of the line at or above it —
# a line is compatible until proven otherwise, so nothing here needs to move
# when a loader ships another build of an existing line. The optional
# forge_max / neoforge_max / fabric_max markers exist for the day that
# assumption breaks: builds past the marker are not accepted and the launcher
# installs the floor build again. Bump the floor (and adapt the mod) instead
# once the newer line works; remove the marker with that change.

ALL_VERSIONS = {
    # 2026-10-23 fleet-wide Forge sweep (maintainer directive): every
    # line moved to its current recommended build — 1.20.1,
    # 1.20.4, 1.20.6, 1.21.1, 1.21.3, 1.21.4, 1.21.5, 1.21.8 and
    # 1.21.10; every other line was already at its recommended build.
    # Exceptions: 1.7.2 stays on 10.12.1.1109 — the whole 10.12.2.* line
    # (up to the promoted 10.12.2.1161) was never published to
    # maven.minecraftforge.net — and 1.12.2 stays on 14.23.5.2847 —
    # the newer 14.23.5.2859/2864 builds ship no -userdev.jar, which
    # ForgeGradle 2.3 needs to set up the dev environment.
    # 2026-10-24 legacy sweep: every stale Fabric yarn pin moved to its
    # current build, and the old NeoForge lines to their newest stable
    # (1.20.6→20.6.144, 1.21.1→21.1.264, 1.21.3→21.3.100, 1.21.4→21.4.161;
    # the 21.4 line went stable after the pin had frozen at its beta, and
    # 1.21.2's 21.2.1-beta stays — that line never left beta). 1.20.4's
    # neoforge pin was a dead 49.0.51 coordinate that never existed on
    # maven.neoforged.net (the CLI installer URL 404s on it); it now matches
    # the hand-tuned mod project at 20.4.251 / MDG 1.0.24 (line tail 20.4.253).
    # 2026-10-26 sweep: 1.21.1 moved to 21.1.265 (enchanted loot event
    # context backport, #3690) and 26.1.2 to 26.1.2.124 (.123 backports the
    # same loot event context, #3692; .124 backports the
    # AttachmentSyncHandler initial-sync check, #3671).
    # 2026-10-30 sweep: 26.1.2 moved to 26.1.2.125 (fixes the misaligned
    # fluid render overlay API patch, #3697).
    # 2026-11-03 sweep: 26.1.2 moved to 26.1.2.126 (creates a fresh damage
    # container when blocking a goat's attack, backport #3715).
    # 2026-11-14 sweep: 26.3 Forge moved to the recommended 66.1.8, the
    # 26.3 NeoForge line to 26.3.0.103 and 1.21.1 NeoForge to 21.1.266.
    # 2026-11-18 sweep: the 26.3 NeoForge line moved to 26.3.0.110, 26.2
    # to 26.2.0.95, 26.1.2 to 26.1.2.127 and 1.21.1 to 21.1.267.
    # 2026-11-19 sweep: the 26.3 NeoForge line moved to 26.3.0.113.
    # 2026-11-21 sweep: the 26.3 NeoForge line moved to 26.3.0.115 and
    # 26.1.2 to 26.1.2.128.
    # 2026-11-22 sweep: the 26.1.2 NeoForge line moved to 26.1.2.129.
    # 2026-11-25 sweep: the 26.1.2 NeoForge line moved to 26.1.2.130 and
    # the 26.3 NeoForge line to 26.3.0.117.
    # 2026-11-26 sweep: the 26.3 NeoForge line moved to 26.3.0.118.
    # 2026-11-27 sweep: the 1.21.1 NeoForge line moved to 21.1.268.
    # 2026-12-03 sweep: the 26.3 NeoForge line moved to 26.3.0.119.
    # 2026-12-05 sweep: no loader pin moved; the Gradle wrapper lines took
    # their newest same-line patches.
    # 2026-12-05 second sweep: the FG 2.1/2.2 Gradle pin moved to 2.14.1 and
    # get_fabric_loom was aligned with the checked-in projects (1.21.4-1.21.8
    # declare loom 1.5-SNAPSHOT, not 1.7).
    # 2026-12-09 sweep: the 26.2 Forge pin moved to the recommended 65.1.7
    # and the 26.3 Forge pin to the recommended 66.1.11.
    # 2026-12-11 sweep: MC 26.4 gained its Forge lane on 26.4-67.0.0 (the
    # first 26.4 build Forge published) and the 26.4 NeoForge pin moved from
    # 26.4.0.0-beta to 26.4.0.9-beta; a second sweep the same day moved it
    # on to 26.4.0.15-beta.
    # 2026-12-12 sweep: no loader pin moved — MC latest release still 26.4
    # (26.4.1-rc-1 pre-release only), every Forge recommended pin, every
    # NeoForge line (26.4.0.19-beta is the newest 26.4 beta, a build above
    # the floor), fabric loader 0.20.1, every yarn pin, FG7
    # 7.0.42-but-7.0.40-still-suffices and MDG
    # 2.0.150-but-2.0.147-still-suffices. The root wrapper (common library)
    # took its newest same-line patch, 8.14.8 -> 8.14.9.
    # 2026-12-14 sweep: the 26.2 Forge pin moved to the recommended 65.1.8
    # (stops registering the client ForgeConfig on the dedicated server,
    # #10935) and the 26.4 Forge floor moved from day-zero 67.0.0 to 67.0.4
    # (fixes Gui.setScreen so Screen.removed() and ScreenEvent.Closing fire,
    # #10934, plus the particle/firework crash #10933 and client registries).
    # Everything else is current under the floor-pin rule — MC latest release
    # still 26.4 (26.4.1-rc-1 pre-release only), every other Forge recommended
    # pin, every NeoForge line (26.4.0.31-beta is the newest 26.4 beta, a
    # compatible build above the 26.4.0.15-beta floor), fabric loader 0.20.1,
    # every yarn pin, FG7 7.0.42-but-7.0.40-still-suffices, MDG
    # 2.0.150-but-2.0.147-still-suffices, fabric-loom
    # 1.20.2-but-1.19.7-still-suffices and every Gradle wrapper patch line.
    # 2026-12-16 sweep: the 26.2 Forge pin moved to the recommended 65.1.9
    # (fixes loading default configs when connecting to vanilla servers) and
    # the 26.4 Forge floor to 67.0.5 (the same vanilla-server fix on the
    # 26.4 line). Everything else is current under the floor-pin rule — MC
    # latest release still 26.4 (26.4.1-rc-3 pre-release only), every other
    # Forge recommended pin, every NeoForge line (26.4.0.34-beta is the
    # newest 26.4 beta, a compatible build above the 26.4.0.15-beta floor),
    # fabric loader 0.20.1, every yarn pin, FG7
    # 7.0.42-but-7.0.40-still-suffices, MDG
    # 2.0.150-but-2.0.147-still-suffices, fabric-loom
    # 1.20.2-but-1.19.7-still-suffices and every Gradle wrapper patch line.
    # 2026-12-18 sweep: MC 26.4.1 (released 2026-12-17) gained its Fabric
    # lane — see its entry below; Forge and NeoForge have published no 26.4.1
    # build yet. The 26.4 Forge line moved on to 67.0.6, which only removes
    # what its changelog lists as marked deprecated for removal
    # (ModLoadingContext.get() and MinecraftForge.registerConfigScreen); the
    # mod uses neither, so it is a compatible build above the 67.0.5 floor
    # and the floor stays. Everything else is current under the floor-pin
    # rule — every other Forge recommended pin, every NeoForge line
    # (26.4.0.34-beta is still the newest 26.4 beta and the maven metadata
    # was last updated on 2026-12-15), fabric loader 0.20.1,
    # fabric installer 1.1.2 (2.0.0 is not stable), every yarn pin, FG7
    # 7.0.42-but-7.0.40-still-suffices, MDG
    # 2.0.151-but-2.0.147-still-suffices, fabric-loom
    # 1.20.2-but-1.19.7-still-suffices, every Gradle wrapper patch line and
    # every GitHub Action on its current major.
    # --- FG 1.2 GTNH (MC 1.7.x) ---
    "1.7.2":  {"forge": "1.7.2-10.12.1.1109",           "fg_era": "fg12_gtnh", "java": 8,
               "version_id": "1.7.2-Forge10.12.1.1109"},
    "1.7.10": {"forge": "1.7.10-10.13.4.1614-1.7.10",   "fg_era": "fg12_gtnh", "java": 8,
               "version_id": "1.7.10-Forge10.13.4.1614-1.7.10"},

    # --- FG 2.1 (MC 1.8.x) ---
    "1.8":   {"forge": "1.8-11.14.4.1563",                "fg_era": "fg21", "java": 8, "mappings": "snapshot_20141111",
              "version_id": "1.8-forge-11.14.4.1563"},
    "1.8.8": {"forge": "1.8.8-11.15.0.1655",              "fg_era": "fg21", "java": 8, "mappings": "snapshot_20141111",
              "version_id": "1.8.8-forge-11.15.0.1655"},
    "1.8.9": {"forge": "1.8.9-11.15.1.2318-1.8.9",       "fg_era": "fg21", "java": 8, "mappings": "snapshot_20160113",
              "version_id": "1.8.9-forge1.8.9-11.15.1.2318-1.8.9"},

    # --- FG 2.2 (MC 1.9-1.11) ---
    "1.9.4":  {"forge": "1.9.4-12.17.0.2317-1.9.4",       "fg_era": "fg22", "java": 8, "mappings": "snapshot_20160518",
               "version_id": "1.9.4-forge1.9.4-12.17.0.2317-1.9.4"},
    "1.10.2": {"forge": "1.10.2-12.18.3.2511",             "fg_era": "fg22", "java": 8, "mappings": "snapshot_20160518",
                "version_id": "1.10.2-forge1.10.2-12.18.3.2511"},
    "1.11":   {"forge": "1.11-13.19.1.2189",               "fg_era": "fg22", "java": 8, "mappings": "snapshot_20170111",
               "version_id": "1.11-Forge13.19.1.2189"},
    "1.11.2": {"forge": "1.11.2-13.20.1.2588",             "fg_era": "fg22", "java": 8, "mappings": "snapshot_20170111",
               "version_id": "1.11.2-forge1.11.2-13.20.1.2588"},

    # --- FG 2.3 (MC 1.12.x) ---
    "1.12":   {"forge": "1.12-14.21.1.2387",               "fg_era": "fg23", "java": 8, "mappings": "snapshot_20171003",
               "version_id": "1.12-Forge14.21.1.2387"},
    "1.12.1": {"forge": "1.12.1-14.22.1.2478",             "fg_era": "fg23", "java": 8, "mappings": "snapshot_20171003",
               "version_id": "1.12.1-Forge14.22.1.2478"},
    "1.12.2": {"forge": "1.12.2-14.23.5.2847",             "fg_era": "fg23", "java": 8, "mappings": "snapshot_20171003",
               "version_id": "1.12.2-forge1.12.2-14.23.5.2847"},

    # --- FG 3.x (MC 1.13-1.14) ---
    "1.13.2": {"forge": "1.13.2-25.0.223",                 "fg_era": "fg3",  "java": 8, "mappings": "snapshot_20190314",
               "version_id": "1.13.2-forge-25.0.223"},
    "1.14.2": {"forge": "1.14.2-26.0.63",                  "fg_era": "fg3",  "java": 8, "mappings": "snapshot_20190616",
               "version_id": "1.14.2-Forge26.0.63", "fabric_yarn": "1.14.2+build.7"},
    "1.14.3": {"forge": "1.14.3-27.0.60",                  "fg_era": "fg3",  "java": 8, "mappings": "snapshot_20190716",
               "version_id": "1.14.3-Forge27.0.60", "fabric_yarn": "1.14.3+build.13"},
    "1.14.4": {"forge": "1.14.4-28.2.28",                  "fg_era": "fg3",  "java": 8, "mappings": "snapshot_20200119",
               "version_id": "1.14.4-forge-28.2.28",
               "fabric_yarn": "1.14.4+build.18"},

    # --- FG 4.1 (MC 1.15-1.16.5) ---
    "1.15":   {"forge": "1.15-29.0.4",                     "fg_era": "fg41", "java": 8, "mappings": "snapshot_20200119",
               "version_id": "1.15-Forge29.0.4", "fabric_yarn": "1.15+build.2"},
    "1.15.1": {"forge": "1.15.1-30.0.51",                  "fg_era": "fg41", "java": 8, "mappings": "snapshot_20200224",
               "version_id": "1.15.1-Forge30.0.51", "fabric_yarn": "1.15.1+build.37"},
    "1.15.2": {"forge": "1.15.2-31.2.60",                  "fg_era": "fg41", "java": 8, "mappings": "snapshot_20200224-1.15.1",
               "version_id": "1.15.2-forge-31.2.60",
               "fabric_yarn": "1.15.2+build.17"},
    "1.16.1": {"forge": "1.16.1-32.0.108",                 "fg_era": "fg41", "java": 8, "mappings": "snapshot_20200723",
               "version_id": "1.16.1-Forge32.0.108", "fabric_yarn": "1.16.1+build.21"},
    "1.16.2": {"forge": "1.16.2-33.0.61",                  "fg_era": "fg41", "java": 8, "mappings": "snapshot_20200916",
               "version_id": "1.16.2-Forge33.0.61", "fabric_yarn": "1.16.2+build.47"},
    "1.16.3": {"forge": "1.16.3-34.1.0",                   "fg_era": "fg41", "java": 8, "mappings": "snapshot_20200514",
               "version_id": "1.16.3-Forge34.1.0", "fabric_yarn": "1.16.3+build.47"},
    "1.16.4": {"forge": "1.16.4-35.1.4",                   "fg_era": "fg41", "java": 8, "mappings": "snapshot_20210309",
               "version_id": "1.16.4-Forge35.1.4", "fabric_yarn": "1.16.4+build.9"},
    "1.16.5": {"forge": "1.16.5-36.2.42",                  "fg_era": "fg41", "java": 16, "mappings": "snapshot_20210309",
               "version_id": "1.16.5-forge-36.2.42",
               "fabric_yarn": "1.16.5+build.10"},

    # --- FG 5.1 (MC 1.17-1.19.2) ---
    "1.17.1": {"forge": "1.17.1-37.1.1",                   "fg_era": "fg51", "java": 17, "mappings": "official_1.17.1",
               "version_id": "1.17.1-forge-37.1.1",
               "fabric_yarn": "1.17.1+build.65"},
    "1.18":   {"forge": "1.18-38.0.17",                    "fg_era": "fg51", "java": 17, "mappings": "official_1.18",
               "version_id": "1.18-Forge38.0.17", "fabric_yarn": "1.18+build.1"},
    "1.18.1": {"forge": "1.18.1-39.1.0",                   "fg_era": "fg51", "java": 17, "mappings": "official_1.18.1",
               "version_id": "1.18.1-Forge39.1.0", "fabric_yarn": "1.18.1+build.22"},
    "1.18.2": {"forge": "1.18.2-40.3.12",                  "fg_era": "fg51", "java": 17, "mappings": "official_1.18.2",
               "version_id": "1.18.2-forge-40.3.12",
               "fabric_yarn": "1.18.2+build.4"},
    "1.19":   {"forge": "1.19-41.1.0",                     "fg_era": "fg51", "java": 17, "mappings": "official_1.19",
               "version_id": "1.19-Forge41.1.0", "fabric_yarn": "1.19+build.4"},
    "1.19.1": {"forge": "1.19.1-42.0.9",                   "fg_era": "fg51", "java": 17, "mappings": "official_1.19.1",
               "version_id": "1.19.1-Forge42.0.9", "fabric_yarn": "1.19.1+build.6"},
    "1.19.2": {"forge": "1.19.2-43.5.0",                   "fg_era": "fg51", "java": 17, "mappings": "official_1.19.2",
               "version_id": "1.19.2-Forge43.5.0", "fabric_yarn": "1.19.2+build.28"},

    # --- FG 6.x (MC 1.19.3-1.21.3) ---
    "1.19.3": {"forge": "1.19.3-44.1.0",                   "fg_era": "fg6",  "java": 17, "mappings": "official_1.19.3",
               "version_id": "1.19.3-Forge44.1.0", "fabric_yarn": "1.19.3+build.5"},
    "1.19.4": {"forge": "1.19.4-45.4.3",                   "fg_era": "fg6",  "java": 17, "mappings": "official_1.19.4",
               "version_id": "1.19.4-forge-45.4.3",
               "fabric_yarn": "1.19.4+build.2"},
    "1.20":   {"forge": "1.20-46.0.14",                    "fg_era": "fg6",  "java": 17, "mappings": "official_1.20",
               "version_id": "1.20-Forge46.0.14", "fabric_yarn": "1.20+build.1"},
    "1.20.1": {"forge": "1.20.1-47.4.28",                  "fg_era": "fg6",  "java": 17, "mappings": "official_1.20.1",
               "version_id": "1.20.1-forge-47.4.28",
               "fabric_yarn": "1.20.1+build.10"},
    "1.20.2": {"forge": "1.20.2-48.1.0",                   "fg_era": "fg6",  "java": 17, "mappings": "official_1.20.2",
               "version_id": "1.20.2-Forge48.1.0", "fabric_yarn": "1.20.2+build.4"},
    "1.20.3": {"forge": "1.20.3-49.0.2",                   "fg_era": "fg6",  "java": 17, "mappings": "official_1.20.3",
               "version_id": "1.20.3-Forge49.0.2", "fabric_yarn": "1.20.3+build.1"},
    "1.20.4": {"forge": "1.20.4-49.2.13",                   "fg_era": "fg6",  "java": 17, "mappings": "official_1.20.4",
               "version_id": "1.20.4-Forge49.2.13", "fabric_yarn": "1.20.4+build.3",
               "neoforge": "20.4.251", "mdg": "1.0.24"},
    "1.20.6": {"forge": "1.20.6-50.2.14",                   "fg_era": "fg6",  "java": 21, "mappings": "official_1.20.6",
               "version_id": "1.20.6-forge-50.2.14",
               "neoforge": "20.6.144", "mdg": "2.0.141",
               "fabric_yarn": "1.20.6+build.3"},
    "1.21":   {"forge": "1.21-51.0.33",                    "fg_era": "fg6",  "java": 21, "mappings": "official_1.21",
               "version_id": "1.21-Forge51.0.33", "fabric_yarn": "1.21+build.9"},
    "1.21.1": {"forge": "1.21.1-52.1.20",                   "fg_era": "fg6",  "java": 21, "mappings": "official_1.21.1",
               "version_id": "1.21.1-Forge52.1.20", "fabric_yarn": "1.21.1+build.3",
               "neoforge": "21.1.268", "mdg": "2.0.141"},
    # Forge skipped MC 1.21.2 entirely (52.x = 1.21.1, 53.x = 1.21.3), so this
    # version ships NeoForge + Fabric only. NeoForge 21.2.x never left beta,
    # but 1.21.2 users exist and get full mod support like every other version.
    "1.21.2": {                                            "fg_era": "fg6",  "java": 21, "mappings": "official_1.21.2",
               "version_id": "1.21.2-neoforge-21.2.1-beta",
               "fabric_yarn": "1.21.2+build.1",
               "neoforge": "21.2.1-beta", "mdg": "2.0.141"},
    "1.21.3": {"forge": "1.21.3-53.1.16",                   "fg_era": "fg6",  "java": 21, "mappings": "official_1.21.3",
               "version_id": "1.21.3-Forge53.1.16", "fabric_yarn": "1.21.3+build.2",
               "neoforge": "21.3.100", "mdg": "2.0.141"},

    # --- FG 7.x (MC 1.21.4+) ---
    "1.21.4": {"forge": "1.21.4-54.1.22",                  "fg_era": "fg7",  "java": 21, "mappings": "official_1.21.4",
               "version_id": "1.21.4-Forge54.1.22",
               "neoforge": "21.4.161", "mdg": "2.0.141", 'fabric_yarn': '1.21.4+build.8'},
    "1.21.5": {"forge": "1.21.5-55.1.18",                   "fg_era": "fg7",  "java": 21, "mappings": "official_1.21.5",
               "version_id": "1.21.5-Forge55.1.18", 'fabric_yarn': '1.21.5+build.1'},
    "1.21.6": {"forge": "1.21.6-56.0.9",                   "fg_era": "fg7",  "java": 21, "mappings": "official_1.21.6",
               "version_id": "1.21.6-Forge56.0.9", 'fabric_yarn': '1.21.6+build.1'},
    "1.21.7": {"forge": "1.21.7-57.0.3",                   "fg_era": "fg7",  "java": 21, "mappings": "official_1.21.7",
               "version_id": "1.21.7-Forge57.0.3", 'fabric_yarn': '1.21.7+build.8'},
    "1.21.8": {"forge": "1.21.8-58.1.26",                   "fg_era": "fg7",  "java": 21, "mappings": "official_1.21.8",
               "version_id": "1.21.8-Forge58.1.26", 'fabric_yarn': '1.21.8+build.1'},
    "1.21.9": {"forge": "1.21.9-59.0.5",                   "fg_era": "fg7",  "java": 21, "mappings": "official_1.21.9",
               "version_id": "1.21.9-Forge59.0.5", 'fabric_yarn': '1.21.9+build.1'},
    "1.21.10": {"forge": "1.21.10-60.1.18",                 "fg_era": "fg7",  "java": 21, "mappings": "official_1.21.10",
               "version_id": "1.21.10-Forge60.1.18", 'fabric_yarn': '1.21.10+build.3'},
    "1.21.11": {"forge": "1.21.11-61.2.4",                 "fg_era": "fg7",  "java": 21, "mappings": "official_1.21.11",
               "version_id": "1.21.11-forge-61.2.4",
               "neoforge": "21.11.48", "mdg": "2.0.141",
               "fabric_yarn": "1.21.11+build.6"},
    # 2026-10-23 re-check: Forge promoted 64.1.5 (26.1.2) and 61.2.4
    # (1.21.11) to recommended; everything else in the tracked wave — MC
    # latest release 26.3 (26.4 snapshot-only), Forge 66.1.0/65.1.5/59.0.5,
    # NeoForge 26.3.0.95/26.2.0.93/26.1.2.122/21.11.48, fabric loader 0.20.1,
    # FG7 7.0.40, MDG 2.0.148-but-2.0.147-still-suffices — is current.
    # 2026-11-25 sweep: the 26.1.2 NeoForge pin moved to 26.1.2.130 (newest
    # stable at re-check; backport of the overhauled mods list screen and
    # related changes #3473). Everything else in the tracked wave — MC
    # latest release still 26.3 (26.4 snapshot-only), every Forge
    # recommended pin (26.2 65.1.6 / 26.1.2 64.1.6 / 1.21.11 61.2.5 /
    # 1.21.1 52.1.21 are latest-only, not yet recommended; 1.20.1 47.4.29
    # and 1.20.6 50.2.15 likewise), every other NeoForge line, fabric
    # loader 0.20.1, every yarn pin, FG7 7.0.40 and
    # MDG 2.0.148-but-2.0.147-still-suffices — is current.
    # 2026-12-15 sweep: the 26.1.2 Forge pin moved to the recommended 64.1.7
    # (.6 fixes the missing forge config UI translation keys #10912, .7
    # fixes loading default configs when connecting to vanilla servers).
    "26.1.2": {"forge": "26.1.2-64.1.7",                   "fg_era": "fg7",  "java": 25, "mappings": "official_26.1.2",
               "version_id": "26.1.2-forge-64.1.7",
               "neoforge": "26.1.2.130", "mdg": "2.0.141"},
    # MC 26.x ships unobfuscated (intermediary is a fixed "0.0.0"), so Fabric
    # needs no yarn mappings there — only a loader pin. fabric_unobfuscated
    # switches the generator to the no-mappings loom 1.17 template.
    "26.2":   {"forge": "26.2-65.1.9",                     "fg_era": "fg7",  "java": 25, "mappings": "official_26.2",
               "version_id": "26.2-forge-65.1.9",
               # 26.2.0.90 carries the same HolderSet.contents visibility
               # change as 26.3, so it needs MDG >= 2.0.147 like 26.3.
               "neoforge": "26.2.0.95", "mdg": "2.0.147",
               "fabric_loader": "0.20.1", "fabric_unobfuscated": True},
    # The NeoForge 26.3 stable line landed upstream (26.3.0.77, re-checked
    # 2026-10-15); the pin tracks it and still needs MDG >= 2.0.147 for the
    # HolderSet.contents visibility change. Refreshed to 26.3.0.84 on
    # 2026-10-16, to 26.3.0.86 on 2026-10-17, to 26.3.0.89 on 2026-10-18,
    # to 26.3.0.92 on 2026-10-19, to 26.3.0.94 on 2026-10-20, to
    # 26.3.0.95 on 2026-10-21, to 26.3.0.97 on 2026-10-25, to 26.3.0.99 on 2026-10-26 and to
    # 26.3.0.101 on 2026-11-02 (newest stable at re-check; .95 fixes
    # BootstrapContext#holderLookup not resolving currently-building
    # registries, .96 makes the collision game test flaky and JVM-session
    # independent, .97 adds context to the enchanted loot events, .98 adds
    # a few recipe book helpers #3687, .99 scopes recipe outputs for
    # namespaces and conditions #3643, .100 adds Game Session Attachments #3679 and .101 fixes registryFriendlyLengthPrefixed dropping the connection type #3712). Fabric loader 0.20.1 (2026-10-19)
    # reverts the ASM 9.11 update that 0.20.0 shipped, so the 26.2/26.3
    # fabric pins take the hotfix. The Forge pin moved to 66.1.0 on
    # 2026-10-22, the day it became the recommended 26.3 build, to 66.1.8
    # on 2026-11-14, the day 66.1.8 took over as recommended, and to
    # 66.1.9 on 2026-11-20, the day 66.1.9 took over as recommended.
    # 2026-11-14 sweep: the 26.3 NeoForge pin moved to 26.3.0.103
    # (newest stable at re-check; .102 utilizes a field redirector coremod
    # for Entity.type and BlockEntity.type so mods can override them more
    # easily #3721, .103 adds an extension method for client-side
    # inventory item ticks #3733) and 1.21.1 to 21.1.266 (network version
    # negotiation mismatch error backport #3734). Everything else in the
    # tracked wave — MC latest release still 26.3 (26.4 snapshot-only),
    # every other Forge recommended pin, NeoForge 26.1.2.126 /
    # 26.2.0.93 / 21.11.48 (20.4 stays on the hand-tuned 20.4.251
    # exception), fabric loader 0.20.1, every yarn pin, FG7 7.0.40,
    # MDG 2.0.148-but-2.0.147-still-suffices — is current.
    # 2026-11-18 sweep: the 26.3 NeoForge pin moved to 26.3.0.110
    # (newest stable at re-check; .104 is a 26.3 patch cleanup #3612,
    # .105 fixes VanillaContainerWrapper#isValid for some furnaces and
    # brewing stands #3729, .106 prevents negative damage being passed
    # into DamageContainer creation #3728, .107 updates the
    # AddTableLootModifier Javadoc #3743, .108 fixes the mod list
    # appearing empty when searching while scrolled #3745, .109 is a
    # Crowdin refresh #3632 and .110 lets PieceBeardifierModifier
    # pieces keep their jigsaw junctions #3713), 26.2 to 26.2.0.95
    # (.94 removes the zombie spawning village siege patch #3727, .95
    # is a Crowdin refresh #3650), 26.1.2 to 26.1.2.127 (Crowdin
    # refresh #3649) and 1.21.1 to 21.1.267 (Crowdin refresh #3648).
    # Everything else in the tracked wave — MC latest release still
    # 26.3 (26.4 snapshot-only), every Forge recommended pin (26.2
    # 65.1.6 / 26.1.2 64.1.6 / 1.21.11 61.2.5 / 1.21.1 52.1.21 are
    # latest-only, not yet recommended), NeoForge 21.11.48 (20.4 stays
    # on the hand-tuned 20.4.251 exception), fabric loader 0.20.1,
    # every yarn pin, FG7 7.0.40, MDG 2.0.148-but-2.0.147-still-suffices
    # — is current.
    # 2026-11-19 sweep: the 26.3 NeoForge pin moved to 26.3.0.113 (newest
    # stable at re-check; .111 makes temperature modifiers extensible
    # #3717, .112 safely handles fluid interactions within an interaction
    # loop #3720 and .113 fixes the page arrow direction in RTL languages
    # #3735). Everything else in the tracked wave — MC latest release
    # still 26.3 (26.4 snapshot-only), every Forge recommended pin (26.2
    # 65.1.6 / 26.1.2 64.1.6 / 1.21.11 61.2.5 / 1.21.1 52.1.21 are
    # latest-only, not yet recommended; 1.20.1 47.4.29 likewise), every
    # other NeoForge line, fabric loader 0.20.1, every yarn pin, FG7
    # 7.0.40 and MDG 2.0.148-but-2.0.147-still-suffices — is current.
    # 2026-11-20 sweep: the 26.3 Forge pin moved to the recommended
    # 66.1.9 (.9 fixes RemoveSpawnsBiomeModifier not properly functioning
    # because it worked on a copy of the biome info #10925). Everything
    # else in the tracked wave — MC latest release still 26.3 (26.4
    # snapshot-only), every other Forge recommended pin (26.2 65.1.6 /
    # 26.1.2 64.1.6 / 1.21.11 61.2.5 / 1.21.1 52.1.21 are latest-only,
    # not yet recommended; 1.20.1 47.4.29 and 1.20.6 50.2.15 likewise),
    # every NeoForge line, fabric loader 0.20.1, every yarn pin, FG7
    # 7.0.40 and MDG 2.0.148-but-2.0.147-still-suffices — is current.
    # 2026-11-21 sweep: the 26.3 NeoForge pin moved to 26.3.0.115 (newest
    # stable at re-check; .114 checks interactions on liquid block place
    # #3751 and .115 updates FancyModLoader to v12.0.16 and Mixin to
    # 0.17.5+mixin.0.8.7 #3749) and 26.1.2 to 26.1.2.128 (fixes the mod
    # list appearing empty when searching while scrolled #3686). Everything
    # else in the tracked wave — MC latest release still 26.3 (26.4
    # snapshot-only), every Forge recommended pin (26.2 65.1.6 / 26.1.2
    # 64.1.6 / 1.21.11 61.2.5 / 1.21.1 52.1.21 are latest-only, not yet
    # recommended; 1.20.1 47.4.29 and 1.20.6 50.2.15 likewise), every
    # other NeoForge line, fabric loader 0.20.1, every yarn pin, FG7
    # 7.0.40 and MDG 2.0.148-but-2.0.147-still-suffices — is current.
    # 2026-11-22 sweep: the 26.1.2 NeoForge pin moved to 26.1.2.129 (newest
    # stable at re-check; backport of letting PieceBeardifierModifier pieces
    # keep their jigsaw junctions #3736). Everything else in the tracked
    # wave — MC latest release still 26.3 (26.4 snapshot-only), every Forge
    # recommended pin (26.2 65.1.6 / 26.1.2 64.1.6 / 1.21.11 61.2.5 /
    # 1.21.1 52.1.21 are latest-only, not yet recommended; 1.20.1 47.4.29
    # and 1.20.6 50.2.15 likewise), every other NeoForge line, fabric
    # loader 0.20.1, every yarn pin, FG7 7.0.40 and
    # MDG 2.0.148-but-2.0.147-still-suffices — is current.
    # 2026-11-25 sweep: the 26.3 NeoForge pin moved to 26.3.0.117 (newest
    # stable at re-check; .116 updates FancyModLoader to v12.0.17 #3759 and
    # .117 ports manual test mods to game tests #3752). Everything else in
    # the tracked wave — MC latest release still 26.3 (26.4 snapshot-only),
    # every Forge recommended pin (26.2 65.1.6 / 26.1.2 64.1.6 / 1.21.11
    # 61.2.5 / 1.21.1 52.1.21 are latest-only, not yet recommended; 1.20.1
    # 47.4.29 and 1.20.6 50.2.15 likewise), every other NeoForge line,
    # fabric loader 0.20.1, every yarn pin, FG7 7.0.40 and
    # MDG 2.0.148-but-2.0.147-still-suffices — is current.
    # 2026-11-26 sweep: the 26.3 NeoForge pin moved to 26.3.0.118 (newest
    # stable at re-check; .118 lets AdvancedDataMapTypes provide
    # client-side default values when connecting to a vanilla server
    # #3747). Everything else in the tracked wave — MC latest release
    # still 26.3 (26.4 snapshot-only), every Forge recommended pin (26.2
    # 65.1.6 / 26.1.2 64.1.6 / 1.21.11 61.2.5 / 1.21.1 52.1.21 are
    # latest-only, not yet recommended; 1.20.1 47.4.29 and 1.20.6
    # 50.2.15 likewise), every other NeoForge line, fabric loader
    # 0.20.1, every yarn pin, FG7 7.0.40 and
    # MDG 2.0.148-but-2.0.147-still-suffices — is current.
    # 2026-11-27 sweep: the 1.21.1 NeoForge pin moved to 21.1.268 (newest
    # stable at re-check; fixes the mod list appearing empty when scrolled
    # while searching #3770). Everything else in the tracked wave — MC
    # latest release still 26.3 (26.4 snapshot/pre-release only), every
    # Forge recommended pin (26.2 65.1.6 / 26.1.2 64.1.6 / 1.21.11 61.2.5 /
    # 1.21.1 52.1.21 are latest-only, not yet recommended; 1.20.1 47.4.29
    # and 1.20.6 50.2.15 likewise), every other NeoForge line, fabric
    # loader 0.20.1, every yarn pin, FG7 7.0.41-but-7.0.40-still-suffices
    # and MDG 2.0.148-but-2.0.147-still-suffices — is current.
    # 2026-12-03 sweep: the 26.3 NeoForge pin moved to 26.3.0.119 (newest
    # stable at re-check; re-adds *_DIG abilities #3746). Everything else
    # in the tracked wave — MC latest release still 26.3 (26.4-pre-3
    # pre-release only), every Forge recommended pin (26.2 65.1.6 / 26.1.2
    # 64.1.6 / 1.21.11 61.2.5 / 1.21.1 52.1.21 / 1.20.6 50.2.15 / 1.20.1
    # 47.4.29 are latest-only, not yet recommended), every other NeoForge
    # line, fabric loader 0.20.1, every yarn pin, FG7
    # 7.0.41-but-7.0.40-still-suffices and MDG
    # 2.0.149-but-2.0.147-still-suffices — is current.
    # 2026-12-05 sweep: no loader pin moved — MC latest release still 26.3
    # (26.4-rc-1 pre-release only; neither Forge nor NeoForge has published
    # a 26.4 build), every Forge recommended pin, every other NeoForge line,
    # fabric loader 0.20.1, every yarn pin, FG7 7.0.41-but-7.0.40-still-
    # suffices and MDG 2.0.149-but-2.0.147-still-suffices. The Gradle wrapper
    # lines took their newest same-line patches instead: FG 5.1 7.6.4 ->
    # 7.6.6, the MDG 1.0 / loom default 8.10 -> 8.10.2, the loom 1.14 line
    # 9.3.0 -> 9.3.1 and the root wrapper (common library) 8.14 -> 8.14.8.
    # Also fixed the fabric loom mapping gap: get_fabric_loom now returns
    # 1.14-SNAPSHOT for 1.21.9/1.21.10, matching their checked-in projects
    # (the mapping gap would have regenerated them down to loom 1.7).
    # 2026-12-09 sweep: the 26.2 Forge pin moved to the recommended 65.1.7
    # (.6 fixes the missing forge config UI translation keys #10911, .7 adds
    # an upscaler for resources too small to be mipmapped #10928) and the
    # 26.3 Forge pin to the recommended 66.1.11 (.10 makes IForgeBlock@isBed
    # treat straw beds as beds #10931, .11 fixes a placeholder syntax that
    # discarded message arguments #10916). MC 26.4 (released 2026-12-08) is
    # not part of this sweep.
    # 2026-12-15 sweep: the 26.3 Forge pin moved to the recommended 66.1.12
    # (fixes connecting to vanilla servers).
    "26.3":   {"forge": "26.3-66.1.12",                    "fg_era": "fg7",  "java": 25, "mappings": "official_26.3",
               "version_id": "26.3-forge-66.1.12",
               "neoforge": "26.3.0.119", "mdg": "2.0.147",
               "fabric_loader": "0.20.1", "fabric_unobfuscated": True},
    # MC 26.4 released 2026-12-08 (Java 25, assets index 36). Forge's first
    # 26.4 build was 26.4-67.0.0 ("26.4 Update", published 2026-12-10), and on
    # 2026-12-14 the floor moved to 26.4-67.0.4 (fixes Gui.setScreen so
    # Screen.removed() and ScreenEvent.Closing fire, #10934, and the
    # particle/firework crash #10933), and on 2026-12-16 to 26.4-67.0.5
    # (fixes connecting to vanilla servers); version_id takes the
    # <mc>-forge-<version> shape like every other line that ships Forge (it
    # is also the id the installer writes into its version JSON). NeoForge's
    # 26.4 line is still beta-only — it opened with the 26.4.0.0-beta "Port
    # to 26.4" (#3748), and the floor sits at 26.4.0.15-beta (builds above the
    # floor run automatically under the floor-pin rule) — and it still needs
    # MDG >= 2.0.147. Fabric loader 0.20.1, unobfuscated MC 26.x era
    # (intermediary fixed at 0.0.0, no yarn). 2026-12-16.
    "26.4":   {"forge": "26.4-67.0.5",                    "fg_era": "fg7",  "java": 25, "mappings": "official_26.4",
               "version_id": "26.4-forge-67.0.5",
               "neoforge": "26.4.0.15-beta", "mdg": "2.0.147",
               "fabric_loader": "0.20.1", "fabric_unobfuscated": True},
    # MC 26.4.1 released 2026-12-17: a hotfix of 26.4 with the same Java 25,
    # assets index 36, library list and launch arguments; its embedded
    # version.json carries world_version 5141 (26.4: 5136) and protocol 779
    # (778) over unchanged pack formats (min_format 104 / max_format 129), so
    # the lane is the 26.4 one on the new game version. Fabric is the only
    # loader with a 26.4.1 build so far: loader 0.20.1 on loom 1.19.7, which
    # 26.4.1 needs for the same lwjgl 3.4.3-mojang as 26.4. Forge (latest
    # 26.4-67.0.6) and NeoForge (latest 26.4.0.34-beta) have published no
    # 26.4.1 build, so like 1.21.2 the line carries no forge key, and
    # version_id takes the fabric-loader-<loader>-<mc> shape the launcher
    # installs; Forge and NeoForge lanes follow once upstream ships them.
    # 2026-12-18.
    "26.4.1": {"fg_era": "fg7",  "java": 25, "mappings": "official_26.4.1",
               "version_id": "fabric-loader-0.20.1-26.4.1",
               "fabric_loader": "0.20.1", "fabric_unobfuscated": True},
}

# ============================================================
# JAVA SOURCE API GROUPS (determines which Java template to use)
# ============================================================
# Maps MC version → API group name for source generation.
# This is separate from FG era because source compatibility
# doesn't always match FG era boundaries.

def get_api_group(mc):
    """Return the API group for source code generation."""
    _MAP = {
        "1.7.2": "legacy17", "1.7.10": "legacy17",
        "1.8": "legacy", "1.8.8": "legacy", "1.8.9": "legacy",
        "1.9.4": "legacy",
        "1.10.2": "legacy",
        "1.11": "legacy", "1.11.2": "legacy",
        "1.12": "legacy", "1.12.1": "legacy", "1.12.2": "legacy",
        "1.13.2": "fg3",
        "1.14.2": "fg3", "1.14.3": "fg3", "1.14.4": "fg3",
        "1.15": "fg4", "1.15.1": "fg4", "1.15.2": "fg4",
        "1.16.1": "fg4", "1.16.2": "fg4", "1.16.3": "fg4", "1.16.4": "fg4", "1.16.5": "fg4",
        "1.17.1": "fg5",
        "1.18": "fg5", "1.18.1": "fg5", "1.18.2": "fg5",
        "1.19": "fg5", "1.19.1": "fg5", "1.19.2": "fg5",
        "1.19.3": "fg6", "1.19.4": "fg6",
        "1.20": "fg6", "1.20.1": "fg6", "1.20.2": "fg6", "1.20.3": "fg6",
        "1.20.4": "fg6", "1.20.6": "fg6",
        "1.21": "fg6", "1.21.1": "fg6", "1.21.2": "fg6", "1.21.3": "fg6",
        "1.21.4": "mc26", "1.21.5": "mc26", "1.21.6": "mc26",
        "1.21.7": "mc26", "1.21.8": "mc26", "1.21.9": "mc26",
        "1.21.10": "mc26", "1.21.11": "mc26",
        "26.1.2": "mc26",
        "26.2": "mc26",
        "26.3": "mc26",
        "26.4": "mc26",
        "26.4.1": "mc26",
    }
    return _MAP.get(mc, "fg6")


# ============================================================
# FABRIC LOOM VERSIONS
# ============================================================

def get_fabric_loom(mc):
    """Return Fabric Loom version for a given MC version."""
    _MAP = [
        (["1.14.2", "1.14.3", "1.14.4"], "0.8-SNAPSHOT"),
        (["1.15", "1.15.1", "1.15.2"], "0.8-SNAPSHOT"),
        (["1.16.1", "1.16.2", "1.16.3", "1.16.4", "1.16.5"], "0.12-SNAPSHOT"),
        (["1.17.1", "1.18", "1.18.1", "1.18.2"], "1.0-SNAPSHOT"),
        (["1.19", "1.19.1", "1.19.2"], "1.0-SNAPSHOT"),
        (["1.19.3", "1.19.4"], "1.3-SNAPSHOT"),
        (["1.20", "1.20.1", "1.20.2", "1.20.3", "1.20.4"], "1.3-SNAPSHOT"),
        (["1.20.6"], "1.5-SNAPSHOT"),
        (["1.21", "1.21.1", "1.21.2", "1.21.3"], "1.5-SNAPSHOT"),
        # 1.21.4-1.21.8: the checked-in projects declare loom 1.5-SNAPSHOT;
        # mapping them to 1.7 would upgrade them on the next regeneration.
        (["1.21.4", "1.21.5", "1.21.6", "1.21.7", "1.21.8"], "1.5-SNAPSHOT"),
        # 1.21.9 / 1.21.10: the checked-in projects use loom 1.14 (their
        # build.gradle predates this mapping; without it a regeneration
        # would downgrade them to loom 1.7 and break the lanes).
        (["1.21.9", "1.21.10"], "1.14-SNAPSHOT"),
        (["1.21.11"], "1.14-SNAPSHOT"),
        # MC 26.x: unobfuscated jars need loom >= 1.17 (new plugin id
        # net.fabricmc.fabric-loom, no mappings dependency).
        (["26.2", "26.3"], "1.17-SNAPSHOT"),
        # 26.4: the 1.17 line is frozen at 1.17.21 (2026-09-15), which cannot
        # parse 26.4's org.lwjgl:lwjgl:3.4.3-mojang — its LWJGL3 upgrade
        # processor does Integer.parseInt("3-mojang") and dies in
        # configuration. FabricMC/fabric-loom#1683 (2026-12-01) strips the
        # -mojang qualifier before parsing and is the commit tagged 1.19.7,
        # so 26.4 pins that release. Gradle pin follows the official
        # fabric-example-mod pairing (9.8.2). 2026-12-09.
        # 26.4.1 (2026-12-18) keeps the same library list, lwjgl included,
        # so it shares the pin.
        (["26.4", "26.4.1"], "1.19.7"),
    ]
    for versions, loom in _MAP:
        if mc in versions:
            return loom
    return "1.7-SNAPSHOT"


# ============================================================
# NEOFORGE MDG VERSIONS
# ============================================================

def get_neoforge_gradle(mc):
    """Return (mdg_version, gradle_version) for NeoForge."""
    info = ALL_VERSIONS.get(mc, {})
    mdg = info.get("mdg", "")
    if "2.0" in mdg:
        return (mdg, "9.3.1")
    if mdg:
        return (mdg, "8.10.2")
    return (None, None)


# ============================================================
# HELPER: Get loaders available for a MC version
# ============================================================

def get_loaders(mc):
    """Return list of available loaders for a MC version."""
    info = ALL_VERSIONS.get(mc, {})
    loaders = []
    if "forge" in info:
        loaders.append("forge")
    if "neoforge" in info:
        loaders.append("neoforge")
    # fabric_yarn: obfuscated era (yarn mappings exist); fabric_loader:
    # unobfuscated MC 26.x era (no yarn — just a loader pin).
    if "fabric_yarn" in info or "fabric_loader" in info:
        loaders.append("fabric")
    return loaders


# ============================================================
# HELPER: Get FG era config
# ============================================================

def get_fg_era(mc):
    """Return FG era config dict for a MC version."""
    info = ALL_VERSIONS.get(mc, {})
    era_key = info.get("fg_era")
    if era_key and era_key in FG_ERAS:
        return FG_ERAS[era_key]
    return None


# ============================================================
# HELPER: JDK paths
# ============================================================

_PROJECT_JDKS = os.path.join(BASE_DIR, ".jdks")
_GRADLE_JDKS = os.path.join(os.path.expanduser("~"), ".gradle", "jdks")


def _scan_jdk_dir(jdks_dir):
    """Scan a directory for JDK installations, return {major_version: path}."""
    found = {}
    if not os.path.isdir(jdks_dir):
        return found
    for d in os.listdir(jdks_dir):
        full = os.path.join(jdks_dir, d)
        if not os.path.isdir(full):
            continue
        release = os.path.join(full, "release")
        if not os.path.isfile(release):
            continue
        try:
            with open(release, encoding="utf-8", errors="ignore") as f:
                for line in f:
                    if line.startswith("JAVA_VERSION="):
                        ver_str = line.split("=", 1)[1].strip().strip('"')
                        parts = ver_str.split(".")
                        major = int(parts[0])
                        if major == 1 and len(parts) > 1:
                            major = int(parts[1])
                        if major not in found:
                            found[major] = full
                        break
        except Exception:
            pass
    return found


def _discover_jdks():
    """Auto-discover JDKs from .jdks/ and Gradle cache."""
    paths = {}
    paths.update(_scan_jdk_dir(_PROJECT_JDKS))
    for major, path in _scan_jdk_dir(_GRADLE_JDKS).items():
        if major not in paths:
            paths[major] = path
    return paths


_DISCOVERED_JDKS = _discover_jdks()

JDK_PATHS = {
    8:  _DISCOVERED_JDKS.get(8),
    16: _DISCOVERED_JDKS.get(16),
    17: _DISCOVERED_JDKS.get(17),
    21: _DISCOVERED_JDKS.get(21),
    24: _DISCOVERED_JDKS.get(24),
    25: _DISCOVERED_JDKS.get(25),
}


def get_jdk_home(java_version):
    """Return JDK home path for a given major version, auto-discovered from .jdks/."""
    return JDK_PATHS.get(java_version)


def find_jdk17():
    """Find JDK 17 — checks .jdks/ first, then Gradle cache."""
    if JDK_PATHS.get(17):
        return JDK_PATHS[17]
    jdks_dir = os.path.join(os.path.expanduser("~"), ".gradle", "jdks")
    if not os.path.isdir(jdks_dir):
        return None
    for d in sorted(os.listdir(jdks_dir), reverse=True):
        if d.startswith("eclipse_adoptium-17") and "lock" not in d:
            path = os.path.join(jdks_dir, d)
            if os.path.isdir(path):
                return path
    return None


# ============================================================
# LEGACY BUILD ERAS (need pre-cache due to Cloudflare TLS)
# ============================================================

LEGACY_ERAS = {"fg12_gtnh", "fg21", "fg22", "fg23", "fg3", "fg41"}


def is_legacy(mc):
    """Return True if this MC version needs pre-cached artifacts."""
    info = ALL_VERSIONS.get(mc, {})
    return info.get("fg_era", "") in LEGACY_ERAS
