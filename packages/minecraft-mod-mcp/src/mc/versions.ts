import { existsSync, readFileSync, readdirSync } from "node:fs";
import { join } from "node:path";
import { versionsDir } from "./platform.js";
import type { VersionJson } from "./versionJson.js";
import { FABRIC } from "./defaults.js";

export type Loader = "forge" | "neoforge" | "fabric";

export const DEFAULT_FABRIC_LOADER_VERSION = FABRIC.defaultLoaderVersion;

export interface FgEra {
  key: string;
  fg_version: string;
  gradle: string;
  plugin_id: string;
  java: number;
  min_mc: string;
  max_mc: string;
  extra_repo?: string;
}

export interface VersionInfo {
  mc_version: string;
  forge: string;
  fg_era: string;
  java: number;
  mappings?: string;
  version_id: string;
  neoforge: string | null;
  mdg: string | null;
  fabric_yarn: string | null;
  fabric_loader: string | null;
  forge_max?: string;
  neoforge_max?: string;
  fabric_max?: string;
}

export interface VersionRaw {
  forge: string;
  fg_era: string;
  java: number;
  mappings?: string;
  version_id: string;
  neoforge?: string;
  mdg?: string;
  fabric_yarn?: string;
  fabric_loader?: string;
  forge_max?: string;
  neoforge_max?: string;
  fabric_max?: string;
}

interface VersionsData {
  fg_eras: Record<string, FgEra>;
  versions: Record<string, VersionRaw>;
  api_groups: Record<string, string>;
  fabric_loom: Record<string, string>;
  neoforge_gradle: { mdg_2_0_prefix: string; mdg_2_0_gradle: string; mdg_other_gradle: string };
  legacy: { eras: string[] };
}

function tomlKey(mc: string): string {
  return mc.replace(/\./g, "_");
}

export function loaders(info: VersionInfo): Loader[] {
  const result: Loader[] = [];
  if (info.forge) result.push("forge");
  if (info.neoforge) result.push("neoforge");
  if (hasFabric(info)) result.push("fabric");
  return result;
}

/** Fabric is available with yarn mappings (obfuscated era) or a bare loader pin (unobfuscated MC 26.x). */
export function hasFabric(info: VersionInfo): boolean {
  return Boolean(info.fabric_yarn || info.fabric_loader);
}

export function isLegacy(info: VersionInfo, data: VersionsData): boolean {
  return data.legacy.eras.includes(info.fg_era);
}

/** The optional per-loader fields every constructor copies. */
function withMarkers(raw: VersionRaw) {
  return {
    forge_max: raw.forge_max,
    neoforge_max: raw.neoforge_max,
    fabric_max: raw.fabric_max,
  };
}

export function getVersions(data: VersionsData): VersionInfo[] {
  return Object.entries(data.versions).map(([key, raw]) => ({
    mc_version: key.replace(/_/g, "."),
    forge: raw.forge,
    fg_era: raw.fg_era,
    java: raw.java,
    mappings: raw.mappings,
    version_id: raw.version_id,
    neoforge: raw.neoforge ?? null,
    mdg: raw.mdg ?? null,
    fabric_yarn: raw.fabric_yarn ?? null,
    fabric_loader: raw.fabric_loader ?? null,
    ...withMarkers(raw),
  }));
}

export function getVersion(data: VersionsData, mc: string): VersionInfo | null {
  const key = tomlKey(mc);
  const raw = data.versions[key];
  if (!raw) return null;
  return {
    mc_version: mc,
    forge: raw.forge,
    fg_era: raw.fg_era,
    java: raw.java,
    mappings: raw.mappings,
    version_id: raw.version_id,
    neoforge: raw.neoforge ?? null,
    mdg: raw.mdg ?? null,
    fabric_yarn: raw.fabric_yarn ?? null,
    fabric_loader: raw.fabric_loader ?? null,
    ...withMarkers(raw),
  };
}

