"""Commit message / PR title linter for minecraft-mod-mcp.

Enforces the format documented in AGENTS.md section 2 and CONTRIBUTING.md:

    <gitmoji> <Capitalized English one-sentence summary ending with a period.>

Rules:
  1. Subject starts with a whitelisted gitmoji, then exactly one space.
  2. Summary is printable ASCII (no CJK), first character capitalized.
  3. Summary ends with exactly one '.'.
  4. No conventional-commit prefixes (``feat:``, ``fix(scope):``, ...) and no
     ``Topic phrase:`` colon-prefix shape -- write one plain sentence instead.
  5. ``Revert "..."`` subjects produced by ``git revert`` are exempt.
  6. Squash-merge suffix `` (#123)`` is allowed, but it counts toward the
     100-character limit on master, so a PR title has to fit in 93. Check a
     PR title the way the squash merge lands it with ``--pr-number``.

Usage:
  python scripts/commit_lint.py --subject "✨ Add a new tool."
  python scripts/commit_lint.py --subject "<PR title>" --pr-number 123
  python scripts/commit_lint.py --range origin/master..HEAD
  python scripts/commit_lint.py --range A..B --check-merges
"""

import argparse
import re
import subprocess
import sys

# gitmoji.dev canonical set (variation selectors stripped) plus the Celestia
# org additions: 🔗 symlink, 🔄 sync/refresh, 📜 license, 🛡 shield.
GITMOJIS = frozenset(
    """
    🎨 ⚡ 🔥 🐛 🚑 ✨ 📝 🚀 💄 🎉 ✅ 🔒 👮 🔖 🚨 💚 📱 ⬇ ⬆ 🩹 👷 📈 ♻ ➕ ➖
    🔧 🔨 🌐 ✏ 💩 ⏪ 🔀 📦 👽 🚚 📄 💥 🍱 ♿ 💡 🍸 💬 🗃 🔊 🔇 👥 🚸 🏗 🧐
    🧪 👔 🩺 🧱 🧑‍💻 💸 🧵 🦺 🥅 💫 ⚰ 🔍 🏷 🌱
    🔗 🔄 📜 🛡
    """.split()
)

SQUASH_SUFFIX = re.compile(r" \(\#\d+\)$")
CONVENTIONAL_PREFIX = re.compile(
    r"^(feat|fix|chore|docs|style|refactor|perf|test|build|ci|revert|hack|wip|hotfix)"
    r"(\([^)]*\))?!?:\s"
)
COLON_PREFIX = re.compile(r"^[A-Za-z][\w'\-]*(\s+[\w'\-]+){0,4}:(?!//)")

MAX_SUBJECT_LEN = 100


def normalize(text):
    return text.replace("\ufe0f", "").strip()


def landing_subject(pr_title, pr_number):
    """The master subject a squash merge produces from a PR title.

    The merge appends `` (#N)`` to the title, and the push guard measures the
    master subject with that suffix: the 96-character title of #109 passed the
    PR lint and was then rejected on master at 103 characters.
    """
    return normalize(SQUASH_SUFFIX.sub("", normalize(pr_title))) + " (#%d)" % pr_number


