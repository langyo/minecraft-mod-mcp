"""Batch build ALL mod projects and report results.

Sets correct JAVA_HOME per FG era and loader.
FG 1.2 builds get special handling: HTTP server for versions.json,
FG jar patch for URL redirect, MCP cache pre-population.

Usage:
  python scripts/build_all.py
  python scripts/build_all.py --era fg51
  python scripts/build_all.py --loader forge
  python scripts/build_all.py --mc 1.20.1
  python scripts/build_all.py --force           # ignore up-to-date fingerprints
  python scripts/build_all.py --rerun-tasks     # also pass --rerun-tasks to Gradle

By default a module whose inputs (its own files, shared common sources and the
build JDK) are unchanged since its last successful build is skipped, and Gradle
is allowed to reuse its task outputs.
"""
import subprocess
import sys
import os
import time
import json
import argparse
import threading
import hashlib
import shutil
from concurrent.futures import ThreadPoolExecutor, as_completed

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from version_config import (
    ALL_VERSIONS, FG_ERAS, MODS_DIR,
    get_loaders, get_fg_era, get_jdk_home, find_jdk17, is_legacy, JDK_PATHS,
)
from mirrors import probe_all as probe_mirrors, patch_all_wrappers_local, generate_init_gradle
from wrapper_jars import ensure_wrapper_jars
from netsec import safe_join

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MODS_DIR_ACTUAL = MODS_DIR

BUILD_TIMEOUT = 1200
COMMON_SRC = os.path.join(BASE, "packages", "common", "src")
FINGERPRINT_NAME = ".build-fingerprint"
GRADLE_PROPS = "org.gradle.jvmargs=-Xmx3G\n"
_FP_SKIP_DIRS = {"build", ".gradle", ".idea", "bin", "out", ".kotlin"}
_FP_SKIP_FILES = {"gradle.properties", "build.log", "build-error.log"}
_RERUN_TASKS = False
_FORCE = False
TEMP_DIR = os.path.join(os.environ.get("TEMP", "C:\\Temp"), "opencode")
GRADLE_USER_HOME = os.path.join(os.path.expanduser("~"), ".gradle")
MODULES_CACHE = os.path.join(GRADLE_USER_HOME, "caches", "modules-2", "files-2.1")


def sha1_file(path):
    h = hashlib.sha1()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


_http_server_proc = None


def _hash_tree(h, root):
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in _FP_SKIP_DIRS)
        for name in sorted(filenames):
            if name in _FP_SKIP_FILES:
                continue
            full = os.path.join(dirpath, name)
            h.update(os.path.relpath(full, root).replace(os.sep, "/").encode())
            with open(full, "rb") as f:
                for chunk in iter(lambda: f.read(65536), b""):
                    h.update(chunk)


_common_fp_cache = []


def _common_fingerprint():
    if not _common_fp_cache:
        h = hashlib.sha1()
        if os.path.isdir(COMMON_SRC):
            _hash_tree(h, COMMON_SRC)
        _common_fp_cache.append(h.hexdigest())
    return _common_fp_cache[0]


def module_fingerprint(path, jdk):
    h = hashlib.sha1()
    _hash_tree(h, path)
    h.update(_common_fingerprint().encode())
    h.update(os.path.basename(jdk or "").encode())
    return h.hexdigest()


def _has_jar(path):
    libs = os.path.join(path, "build", "libs")
    return os.path.isdir(libs) and any(n.endswith(".jar") for n in os.listdir(libs))


def snapshot_wrapper_properties():
    """Remember tracked wrapper files so local-mirror patching never leaks into git."""
    snap = {}
    roots = [os.path.join(BASE, "gradle"), MODS_DIR_ACTUAL]
    for root in roots:
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in _FP_SKIP_DIRS]
            if "gradle-wrapper.properties" in filenames:
                full = safe_join(dirpath, "gradle-wrapper.properties")
                with open(full, "rb") as f:
                    snap[full] = f.read()
    return snap


