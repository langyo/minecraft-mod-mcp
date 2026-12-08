"""Test scripts/build_mods.ps1 against fake modules.

A fake module has a gradlew.bat that writes its arguments to calls.txt,
prints a line to the output and one to the error stream, and fails as its
marker files say: a module with passes-at-once.marker passes at once, one
with always-fails.marker fails every time, and one without either fails the
first time and passes from the second on.

Usage:
  python scripts/test_build_mods.py
"""
import shutil
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
SCRIPT = REPO / "scripts" / "build_mods.ps1"

FAKE_GRADLEW = "\r\n".join([
    "@echo off",
    'echo %* >> "%CD%\\calls.txt"',
    "echo first line of the build output",
    "echo second line of the build output 1>&2",
    'if exist "%CD%\\passes-at-once.marker" exit /b 0',
    'if exist "%CD%\\always-fails.marker" exit /b 1',
    'if exist "%CD%\\failed-once.marker" exit /b 0',
    'echo failed> "%CD%\\failed-once.marker"',
    "exit /b 1",
    "",
])

ARGS = "clean build -x test --no-daemon --console=plain -Dorg.gradle.jvmargs=-Xmx4G"
WITH_SUMMARY = ARGS + " --warning-mode=summary"

POWERSHELL = shutil.which("pwsh") or shutil.which("powershell")


def write(path, text, newline=None, encoding="utf-8"):
    path.parent.mkdir(parents=True, exist_ok=True)
    with open(path, "w", encoding=encoding, newline=newline) as f:
        f.write(text)


