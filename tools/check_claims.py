#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Claims check of the Claims rule in docs/INVARIANTS.md and ARCHITECTURE.md §1.3.

Pact never claims absolute security. The banned words of each language are in
tools/languages.json. The script fails when user-facing text
contains an absolute claim. User-facing text is each Android string resource
and each iOS string catalog that git tracks, and each string literal of the
Kotlin and Swift sources under `apps/`. Tests and generated code are out of
scope, and so are documents, because they name the banned claims. The script
cannot judge a sentence: the review must check the claims that it cannot find.

Exit status: 0 on success, 1 when a claim is found, 2 on a git error.
Standard library only (Python 3.9 or later).
"""

from __future__ import annotations

import json
import re
import subprocess
import sys
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parent.parent

# One entry for each language of the applications. A pattern is a Python regular
# expression. `\b` finds no word boundary inside Japanese or Chinese text.
LANGUAGES = json.loads((ROOT / "tools/languages.json").read_text(encoding="utf-8"))
BANNED = re.compile("|".join(p for patterns in LANGUAGES.values() for p in patterns), re.IGNORECASE)
SWIFT_LITERAL = re.compile(r'"""((?:[^\\]|\\.)*?)"""|"((?:[^"\\\n]|\\.)*)"', re.DOTALL)
KOTLIN_LITERAL = re.compile(r'"""(.*?)"""|"((?:[^"\\\n]|\\.)*)"', re.DOTALL)
NOT_UI_PARTS = ("/test/", "/androidTest/", "/generated/", "Tests/", "/PactCoreBindings/", "/PactTrialBindings/")


def is_resource(path: str) -> bool:
    name = PurePosixPath(path).name
    return (name == "strings.xml" and "/res/values" in path) or name.endswith((".xcstrings", ".strings"))


def is_ui_source(path: str) -> bool:
    return path.startswith("apps/") and path.endswith((".kt", ".swift")) and not any(
        part in path for part in NOT_UI_PARTS
    )


def is_user_facing(path: str) -> bool:
    return is_resource(path) or is_ui_source(path)


def parts(path: str, text: str) -> list[tuple[int, str]]:
    if not is_ui_source(path):
        return [(0, text)]
    joined = text.replace("\\\n", " \n") if path.endswith(".swift") else text
    return [
        (literal.start(group), literal.group(group))
        for literal in (SWIFT_LITERAL if path.endswith(".swift") else KOTLIN_LITERAL).finditer(joined)
        for group in (1, 2)
        if literal.group(group) is not None
    ]


def findings(path: str, text: str) -> list[str]:
    return [
        f"{path}:{text.count(chr(10), 0, start + match.start()) + 1}: absolute claim `{' '.join(match.group(0).split())}`"
        for start, part in parts(path, text)
        for match in BANNED.finditer(part)
    ]


def main(argv: list[str]) -> int:
    try:
        paths = argv or subprocess.run(
            ["git", "ls-files"], cwd=ROOT, check=True, capture_output=True, text=True
        ).stdout.splitlines()
    except (OSError, subprocess.CalledProcessError) as error:
        print(f"check_claims: {error}", file=sys.stderr)
        return 2
    found: list[str] = []
    for path in paths:
        if is_user_facing(path) and (ROOT / path).is_file():
            found += findings(path, (ROOT / path).read_text(encoding="utf-8", errors="replace"))
    for line in found:
        print(line)
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