def restore_wrapper_properties(snap):
    for full, data in snap.items():
        with open(full, "rb") as f:
            if f.read() == data:
                continue
        with open(full, "wb") as f:
            f.write(data)


def gradle_command():
    if os.name == "nt":
        return ["cmd", "/c", "gradlew.bat"]
    return ["sh", "./gradlew"]


def ensure_mcp_stable_in_fg_cache(mc, info):
    mappings = info.get("mappings", "")
    if not mappings or "_" not in mappings:
        return
    channel, ver = mappings.split("_", 1)
    forge_ver = info.get("forge", "")
    mcp_full_ver = f"{ver}-{mc}"
    src_dir = safe_join(MODULES_CACHE, "de.oceanlabs.mcp", f"mcp_{channel}", mcp_full_ver)
    src_zip = None
    if os.path.isdir(src_dir):
        for d in os.listdir(src_dir):
            candidate = safe_join(src_dir, d, f"mcp_{channel}-{mcp_full_ver}.zip")
            if os.path.isfile(candidate):
                src_zip = candidate
                break
    if not src_zip:
        return
    cache_dir = safe_join(
        GRADLE_USER_HOME, "caches", "minecraft", "net", "minecraftforge", "forge",
        forge_ver, channel, ver,
    )
    os.makedirs(cache_dir, exist_ok=True)
    for name in (f"mcp_{channel}-{mcp_full_ver}.zip", "mcp_stable.zip"):
        dst = safe_join(cache_dir, name)
        if not os.path.isfile(dst):
            shutil.copy2(src_zip, dst)


def resolve_java_home(mc, info, loader="forge"):
    fg_era = info.get("fg_era", "")
    if loader == "forge" and fg_era in ("fg12_gtnh", "fg21", "fg22", "fg23", "fg3"):
        return get_jdk_home(8)
    if loader == "fabric":
        java_ver = info.get("java", 17)
        # MC 26.4 and 26.4.1 need loom 1.19.7, whose Gradle module metadata
        # demands a Java 25 build JVM ("Dependency requires at least JVM runtime
        # version 25"), so from Java 25 on the version's own JDK leads — the
        # JVM CI's JDK 25 lane already builds these lanes on. Lanes on an
        # older Java keep the JDK 21 preference below.
        if java_ver >= 25:
            jdk25 = get_jdk_home(25)
            if jdk25:
                return jdk25
        if java_ver in (21, 25):
            jdk21 = get_jdk_home(21)
            if jdk21:
                return jdk21
        jdk17 = find_jdk17()
        if jdk17:
            return jdk17
        jdk21 = get_jdk_home(21)
        if jdk21:
            return jdk21
    if loader == "forge" and fg_era == "fg41":
        return get_jdk_home(8)
    if loader == "neoforge":
        java_ver = info.get("java", 17)
        jdk = get_jdk_home(java_ver)
        if jdk:
            return jdk
        if java_ver in (21, 25):
            return get_jdk_home(21) or find_jdk17()
        return find_jdk17()
    java_ver = info.get("java", 8)
    jdk = get_jdk_home(java_ver)
    if jdk:
        return jdk
    if java_ver in (16, 17):
        return find_jdk17()
    if java_ver in (21, 25):
        jdk21 = get_jdk_home(21)
        if jdk21:
            return jdk21
    return None


_print_lock = threading.Lock()