export function getVersionById(data: VersionsData, versionId: string): VersionInfo | null {
  for (const [key, raw] of Object.entries(data.versions)) {
    if (raw.version_id === versionId) {
      return {
        mc_version: key.replace(/_/g, "."),
        forge: raw.forge,
        fg_era: raw.fg_era,
        java: raw.java,
        mappings: raw.mappings,
        version_id: raw.version_id,
        neoforge: raw.neoforge ?? null,
        mdg: raw.mdg ?? null,
        fabric_yarn: raw.fabric_yarn ?? null,
        fabric_loader: raw.fabric_loader ?? null,
        ...withMarkers(raw),
      };
    }
  }
  // Fallback: match by MC version (the versionId may be a bare mc like "26.2"
  // or an inheritsFrom that isn't a stored version_id). This lets us pick up
  // the java/forge metadata recorded for that MC version even when the loader
  // version JSON has no javaVersion field (e.g. NeoForge 26.2).
  const asMc = versionId.replace(/_/g, ".");
  for (const [key, raw] of Object.entries(data.versions)) {
    if (key.replace(/_/g, ".") === asMc) {
      return {
        mc_version: key.replace(/_/g, "."),
        forge: raw.forge,
        fg_era: raw.fg_era,
        java: raw.java,
        mappings: raw.mappings,
        version_id: raw.version_id,
        neoforge: raw.neoforge ?? null,
        mdg: raw.mdg ?? null,
        fabric_yarn: raw.fabric_yarn ?? null,
        fabric_loader: raw.fabric_loader ?? null,
        ...withMarkers(raw),
      };
    }
  }
  return null;
}

export function getVersionForLoader(data: VersionsData, mc: string, loader: Loader): string | null {
  const info = getVersion(data, mc);
  if (!info) return null;
  const pinned = pinnedLoaderVersion(mc, info, loader);
  switch (loader) {
    case "forge": return discoverLoaderVersionId(mc, loader, pinned, info) ?? info.version_id;
    case "neoforge": return info.neoforge ? discoverLoaderVersionId(mc, loader, pinned, info) : null;
    case "fabric": return hasFabric(info) ? discoverLoaderVersionId(mc, loader, pinned, info) : null;
  }
}

/** The floor build the pin names for a lane: the build inside a Forge pin
 *  ("26.4-67.0.0" -> "67.0.0"), the NeoForge build, the Fabric loader
 *  version. The pin is a floor, not an exact requirement: the mod jar is
 *  compiled against it and the launcher also accepts newer builds of the
 *  line (see isAcceptedLoaderBuild). Null when the version has no such lane. */
export function pinnedLoaderVersion(mc: string, info: VersionInfo, loader: Loader): string | null {
  switch (loader) {
    case "forge": {
      if (!info.forge) return null;
      return info.forge.startsWith(`${mc}-`) ? info.forge.slice(mc.length + 1) : info.forge;
    }
    case "neoforge": return info.neoforge;
    case "fabric": return hasFabric(info) ? info.fabric_loader ?? DEFAULT_FABRIC_LOADER_VERSION : null;
  }
}

/** The line's upper bound, when version_config.py marks one ("neoforge_max"):
 *  installed builds past it are not accepted until the lane is adapted
 *  again. Null when the line carries no such marker. */
export function loaderMaxVersion(info: VersionInfo, loader: Loader): string | null {
  switch (loader) {
    case "forge": return info.forge_max ?? null;
    case "neoforge": return info.neoforge_max ?? null;
    case "fabric": return info.fabric_max ?? null;
  }
}

/** True when an installed version id names a build the lane's mod jar may run
 *  on: the pinned floor build itself, or any newer build of the line up to an
 *  optional max marker. The pin is a floor, not an exact requirement — the
 *  line is compatible until a marker says otherwise. */
