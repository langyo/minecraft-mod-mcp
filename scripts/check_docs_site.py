"""Check a Lagrange build of docs/guides before it is published or trusted.

Usage: python scripts/check_docs_site.py <site-dir> [<docs-root>]

The site directory is what ``lagrange build --src docs/guides --out <dir>``
wrote. The docs root defaults to ``docs/guides`` next to this script's
repository and is only read for ``lagrange.toml`` (the expected languages)
and for its list of directories.

What is refused:
- a build that did not finish (no readable ``build_status.json``, or one with
  ``ok: false``);
- a language listed in ``lagrange.toml`` that is missing from the output, and
  a directory under the docs root that is missing from ``[languages] order``:
  the engine drops a directory whose name is not spelled exactly as in that
  list, and only warns;
- a language book without its three pages (index, AI-TOOLS, CLI) or without
  its own ``<html lang="...">``;
- missing translations;
- a link to a section of the same page whose target is missing from the
  rendered page: headings are rendered without an ``id``, so a Markdown link
  to a heading is dead on the site unless the page carries an explicit anchor
  (``<a id="..."></a>`` on its own line in front of the heading);
- a broken link. The language-switcher line at the top of every guide
  (``../<lang>/AI-TOOLS.md`` and friends) is excluded: the engine verifies
  links as pages of the *current* language, so it reports each of them, while
  in the output the language books are sibling directories and the rewritten
  ``../<lang>/<page>.html`` resolves in the browser.

Exit status is non-zero when anything is refused. Contributor and CI tooling:
end users never need this script.
"""
from __future__ import annotations

import html
import json
import os
import re
import sys
import tomllib
from urllib.parse import unquote

PAGES = ("index.html", "AI-TOOLS.html", "CLI.html")
QUOTED_ID = re.compile(r"""(?<![\w-])id=(['"])([^'"]+)\1""")
QUOTED_FRAGMENT = re.compile(r"""href=(['"])#([^'"]+)\1""")


def fail(problems: list[str], message: str) -> None:
    problems.append(message)


def main(argv: list[str]) -> int:
    if len(argv) < 2 or len(argv) > 3:
        print(__doc__.strip(), file=sys.stderr)
        return 2
    site = os.path.abspath(argv[1])
    script_dir = os.path.dirname(os.path.abspath(__file__))
    docs_root = os.path.abspath(argv[2]) if len(argv) == 3 else os.path.normpath(
        os.path.join(script_dir, "..", "docs", "guides"))
    problems: list[str] = []

    status_path = os.path.join(site, "build_status.json")
    if not os.path.isfile(status_path):
        print(f"no build_status.json under {site} — the engine did not finish", file=sys.stderr)
        return 1
    try:
        with open(status_path, encoding="utf-8") as fh:
            status = json.load(fh)
        with open(os.path.join(docs_root, "lagrange.toml"), "rb") as fh:
            expected = tomllib.load(fh)["languages"]["order"]
    except (OSError, ValueError, KeyError, TypeError) as exc:
        print(f"unreadable build output or docs root ({exc})", file=sys.stderr)
        return 1
    if not isinstance(status, dict) or not isinstance(expected, list):
        print("build_status.json or [languages] order has an unexpected shape", file=sys.stderr)
        return 1

    if status.get("ok") is not True:
        fail(problems, f"build_status.json says ok={status.get('ok')!r}: {status.get('error')!r}")

    built = status.get("langs", [])
    for lang in expected:
        if lang not in built:
            fail(problems, f"language {lang!r} is configured but was not built (built: {built})")
    for lang in built:
        if lang not in expected:
            fail(problems, f"language {lang!r} was built but is not in lagrange.toml (built: {built})")
    for name in sorted(os.listdir(docs_root)):
        if os.path.isdir(os.path.join(docs_root, name)) and name not in expected:
            fail(problems, f"directory {name}/ is not in [languages] order, so the engine drops it")

    for lang in expected:
        for page in PAGES:
            path = os.path.join(site, lang, page)
            if not os.path.isfile(path):
                fail(problems, f"{lang}/{page} was not written")
                continue
            with open(path, encoding="utf-8") as fh:
                body = fh.read()
            if not re.search(rf'<html\s+lang=["\']{re.escape(lang)}["\']', body):
                fail(problems, f"{lang}/{page} is not a {lang} shell page")
            # The engine exempts pure fragments from its own link check.
            ids = {html.unescape(unquote(value)) for _, value in QUOTED_ID.findall(body)}
            for _, value in QUOTED_FRAGMENT.findall(body):
                if html.unescape(unquote(value)) not in ids:
                    fail(problems, f"in-page link in {lang}/{page} has no target on the page: #{value}")
    if not os.path.isfile(os.path.join(site, "index.html")):
        fail(problems, "the language-negotiating root index.html was not written")

    for missing in status.get("missing_translations", []):
        fail(problems, f"{missing.get('document_id')} is missing translations for {missing.get('missing')}")

    # The switcher row links to the same page of a sibling language. Exclude
    # exactly those: a link to a language or page that does not exist stays a
    # real broken link.
    sibling = {f"../{other}/{name}": other for other in expected for name in ("README.md", "AI-TOOLS.md", "CLI.md")}
    reported = len(status.get("broken_links", []))
    broken = 0
    for link in status.get("broken_links", []):
        target_lang = sibling.get(link.get("href", ""))
        if target_lang is not None and target_lang != link.get("lang"):
            continue
        broken += 1
        fail(problems, f"broken link in {link.get('lang')}/{link.get('page')}: {link.get('href')!r} -> {link.get('target')!r}")

    print(f"ok={status.get('ok')} pages={status.get('pages')} langs={built} broken_links={broken}"
          f" ({reported - broken} language-switcher links not counted)")
    if problems:
        for problem in problems:
            print("  FAIL", problem, file=sys.stderr)
        # on stdout too, so a reader of stdout alone is not misled by the line above
        print(f"documentation site is incomplete: {len(problems)} problem(s), listed on stderr")
        return 1
    print("documentation site is complete")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
