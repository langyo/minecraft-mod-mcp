"""Test the cursor guard of the common module against fake runtimes.

The common module only reaches the game through reflection, so it compiles
on its own. This script compiles it together with the fakes in
packages/common/test/cursor/<window system>/ - glfw (Minecraft up to 26.2),
sdl (26.3 on, which ships no GLFW at all) and lwjgl2 (1.12.2 and older) - and
runs CursorGuardTest against each, once as a default game and once in
background input mode. The GLFW fake runs twice more, under the SRG ids the
Forge builds of 1.13.2-1.16.4 keep at runtime and under those of 1.16.5-1.20.4:
there the members are not known by the names the fake is written with. One run
more is the cleanroom fake, the 1.12.2 one compiled next to GLFW: a client of
the LWJGL 2 era moved to LWJGL 3 that kept the LWJGL2 API, where the mod finds
no window object (issue #76 B7). No game is started and no real cursor is
touched: the fakes keep the cursor on a fake desktop, and the test JVM is
headless, so the guard's AWT route to the real desktop cursor is never open in
a test.

The build needs gson from the Gradle cache. Run
`./gradlew.bat :packages:common:compileJava` once if the cache has none.

Usage:
  python scripts/test_cursor_guard.py
"""
import glob
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
COMMON = REPO / "packages" / "common"
TEST = COMMON / "test" / "cursor"
# The Forge builds of these ranges run on SRG names. The ids are the ones
# CursorGuard, ReflectionCache and ControlModeHelper name; they were read out
# of the two tables each version of a range is built from, Mojang's
# client.txt (official -> obfuscated) and MCPConfig's joined.tsrg
# (obfuscated -> SRG), joined through the obfuscated names, and are the same
# all through a range.
SRG_NAMES = {
    "srg-classic": {
        "mouseGrabbed": "field_198051_p",
        "accumulatedDX": "field_198048_m",
        "accumulatedDY": "field_198049_n",
        "grabMouse": "func_198034_i",
        "releaseMouse": "func_198032_j",
        "isMouseGrabbed": "func_198035_h",
        "mouseHandler": "field_71417_B",
        "screen": "field_71462_r",
        "level": "field_71441_e",
        "missTime": "field_71429_W",
    },
    "srg-compact": {
        "mouseGrabbed": "f_91520_",
        "accumulatedDX": "f_91516_",
        "accumulatedDY": "f_91517_",
        "grabMouse": "m_91601_",
        "releaseMouse": "m_91602_",
        "isMouseGrabbed": "m_91600_",
        "mouseHandler": "f_91067_",
        "screen": "f_91080_",
        "level": "f_91073_",
        "missTime": "f_91078_",
    },
}
# (the fake the test is told it runs on, the folders of fakes compiled together,
#  names): None for the names the fakes are written with.
RUNS = [
    ("glfw", ("glfw",), None),
    ("sdl", ("sdl",), None),
    ("lwjgl2", ("lwjgl2",), None),
    # The game of the lwjgl2 fake on a runtime that carries GLFW: the window
    # system is GLFW then, and the cursor is still the LWJGL2 mouse's.
    ("cleanroom", ("lwjgl2", "cleanroom"), None),
] + [("glfw", ("glfw",), names) for names in SRG_NAMES]


def jdk_tool(name):
    """javac / java from JAVA_HOME, else the first one on PATH."""
    suffix = ".exe" if os.name == "nt" else ""
    home = os.environ.get("JAVA_HOME")
    candidates = [Path(home) / "bin" / (name + suffix)] if home else []
    candidates += [shutil.which(name + suffix) or shutil.which(name)]
    for candidate in candidates:
        if candidate and Path(candidate).exists():
            return str(candidate)
    sys.exit("::error::no " + name + " found: set JAVA_HOME to a JDK 9 or newer")


def gson_jar():
    """gson from the Gradle cache, newest version first."""
    if os.environ.get("GSON_JAR"):
        return os.environ["GSON_JAR"]
    pattern = os.path.join(
        os.path.expanduser("~"), ".gradle", "caches", "modules-2", "files-2.1",
        "com.google.code.gson", "gson", "*", "*", "gson-[0-9]*.jar")
    jars = sorted(glob.glob(pattern), key=lambda jar: [int(part) for part in
                 Path(jar).stem.split("-")[1].split(".") if part.isdigit()] or [0])
    if not jars:
        sys.exit("::error::no gson jar in the Gradle cache; run"
                 " `./gradlew.bat :packages:common:compileJava` once, or set GSON_JAR")
    return jars[-1]