export function isAcceptedLoaderBuild(versionId: string, mc: string, info: VersionInfo, loader: Loader): boolean {
  const pinned = pinnedLoaderVersion(mc, info, loader);
  if (pinned === null) return false;
  if (namesLoaderVersion(versionId, pinned)) return true; // the floor build itself
  const idBuild = buildOfVersionId(versionId, mc, loader);
  if (idBuild === null) return false;
  const idNum = parseBuildNumber(idBuild);
  const floorNum = parseBuildNumber(pinned);
  // A shape that leaves no plain dotted number on either side stays on the
  // exact floor name.
  if (idNum === null || floorNum === null) return false;
  const cmp = compareBuilds(idNum, floorNum);
  if (cmp < 0) return false;
  // The same number with a beta suffix is another build, not the floor's
  // final: "21.4.0-beta" is not "21.4.0". The reverse is fine — the final
  // supersedes its beta.
  if (cmp === 0 && /-beta$/i.test(idBuild) && !/-beta$/i.test(pinned)) return false;
  const max = loaderMaxVersion(info, loader);
  if (max) {
    const maxNum = parseBuildNumber(max);
    // An unparseable marker is a typo: refusing every build past the floor is
    // the safe direction, so the cap cannot silently vanish.
    if (maxNum === null) return false;
    if (compareBuilds(idNum, maxNum) > 0) return false;
  }
  return true;
}

// A version id names exactly one loader build: "26.4.0.9-beta" in
// "neoforge-26.4.0.9-beta", "67.0.0" in "26.4-forge-67.0.0", "10.12.1.1109"
// in "1.7.2-Forge10.12.1.1109". The build has to stand on its own, so a
// longer number is another build: "66.0.1" does not match "26.3-forge-66.0.10".
// So is a suffix: "21.4.0" does not match "neoforge-21.4.0-beta". A hyphen
// may still follow when it starts the game version, as in
// "fabric-loader-0.20.1-26.4".
function namesLoaderVersion(versionId: string, build: string): boolean {
  const literal = build.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  return new RegExp(`(^|[^0-9.])${literal}([^0-9a-z.|-]|-(?![a-z])|$)`, "i").test(versionId);
}

/** The numeric core of a loader build ("26.4.0.15-beta" -> [26, 4, 0, 15]),
 *  or null for builds with no plain dotted number (legacy shapes such as
 *  "Forge52.1.20" or "forge1.8.9-11.15.1.2318-1.8.9"). */
function parseBuildNumber(build: string): number[] | null {
  const core = build.split("-")[0];
  if (!/^\d+(\.\d+)*$/.test(core)) return null;
  return core.split(".").map((s) => parseInt(s, 10));
}

/** Segment-wise numeric order, shorter numbers padded with zeros: [66, 1, 11]
 *  sorts after [66, 1, 1]. */
function compareBuilds(a: number[], b: number[]): number {
  const len = Math.max(a.length, b.length);
  for (let i = 0; i < len; i++) {
    const d = (a[i] ?? 0) - (b[i] ?? 0);
    if (d !== 0) return d;
  }
  return 0;
}

/** The build an installed version id carries: "26.4-forge-67.0.0" ->
 *  "67.0.0", "1.21.1-Forge52.1.20" -> "52.1.20",
 *  "1.12.2-forge1.12.2-14.23.5.2847" -> "14.23.5.2847",
 *  "neoforge-26.4.0.15-beta" -> "26.4.0.15-beta",
 *  "fabric-loader-0.20.1-26.4" -> "0.20.1" (the loader version keeps any
 *  suffix of its own: "fabric-loader-0.20.1-beta-26.4" -> "0.20.1-beta"). */
function buildOfVersionId(versionId: string, mc: string, loader: Loader): string | null {
  if (loader === "fabric") {
    const tail = `-${mc}`;
    const rest = versionId.endsWith(tail)
      ? versionId.slice(0, versionId.length - tail.length).replace(/^fabric-loader-/, "")
      : versionId.match(/^fabric-loader-([^-]+)-/)?.[1] ?? null;
    return rest || null;
  }
  let rest = versionId;
  if (rest.startsWith(`${mc}-`)) rest = rest.slice(mc.length + 1);
  rest = rest.replace(loader === "forge" ? /^forge-?/i : /^neoforge-/, "");
  // The oldest Forge ids repeat the game version behind the "forge":
  // "1.12.2-forge1.12.2-14.23.5.2847".
  if (loader === "forge" && rest.startsWith(`${mc}-`)) rest = rest.slice(mc.length + 1);
  return rest || null;
}