def check_subject(raw):
    """Return None if the subject complies, otherwise a human-readable reason."""
    subject = normalize(raw)

    if subject.startswith('Revert "'):
        return None

    matched = None
    for emoji in sorted(GITMOJIS, key=len, reverse=True):
        if subject.startswith(emoji):
            matched = emoji
            break
    if matched is None:
        return "must start with a whitelisted gitmoji (gitmoji.dev set, see AGENTS.md \u00a72)"

    summary = subject[len(matched):]
    if not summary.startswith(" ") or summary.startswith("  "):
        return "exactly one space required between gitmoji and summary"

    summary = summary.strip()
    summary = SQUASH_SUFFIX.sub("", summary)
    if not summary:
        return "empty summary"

    if len(subject) > MAX_SUBJECT_LEN:
        counted = " including the squash suffix" if SQUASH_SUFFIX.search(subject) else ""
        return "subject longer than %d characters%s, keep it to one concise sentence" % (
            MAX_SUBJECT_LEN, counted)

    if not summary.isascii():
        return "summary must be English (printable ASCII, no CJK)"

    if not (summary[0].isupper() or summary[0].isdigit()):
        return "summary must start with a capital letter"

    if not summary.endswith(".") or summary.endswith(".."):
        return "summary must end with exactly one '.'"

    if CONVENTIONAL_PREFIX.match(summary):
        return "conventional-commit prefix is forbidden; write one plain sentence"

    if COLON_PREFIX.match(summary):
        return "colon-prefix shape ('Topic phrase: details') is forbidden; write the whole change as one sentence"

    return None


def collect_range(commit_range, check_merges):
    """Yield (sha, subject) pairs for commits in a git range."""
    out = git("log", "--no-merges", "--pretty=%H%x1f%s", commit_range)
    for line in out.splitlines():
        if line.strip():
            sha, subject = line.split("\x1f", 1)
            yield sha, subject
    if check_merges:
        out = git("log", "--merges", "--pretty=%H%x1f%s", commit_range)
        for line in out.splitlines():
            if line.strip():
                sha, subject = line.split("\x1f", 1)
                yield sha, subject


def git(*args):
    result = subprocess.run(
        ["git", *args],
        capture_output=True,
        text=True,
        encoding="utf-8",
        check=True,
    )
    return result.stdout


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--subject", help="validate a single subject line")
    group.add_argument("--range", dest="commit_range", help="validate commits in a git range")
    parser.add_argument(
        "--pr-number",
        type=int,
        metavar="N",
        help="with --subject: validate a PR title as the squash merge lands it on "
             "master, i.e. with the ' (#N)' suffix appended",
    )
    parser.add_argument(
        "--check-merges",
        action="store_true",
        help="with --range: also lint merge-commit subjects",
    )
    args = parser.parse_args()
    if args.pr_number is not None and args.subject is None:
        parser.error("--pr-number applies to --subject only")

    failures = []
    if args.subject is not None:
        subject = args.subject
        if args.pr_number is not None:
            subject = landing_subject(args.subject, args.pr_number)
        reason = check_subject(subject)
        if reason:
            failures.append(("(subject)", subject, reason))
        checked = subject
    else:
        checked = None
        try:
            commits = list(collect_range(args.commit_range, args.check_merges))
        except subprocess.CalledProcessError:
            # A force push removes the range's left side from every ref, so a
            # fresh checkout (the push-guard runner) cannot resolve it. Lint
            # the pushed tip on its own instead of crashing: it is the commit
            # that now sits on the branch.
            tip = args.commit_range.partition("..")[2] or "HEAD"
            print("NOTE: cannot resolve range %r (force push?); linting only the tip %s"
                  % (args.commit_range, tip))
            sha, subject = git("log", "-1", "--pretty=%H%x1f%s", tip).rstrip("\n").split("\x1f", 1)
            commits = [(sha, subject)]
        for sha, subject in commits:
            reason = check_subject(subject)
            if reason:
                failures.append((sha[:9], subject, reason))

    if failures:
        for sha, subject, reason in failures:
            print("FAIL %s %s" % (sha, subject))
            print("     -> %s" % reason)
        print(
            "\n%d violation(s). Format: <gitmoji> <Capitalized English one-sentence "
            "summary ending with a period.>  See AGENTS.md \u00a72." % len(failures)
        )
        return 1

    if args.subject is not None:
        print("OK as it lands on master: %s" % checked if args.pr_number is not None else "OK")
    else:
        print("OK, all commits comply.")
    return 0


if __name__ == "__main__":
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except AttributeError:
            pass
    sys.exit(main())
