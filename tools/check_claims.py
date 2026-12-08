#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Claims check of the Claims rule in docs/INVARIANTS.md and ARCHITECTURE.md §1.3.

Pact never claims absolute security. The script fails when user-facing text
contains an absolute claim. User-facing text is each Android string resource
and each iOS string catalog that git tracks, and each string literal of the
Kotlin and Swift sources under `apps/`. Tests and generated code are out of
scope, and so are documents, because they name the banned claims. The script
cannot judge a sentence: the review must check the claims that it cannot find.

Exit status: 0 on success, 1 when a claim is found, 2 on a git error.
Standard library only (Python 3.9 or later).
"""

from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parent.parent

BANNED = re.compile(
    r"\bunbreakable\b|\bunhackable\b|\bquantum[- ](?:proof|safe)\b"
    r"|\b(?:fraud|a break-in|an attack|forgery) is impossible\b"
    r"|\b(?:100 ?%|completely|totally|perfectly|absolutely) (?:secure|safe)\b"
    r"|\bguaranteed (?:secure|safe)\b|\bmilitary[- ]grade\b"
    r"|\bthe transfer is safe\b|\bcannot be (?:hacked|broken|forged)\b",
    re.IGNORECASE,
)
LITERAL = re.compile(r'"((?:[^"\\]|\\.)*)"')
NOT_UI_PARTS = ("/test/", "/androidTest/", "/generated/", "Tests/", "/PactCoreBindings/")


def is_resource(path: str) -> bool:
    name = PurePosixPath(path).name
    return (name == "strings.xml" and "/res/values" in path) or name.endswith((".xcstrings", ".strings"))


def is_ui_source(path: str) -> bool:
    return path.startswith("apps/") and path.endswith((".kt", ".swift")) and not any(
        part in path for part in NOT_UI_PARTS
    )


def is_user_facing(path: str) -> bool:
    return is_resource(path) or is_ui_source(path)


def findings(path: str, text: str) -> list[str]:
    literals_only = is_ui_source(path)
    return [
        f"{path}:{number}: absolute claim `{match.group(0)}`"
        for number, line in enumerate(text.splitlines(), start=1)
        for part in (LITERAL.findall(line) if literals_only else [line])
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