function versionJsonMatchesLoader(vj: VersionJson, loader: Loader): boolean {
  // Modern NeoForge (21.x+) launches via cpw.mods.bootstraplauncher, which
  // carries no "neoforged" marker in mainClass — match the loader's own
  // artifact group in the libraries list first, then fall back to mainClass.
  const libs = vj.libraries ?? [];
  const hasLib = (group: string) => libs.some(l => typeof l.name === "string" && l.name.startsWith(group));
  if (loader === "neoforge" && hasLib("net.neoforged:")) return true;
  if (loader === "forge" && hasLib("net.minecraftforge:")) return true;
  if (loader === "fabric" && hasLib("net.fabricmc:")) return true;

  const mc = vj.mainClass?.toLowerCase() ?? "";
  if (loader === "neoforge" && mc.includes("neoforged")) return true;
  if (loader === "fabric" && mc.includes("fabricmc")) return true;
  if (loader === "forge" && (mc.includes("minecraftforge") || mc.includes("forgebootstrap") || mc.includes("modlauncher") || mc.includes("launchwrapper"))) return true;
  return false;
}

function discoverLoaderVersionId(mcVersion: string, loader: Loader, pinned: string | null, info: VersionInfo): string | null {
  const vDir = versionsDir();
  if (!existsSync(vDir)) return null;

  const installed: string[] = [];
  try {
    for (const entry of readdirSync(vDir, { withFileTypes: true })) {
      if (!entry.isDirectory()) continue;
      const dirName = entry.name;
      const jsonPath = join(vDir, dirName, `${dirName}.json`);
      if (!existsSync(jsonPath)) continue;

      try {
        const raw = readFileSync(jsonPath, "utf-8");
        const vj = JSON.parse(raw) as VersionJson;
        const inherits = vj.inheritsFrom ?? vj.id;
        if (inherits !== mcVersion) continue;
        if (versionJsonMatchesLoader(vj, loader)) installed.push(dirName);
      } catch {
        continue;
      }
    }
  } catch {}

  // Several builds of one loader can be installed side by side: an older one
  // survives every sweep (neoforge-26.4.0.0-beta next to the
  // neoforge-26.4.0.15-beta that replaced it). The mod jar is compiled
  // against the pinned floor build, so that one goes first; else the newest
  // installed build the lane accepts (the floor plus anything newer of the
  // line up to a max marker). Which build happens to be listed first must
  // not decide what the game runs on.
  let best: string | undefined;
  if (pinned) {
    best = installed.find((id) => namesLoaderVersion(id, pinned));
    if (!best) {
      const inRange = installed
        .filter((id) => isAcceptedLoaderBuild(id, mcVersion, info, loader))
        .map((id) => ({ id, num: parseBuildNumber(buildOfVersionId(id, mcVersion, loader) ?? "") ?? [] }))
        .sort((a, b) => compareBuilds(b.num, a.num));
      best = inRange[0]?.id;
    }
  }
  if (best) return best;
  if (installed.length > 0) return installed[0];

  if (loader === "neoforge" && pinned) return `${mcVersion}-neoforge-${pinned}`;
  if (loader === "fabric") return `fabric-loader-${pinned ?? DEFAULT_FABRIC_LOADER_VERSION}-${mcVersion}`;
  return null;
}

export function getFgEra(data: VersionsData, key: string): FgEra | null {
  return data.fg_eras[key] ?? null;
}

export function getApiGroup(data: VersionsData, mc: string): string | null {
  return data.api_groups[mc] ?? null;
}

export function getFabricLoom(data: VersionsData, mc: string): string | null {
  return data.fabric_loom[mc] ?? data.fabric_loom._default ?? null;
}

export function getNeoforgeGradle(data: VersionsData, mc: string): [string, string] | null {
  const info = getVersion(data, mc);
  if (!info?.mdg) return null;
  const gradle = info.mdg.startsWith(data.neoforge_gradle.mdg_2_0_prefix)
    ? data.neoforge_gradle.mdg_2_0_gradle
    : data.neoforge_gradle.mdg_other_gradle;
  return [info.mdg, gradle];
}