def _build_one(task_info):
    mc, loader, info = task_info
    path = safe_join(MODS_DIR_ACTUAL, mc, loader)
    key = f"{mc}/{loader}"

    if not os.path.isdir(path):
        return key, "skip", {"key": key, "reason": "no project dir"}

    gradlew = os.path.join(path, "gradlew.bat" if os.name == "nt" else "gradlew")
    if not os.path.isfile(gradlew):
        return key, "skip", {"key": key, "reason": "no gradlew"}

    env = os.environ.copy()
    jdk = resolve_java_home(mc, info, loader)
    if jdk:
        env["JAVA_HOME"] = jdk

    gp = safe_join(path, "gradle.properties")
    current = None
    if os.path.isfile(gp):
        with open(gp, "r") as f:
            current = f.read()
    if current != GRADLE_PROPS:
        with open(gp, "w") as f:
            f.write(GRADLE_PROPS)
    env.pop("JAVA_TOOL_OPTIONS", None)
    env["GRADLE_OPTS"] = "-Xmx3G"

    fp = module_fingerprint(path, jdk)
    fp_path = safe_join(path, "build", FINGERPRINT_NAME)
    if not _FORCE and _has_jar(path) and os.path.isfile(fp_path):
        with open(fp_path, "r") as f:
            if f.read().strip() == fp:
                return key, "uptodate", {"key": key, "reason": "inputs unchanged"}

    log_path = safe_join(path, "build.log")
    start = time.time()
    with _print_lock:
        print(f"  START {key} (JDK={jdk})")

    cmd = gradle_command() + ["build", "--no-daemon"]
    if _RERUN_TASKS:
        cmd.append("--rerun-tasks")
    try:
        with open(log_path, "w", encoding="utf-8") as logf:
            proc = subprocess.run(
                cmd,
                cwd=path,
                stdout=logf,
                stderr=subprocess.STDOUT,
                timeout=BUILD_TIMEOUT,
                env=env,
            )
        elapsed = time.time() - start

        with open(log_path, "r", encoding="utf-8", errors="replace") as f:
            out = f.read()

        if proc.returncode == 0 and "BUILD SUCCESSFUL" in out:
            os.remove(log_path)
            os.makedirs(os.path.dirname(fp_path), exist_ok=True)
            with open(fp_path, "w") as f:
                f.write(fp)
            return key, "success", {"key": key, "time": round(elapsed, 1)}
        else:
            err_msg = out[-2000:] if len(out) > 2000 else out
            error_log = safe_join(path, "build-error.log")
            with open(error_log, "w", encoding="utf-8") as lf:
                lf.write(out)
            return key, "fail", {"key": key, "time": round(elapsed, 1), "error": err_msg}
    except subprocess.TimeoutExpired:
        elapsed = time.time() - start
        out = ""
        if os.path.isfile(log_path):
            with open(log_path, "r", encoding="utf-8", errors="replace") as f:
                out = f.read()[-1000:]
        return key, "fail", {"key": key, "time": round(elapsed, 1), "error": f"TIMEOUT\n{out}"}
    except Exception as e:
        return key, "fail", {"key": key, "error": str(e)}


def _ensure_jdks(tasks):
    """Auto-download any missing JDKs via ensure-jdk.mjs."""
    from version_config import get_jdk_home
    needed = set()
    for mc, loader, info in tasks:
        needed.add(info.get("java", 8))
    missing = [v for v in sorted(needed) if not get_jdk_home(v)]
    if not missing:
        return True
    script = os.path.join(BASE, "scripts", "ensure-jdk.mjs")
    if not os.path.isfile(script):
        print(f"WARNING: {script} not found, skipping JDK auto-provision")
        return False
    for ver in missing:
        print(f"  Auto-provisioning JDK {ver}...")
        try:
            ret = subprocess.run(
                ["node", script, str(ver)],
                cwd=BASE, capture_output=True, text=True, timeout=300,
            )
            if ret.returncode == 0:
                print(f"    JDK {ver} installed: {ret.stdout.strip()}")
            else:
                print(f"    JDK {ver} FAILED: {ret.stderr.strip()[:200]}")
        except Exception as e:
            print(f"    JDK {ver} error: {e}")
    import importlib
    import version_config as _vc
    importlib.reload(_vc)
    return True