def java_sources(folder, recursive=True):
    pattern = "**/*.java" if recursive else "*.java"
    return sorted(str(path) for path in Path(folder).glob(pattern))


def renamed_sources(window_system, names, folder):
    """The fakes of one window system under other names, written to `folder`:
    vanilla's members renamed whole-word, as a runtime renames them."""
    table = SRG_NAMES[names]
    whole_word = re.compile(r"\b(" + "|".join(re.escape(name) for name in table) + r")\b")
    sources = []
    for source in java_sources(TEST / window_system):
        target = folder / os.path.relpath(source, TEST / window_system)
        target.parent.mkdir(parents=True, exist_ok=True)
        renamed = whole_word.sub(lambda match: table[match.group(0)], Path(source).read_text(encoding="utf-8"))
        target.write_text("// Written by scripts/test_cursor_guard.py: the " + window_system + " fake under the names of the "
                          + names + " run.\n" + renamed, encoding="utf-8")
        sources.append(str(target))
    return sources


def compile_for(fake, folders, names, out, javac, gson):
    """The common module, the test and the fakes of one run."""
    sources = java_sources(COMMON / "src" / "main" / "java")
    # The test itself, not the other window systems' fakes next to it.
    sources += java_sources(TEST, recursive=False)
    if names:
        sources += renamed_sources(fake, names, Path(out) / "fakes")
    else:
        for folder in folders:
            sources += java_sources(TEST / folder)
    # javac reports in the locale of the machine; English keeps its messages
    # readable wherever it runs. The sources go on the command line rather
    # than through an argument file: a checkout can live under a path that
    # is not ASCII, which such a file does not carry on every JDK.
    base = [javac, "-J-Duser.language=en", "-encoding", "UTF-8", "-Xlint:-options",
            "-cp", gson, "-d", str(out)]
    # --release keeps the module at the Java 8 language level of the oldest
    # lane even on a new JDK; a JDK 8 javac predates the flag.
    def compile_with(level):
        return subprocess.run(base[:1] + level + base[1:] + sources, capture_output=True, text=True,
                              encoding="utf-8", errors="replace")

    result = compile_with(["--release", "8"])
    if result.returncode != 0 and "invalid flag" in (result.stderr or ""):
        result = compile_with(["-source", "8", "-target", "8"])
    if result.returncode != 0:
        sys.stdout.write(result.stdout + result.stderr)
        sys.exit("::error::the common module does not compile against the " + fake + " fakes")


def run(label, window_system, names, out, java, gson, background):
    # Headless: the guard falls back to AWT for the desktop cursor where
    # there is no LWJGL 3 (the lwjgl2 fakes), and a test must not read or
    # move the cursor of whoever runs it. The test refuses a desktop JVM too.
    # A home of its own: the module's debug log goes to user.home, and the
    # lines of a test must not land in the one the games write.
    command = [java, "-Djava.awt.headless=true", "-Duser.home=" + str(out), "-cp", str(out) + os.pathsep + gson]
    if background:
        command.append("-Dmcp.background_input=true")
    command += ["xyz.langyo.minecraft.mcp.common.CursorGuardTest", window_system] + ([names] if names else [])
    result = subprocess.run(command, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if result.returncode != 0:
        sys.stdout.write(result.stdout + result.stderr)
        sys.exit("::error::CursorGuardTest " + label + (" background" if background else "") + " failed")
    print(result.stdout.strip().splitlines()[-1])


def main():
    javac, java, gson = jdk_tool("javac"), jdk_tool("java"), gson_jar()
    out = tempfile.mkdtemp(prefix="mcm-cursor-guard-")
    try:
        for fake, folders, names in RUNS:
            label = fake + (" " + names if names else "")
            classes = Path(out) / label.replace(" ", "-")
            classes.mkdir()
            compile_for(fake, folders, names, classes, javac, gson)
            for background in (False, True):
                run(label, fake, names, classes, java, gson, background)
    finally:
        shutil.rmtree(out, True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
