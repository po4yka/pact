#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Resolve the conflicts of string catalogs that two branches changed.

Run it during a merge or a rebase that stops on *.xcstrings files:

    python3 tools/merge_xcstrings.py

It merges the three versions of each file by key and by language, writes the
file in its own JSON style, and stages it. Exit status: 0 on success, 1 when
both sides changed the same text in different ways; then the file stays in
conflict. Standard library only (Python 3.9 or later).
"""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

MISSING = object()


def merge(base: object, ours: object, theirs: object, path: tuple[str, ...] = ()) -> object:
    if ours == theirs or theirs == base:
        return ours
    if ours == base:
        return theirs
    # One language of one key is the unit of a translation: do not mix two versions of it.
    atomic = path[-2:-1] == ("localizations",)
    if not atomic and isinstance(ours, dict) and isinstance(theirs, dict):
        base = base if isinstance(base, dict) else {}
        merged = {}
        for key in [*ours, *(key for key in theirs if key not in ours)]:
            value = merge(*(side.get(key, MISSING) for side in (base, ours, theirs)), path=(*path, key))
            if value is not MISSING:
                merged[key] = value
        # Xcode writes the languages in the order of their tags.
        return dict(sorted(merged.items())) if path[-1:] == ("localizations",) else merged
    raise ValueError(" / ".join(path))


def merge_text(base: str, ours: str, theirs: str) -> str:
    merged = merge(*(json.loads(text) if text else {} for text in (base, ours, theirs)))
    separator = " : " if '" : ' in ours else ": "
    text = json.dumps(merged, indent=2, ensure_ascii=False, separators=(",", separator))
    return text + ("\n" if ours.endswith("\n") else "")


def git(*arguments: str) -> str:
    return subprocess.run(["git", *arguments], check=True, capture_output=True, encoding="utf-8").stdout


def main() -> int:
    root = Path(git("rev-parse", "--show-toplevel").strip())
    failed = False
    for name in git("-C", str(root), "diff", "--name-only", "--diff-filter=U", "-z").split("\0"):
        if not name.endswith(".xcstrings"):
            continue
        stages = {line.split()[2] for line in git("-C", str(root), "ls-files", "-u", "--", name).splitlines()}
        base, ours, theirs = (git("-C", str(root), "show", f":{n}:{name}") if n in stages else "" for n in "123")
        try:
            if not ours or not theirs:
                raise ValueError("one side deleted the file")
            text = merge_text(base, ours, theirs)
        except ValueError as error:
            print(f"merge_xcstrings: {name}: conflict at {error}", file=sys.stderr)
            failed = True
            continue
        (root / name).write_text(text, encoding="utf-8")
        git("-C", str(root), "add", "--", name)
        print(f"merged {name}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