def main():
    parser = argparse.ArgumentParser(description="Batch build all mod projects")
    parser.add_argument("--era", help="Only build specific FG era (e.g. fg51, fg6)")
    parser.add_argument("--loader", help="Only build specific loader (forge, neoforge, fabric)")
    parser.add_argument("--mc", help="Only build specific MC version")
    parser.add_argument("--no-cache", action="store_true", help="Skip prepare_cache step")
    parser.add_argument("-j", "--jobs", type=int, default=4, help="Parallel workers (default: 4)")
    parser.add_argument("--force", action="store_true", help="Rebuild even if inputs are unchanged")
    parser.add_argument("--rerun-tasks", action="store_true", help="Pass --rerun-tasks to Gradle")
    args = parser.parse_args()
    global _FORCE, _RERUN_TASKS
    _FORCE = args.force or args.rerun_tasks
    _RERUN_TASKS = args.rerun_tasks

    probe_mirrors()

    ensure_wrapper_jars()
    wrapper_snapshot = snapshot_wrapper_properties()
    patched = patch_all_wrappers_local(BASE)
    if patched > 0:
        print(f"  Patched {patched} gradle-wrapper.properties with local cache\n")

    generate_init_gradle()

    if not args.no_cache:
        print("Running prepare_cache.py first...")
        ret = subprocess.run(
            [sys.executable, os.path.join(os.path.dirname(__file__), "prepare_cache.py")],
            cwd=BASE,
        )
        if ret.returncode != 0:
            print("WARNING: prepare_cache had failures, continuing anyway...")
        print()

    results = {"success": [], "fail": [], "skip": [], "uptodate": []}
    tasks = []

    for mc, info in sorted(ALL_VERSIONS.items()):
        if args.mc and mc != args.mc:
            continue
        if args.era and info.get("fg_era") != args.era:
            continue
        loaders = get_loaders(mc)
        if args.loader and args.loader not in loaders:
            continue
        for loader in loaders:
            if args.loader and loader != args.loader:
                continue
            tasks.append((mc, loader, info))

    _ensure_jdks(tasks)

    total = len(tasks)

    print(f"Building {total} projects with {args.jobs} workers...")
    if args.era:
        print(f"  Filter era: {args.era}")
    if args.loader:
        print(f"  Filter loader: {args.loader}")
    if args.mc:
        print(f"  Filter mc: {args.mc}")
    print()

    done = 0
    start_all = time.time()
    last_heartbeat = [time.time()]

    def _heartbeat():
        while True:
            time.sleep(30)
            elapsed_all = time.time() - start_all
            with _print_lock:
                print(f"  ... heartbeat: {done}/{total} done, {elapsed_all:.0f}s elapsed")

    ht = threading.Thread(target=_heartbeat, daemon=True)
    ht.start()

    try:
        with ThreadPoolExecutor(max_workers=args.jobs) as pool:
            future_map = {pool.submit(_build_one, t): t for t in tasks}
            for future in as_completed(future_map):
                done += 1
                key, status, entry = future.result()
                elapsed = entry.get("time", 0)
                with _print_lock:
                    tag = {"success": "OK", "fail": "FAIL", "skip": "SKIP", "uptodate": "UP-TO-DATE"}[status]
                    print(f"[{done}/{total}] {tag} {key} ({elapsed:.1f}s)")
                results[status].append(entry)
    finally:
        restore_wrapper_properties(wrapper_snapshot)

    total_time = time.time() - start_all
    print(f"\n{'=' * 60}")
    s, f, sk, ut = (len(results[k]) for k in ("success", "fail", "skip", "uptodate"))
    print(f"Results: {s} OK, {ut} UP-TO-DATE, {f} FAIL, {sk} SKIP / {total} total")
    print(f"Total time: {total_time:.0f}s ({total_time / 60:.1f}min) with {args.jobs} workers")
    print(f"{'=' * 60}")

    if results["fail"]:
        print("\nFAILURES:")
        for entry in results["fail"]:
            err_text = entry.get('error', '')[:200]
            safe = err_text.encode('ascii', errors='replace').decode('ascii')
            print(f"  {entry['key']}: {safe}")

    report_path = safe_join(BASE, "build-report.json")
    with open(report_path, "w") as fp:
        json.dump(results, fp, indent=2)
    print(f"\nReport saved to {report_path}")


if __name__ == "__main__":
    main()