@unittest.skipUnless(POWERSHELL, "PowerShell is not installed")
class BuildModsTest(unittest.TestCase):
    def setUp(self):
        root = Path(tempfile.mkdtemp(prefix="mcm-build-mods-"))
        self.addCleanup(shutil.rmtree, root, True)
        self.root = root
        self.mods = []
        self.proc = None

    def module(self, name, behaviour="passes-at-once", wrapper="8.14"):
        """Create a fake module; wrapper is a Gradle version, "none" for no
        wrapper file or "no-url" for one without a distributionUrl line."""
        path = self.root / "packages" / "mods" / name
        write(path / "gradlew.bat", FAKE_GRADLEW, newline="")
        if behaviour != "flaky":
            write(path / (behaviour + ".marker"), "")
        if wrapper != "none":
            url = "" if wrapper == "no-url" else (
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-%s-bin.zip\n" % wrapper)
            write(path / "gradle" / "wrapper" / "gradle-wrapper.properties", url, newline="")
        self.mods.append(name)
        return path

    def build(self, pause=0):
        write(self.root / "mods.txt", "".join(m + "\n" for m in self.mods), newline="")
        self.proc = subprocess.run(
            [POWERSHELL, "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(SCRIPT),
             "-ModsFile", "mods.txt", "-ModsRoot", "packages/mods", "-ErrorDir", "build-errors",
             "-RetryPauseSeconds", str(pause)],
            cwd=self.root, capture_output=True, text=True, errors="replace",
        )
        self.output = self.proc.stdout + self.proc.stderr
        return self.proc

    def build_as_a_step(self, pause=0):
        """Run the script the way a step of the workflow does: from a script
        that is dot-sourced into the shell and ends with exit $LASTEXITCODE."""
        write(self.root / "mods.txt", "".join(m + "\n" for m in self.mods), newline="")
        step = self.root / "step.ps1"
        # With a byte order mark: Windows PowerShell reads a file without one
        # as ANSI, and the path of the script is not all ASCII on every machine.
        write(step,
              "& '%s' -ModsFile mods.txt -ModsRoot packages/mods -ErrorDir build-errors -RetryPauseSeconds %d\n"
              "exit $LASTEXITCODE\n" % (SCRIPT, pause), newline="", encoding="utf-8-sig")
        return subprocess.run(
            [POWERSHELL, "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", ". '%s'" % step],
            cwd=self.root, capture_output=True, text=True, errors="replace",
        )

    def calls(self, name):
        path = self.root / "packages" / "mods" / name / "calls.txt"
        return [line.strip() for line in path.read_text(encoding="utf-8", errors="replace").splitlines()]

    def log(self, name):
        path = self.root / "build-errors" / (name.replace("/", "-") + ".log")
        return path.read_text(encoding="utf-8", errors="replace") if path.exists() else None

    def errors(self):
        folder = self.root / "build-errors"
        return sorted(p.name for p in folder.iterdir()) if folder.exists() else []

    def test_the_exit_code_of_the_script_ends_the_step_that_calls_it(self):
        self.module("1.7.0/forge")
        self.assertEqual(self.build_as_a_step().returncode, 0)

        self.mods = []
        self.module("1.7.1/forge", behaviour="always-fails")
        self.assertEqual(self.build_as_a_step().returncode, 1)

    def test_the_workflow_step_passes_the_exit_code_on(self):
        # Without the second line a lane that must fail is green: exit in a
        # script file ends that script only.
        workflow = (REPO / ".github" / "workflows" / "ci.yml").read_text(encoding="utf-8")

        self.assertIn("./scripts/build_mods.ps1 -ModsFile selected-mods.txt\n"
                      "          exit $LASTEXITCODE\n", workflow)

    def test_passes_the_build_arguments_to_every_module(self):
        self.module("1.0.0/forge", wrapper="8.14")
        self.module("1.0.1/forge", wrapper="4.10.3")
        self.module("1.0.2/forge", wrapper="none")
        self.module("1.0.3/forge", wrapper="no-url")

        self.assertEqual(self.build().returncode, 0)

        # --warning-mode=summary goes to Gradle 5 and later; a module without
        # a wrapper file counts as 8.0, one whose file names no version as 0.
        self.assertEqual(self.calls("1.0.0/forge"), [WITH_SUMMARY])
        self.assertEqual(self.calls("1.0.1/forge"), [ARGS])
        self.assertEqual(self.calls("1.0.2/forge"), [WITH_SUMMARY])
        self.assertEqual(self.calls("1.0.3/forge"), [ARGS])
        for mod in ("1.0.0/forge", "1.0.1/forge", "1.0.2/forge", "1.0.3/forge"):
            self.assertIn("[OK] " + mod, self.output)
        self.assertEqual(self.errors(), [])
        self.assertNotIn("::warning", self.output)
        self.assertNotIn("::error", self.output)

    def test_builds_a_module_that_failed_once_again(self):
        self.module("1.1.0/forge", behaviour="flaky")
        self.module("1.1.1/forge")

        self.assertEqual(self.build().returncode, 0)

        self.assertEqual(self.calls("1.1.0/forge"), [WITH_SUMMARY, WITH_SUMMARY])
        self.assertEqual(self.calls("1.1.1/forge"), [WITH_SUMMARY])
        # The first attempt is kept, the error stream with it.
        log = self.log("1.1.0/forge")
        self.assertIn("attempt 1, exit code 1", log)
        self.assertIn("first line of the build output", log)
        self.assertIn("second line of the build output", log)
        self.assertNotIn("attempt 2", log)
        self.assertIsNone(self.log("1.1.1/forge"))
        self.assertIn("::warning file=build-errors/1.1.0-forge.log::1.1.0/forge failed to build "
                      "(exit code 1); it is built once more", self.output)
        self.assertIn("::notice::1.1.0/forge built on the second attempt; the first one is in "
                      "build-errors/1.1.0-forge.log", self.output)
        self.assertNotIn("::error", self.output)

    def test_fails_when_a_module_fails_twice(self):
        self.module("1.2.0/forge", behaviour="always-fails")
        self.module("1.2.1/forge")

        self.assertEqual(self.build().returncode, 1)

        self.assertEqual(self.calls("1.2.0/forge"), [WITH_SUMMARY, WITH_SUMMARY])
        self.assertEqual(self.calls("1.2.1/forge"), [WITH_SUMMARY])
        log = self.log("1.2.0/forge")
        self.assertIn("attempt 1, exit code 1", log)
        self.assertIn("attempt 2, exit code 1", log)
        self.assertIn("::error file=build-errors/1.2.0-forge.log::Build failed for 1.2.0/forge "
                      "(exit code 1)", self.output)
        self.assertIn("::error::Failed builds: 1.2.0/forge", self.output)
        # The module after it is still built.
        self.assertIn("[OK] 1.2.1/forge", self.output)

    def test_a_module_without_gradlew_fails_twice(self):
        broken = self.module("1.3.0/forge")
        (broken / "gradlew.bat").unlink()

        self.assertEqual(self.build().returncode, 1)

        self.assertIn("::error::Failed builds: 1.3.0/forge", self.output)
        log = self.log("1.3.0/forge")
        self.assertIn("gradlew.bat could not be run", log)
        self.assertIn("attempt 2", log)

    def test_a_module_folder_that_does_not_exist_fails_twice(self):
        self.module("1.6.1/forge")
        self.mods = ["1.6.0/forge", "1.6.1/forge"]

        self.assertEqual(self.build().returncode, 1)

        self.assertIn("::error::Failed builds: 1.6.0/forge", self.output)
        log = self.log("1.6.0/forge")
        self.assertIn("gradlew.bat could not be run", log)
        self.assertIn("attempt 2", log)
        # The module after it is still built.
        self.assertEqual(self.calls("1.6.1/forge"), [WITH_SUMMARY])

    def test_waits_before_the_second_attempt(self):
        self.module("1.4.0/forge", behaviour="always-fails")

        started = time.monotonic()
        self.assertEqual(self.build(pause=2).returncode, 1)

        self.assertGreaterEqual(time.monotonic() - started, 2)

    def test_refuses_a_line_that_is_not_a_module(self):
        self.module("1.5.0/forge")
        calls = self.root / "packages" / "mods" / "1.5.0" / "forge" / "calls.txt"
        # Nothing that names a path other than "<mc>/<loader>" is built.
        self.mods = ["../1.5.0/forge", "1.5.0/../forge", "1.5.0", "1.5.0/forge/../forge"]

        self.assertEqual(self.build().returncode, 1)

        self.assertFalse(calls.exists())
        for name in self.mods:
            self.assertIn("::error::Not a module: " + name, self.output)
        self.assertIn("::error::Failed builds: " + ", ".join(self.mods), self.output)

    def test_an_empty_list_builds_nothing(self):
        self.assertEqual(self.build().returncode, 0)

        self.assertEqual(self.errors(), [])


if __name__ == "__main__":
    sys.exit(unittest.main())
