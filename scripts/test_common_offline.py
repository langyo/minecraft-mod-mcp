"""Check the common mod code offline, against stand-ins that carry the names of a game.

Compiles packages/common with javac, as the Java 8 API it is built against,
together with scripts/offline_common/OfflineCheck.java, and runs it: once
alone, and once with the stand-in for the class of the pause screen on the
class path. The stand-ins have the field and method names of the official
mappings, of the Forge SRG names and of a production Fabric game, so that a
name that is missing there fails here and not in a game.

Gson comes from the Gradle cache: build the common module once
(`just build-common`) when this says that the jar is missing.

Usage: python scripts/test_common_offline.py
"""
import glob
import os
import re
import shutil
import subprocess
import sys
import tempfile

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
COMMON = os.path.join(BASE, "packages", "common")
CHECK = os.path.join(BASE, "scripts", "offline_common", "OfflineCheck.java")
SCREEN = os.path.join(BASE, "scripts", "offline_common", "screen", "net", "minecraft", "client", "gui", "screens", "PauseScreen.java")


def gson_jar():
    with open(os.path.join(COMMON, "build.gradle.kts"), encoding="utf-8") as handle:
        version = re.search(r'com\.google\.code\.gson:gson:([\d.]+)"', handle.read()).group(1)
    home = os.environ.get("GRADLE_USER_HOME") or os.path.join(os.path.expanduser("~"), ".gradle")
    pattern = os.path.join(home, "caches", "modules-2", "files-2.1", "com.google.code.gson", "gson", version, "*",
                           "gson-%s.jar" % version)
    jars = glob.glob(pattern)
    if not jars:
        sys.exit("The Gson %s jar is not in the Gradle cache; build the common module once." % version)
    return jars[0]


def run(command, **kwargs):
    print(" ".join(command[:2]) + " ...")
    return subprocess.run(command, **kwargs).returncode


def main():
    sources = []
    for folder, _, files in os.walk(os.path.join(COMMON, "src", "main", "java")):
        sources += [os.path.join(folder, name) for name in files if name.endswith(".java")]
    gson = gson_jar()
    classes = tempfile.mkdtemp(prefix="mcp-common-offline-")
    try:
        # javac reads the list of sources from a file, in the charset of the
        # system: the paths are relative to the repository, so that they are
        # plain ASCII whatever that charset is.
        list_file = os.path.join(classes, "sources.txt")
        with open(list_file, "w", encoding="ascii") as handle:
            handle.write("\n".join('"%s"' % os.path.relpath(path, BASE).replace("\\", "/") for path in sources + [CHECK]))
        code = run(["javac", "--release", "8", "-encoding", "UTF-8", "-cp", gson, "-d", classes, "@" + list_file], cwd=BASE)
        if code != 0:
            return code
        # The stand-in for the pause screen is compiled apart: it is on the
        # class path of the second run only.
        with_screen = os.path.join(classes, "screen")
        code = run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", with_screen,
                    os.path.relpath(SCREEN, BASE).replace("\\", "/")], cwd=BASE)
        if code != 0:
            return code
        classpath = classes + os.pathsep + gson
        code = run(["java", "-cp", classpath, "OfflineCheck"])
        if code != 0:
            return code
        return run(["java", "-cp", with_screen + os.pathsep + classpath, "OfflineCheck", "with-screen-class"])
    finally:
        shutil.rmtree(classes, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
