#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Resolve the conflicts of string catalogs that two branches changed.

.gitattributes turns the line merge off for *.xcstrings, so Git stops on each
catalog that both sides changed. Git reads that file from the checkout: use
`git rebase origin/main`, which checks out main first. Then run:

    python3 tools/merge_xcstrings.py

It merges the three versions of each file by key and by language, writes the
file in its own JSON style, and stages it. Exit status: 0 on success, 1 when
a text needs a decision: both sides changed it in different ways, or one side
translated an English text that the other side changed. Then the tool names each
such text, writes all other translations, and does not stage the file. Correct
the named texts in the file and stage it with `git add`; do not run the tool
again for it. Standard library only (Python 3.9 or later).
"""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

MISSING = object()


def only_adds_languages(base: object, side: object) -> bool:
    """Whether a side changed a key only by new translations."""
    if not isinstance(base, dict) or not isinstance(side, dict):
        return False
    before, after = base.get("localizations", {}), side.get("localizations", {})
    same = all(after.get(tag) == unit for tag, unit in before.items())
    return same and {**side, "localizations": before} == {**base, "localizations": before}


def translates_a_changed_text(base: dict, ours: dict, theirs: dict) -> bool:
    """Whether one side changed the English text and the other side translated the old one."""
    return any(
        changed.get("en") != base.get("en") and any(tag != "en" and unit != base.get(tag) for tag, unit in other.items())
        for changed, other in ((ours, theirs), (theirs, ours))
    )


def merge(base: object, ours: object, theirs: object, conflicts: list[str], path: tuple[str, ...] = ()) -> object:
    """Join both sides. At a conflict, keep `ours` and add the path to `conflicts`.

    A text that one side removed and the other only translated is gone. One
    language of one key is the unit: two versions of it are not mixed. The
    languages are in the order of their tags, as Xcode writes them.
    """
    if ours == theirs or theirs == base:
        return ours
    if ours == base:
        return theirs
    if path[-2:-1] == ("strings",) and MISSING in (ours, theirs):
        if only_adds_languages(base, theirs if ours is MISSING else ours):
            print(f"merge_xcstrings: removed text, translation dropped: {path[-1]}", file=sys.stderr)
            return MISSING
    atomic = path[-2:-1] == ("localizations",)
    if not atomic and isinstance(ours, dict) and isinstance(theirs, dict):
        base = base if isinstance(base, dict) else {}
        if path[-1:] == ("localizations",) and translates_a_changed_text(base, ours, theirs):
            conflicts.append(" / ".join((*path, "en")))
        merged = {}
        for key in [*ours, *(key for key in theirs if key not in ours)]:
            value = merge(*(side.get(key, MISSING) for side in (base, ours, theirs)), conflicts, (*path, key))
            if value is not MISSING:
                merged[key] = value
        return dict(sorted(merged.items())) if path[-1:] == ("localizations",) else merged
    conflicts.append(" / ".join(path))
    return ours


def unique(pairs: list[tuple[str, object]]) -> dict[str, object]:
    """Refuse a duplicate key, which json.loads drops without an error."""
    result = dict(pairs)
    if len(result) != len(pairs):
        raise ValueError(f"a duplicate key in {sorted(key for key, _ in pairs)[:3]}")
    return result


def merge_text(base: str, ours: str, theirs: str, conflicts: list[str]) -> str:
    sides = (json.loads(text, object_pairs_hook=unique) if text else {} for text in (base, ours, theirs))
    merged = merge(*sides, conflicts)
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
        conflicts: list[str] = []
        try:
            if not ours or not theirs:
                raise ValueError("one side deleted the file")
            text = merge_text(base, ours, theirs, conflicts)
        except ValueError as error:
            print(f"merge_xcstrings: {name}: {error}", file=sys.stderr)
            failed = True
            continue
        (root / name).write_text(text, encoding="utf-8")
        if conflicts:
            for conflict in conflicts:
                print(f"merge_xcstrings: {name}: conflict at {conflict}", file=sys.stderr)
            failed = True
            continue
        git("-C", str(root), "add", "--", name)
        print(f"merged {name}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
