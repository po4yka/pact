#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Exact pin check of the dependency rule in docs/INVARIANTS.md (Conventions).

The script fails when a dependency can move without a change of the
repository:

- Cargo: each dependency of each `Cargo.toml` that git tracks has an exact
  version (`=x.y.z`, with an optional pre-release or build suffix). The
  `[patch.*]` tables count too. Path and workspace dependencies are skipped. A
  git dependency needs `rev`.
- Agent skills: the repository has no marketplace now. When one is added,
  each marketplace of `.claude/settings.json` has
  `autoUpdate: false`. A GitHub source pins `ref` to a full commit SHA, not a
  tag. A directory source is a local catalog in the repository, and each
  plugin of the catalog pins `sha` to a full commit SHA.

Exit status: 0 on success, 1 when a pin is missing, 2 on a usage or parse
error. Python 3.11 or later (tomllib), standard library only.
"""

from __future__ import annotations

import json
import re
import subprocess
import sys
import tomllib
from collections.abc import Iterator, Mapping
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent.parent
SHA = re.compile(r"^[0-9a-f]{40}$")
EXACT = re.compile(r"^=\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$")
DEPENDENCY_TABLES: tuple[str, ...] = (
    "dependencies",
    "dev-dependencies",
    "dev_dependencies",
    "build-dependencies",
    "build_dependencies",
)


def _dependency_tables(manifest: Mapping[str, Any]) -> Iterator[Mapping[str, Any]]:
    for name in DEPENDENCY_TABLES:
        yield manifest.get(name, {})
    yield manifest.get("workspace", {}).get("dependencies", {})
    for target in manifest.get("target", {}).values():
        for name in DEPENDENCY_TABLES:
            yield target.get(name, {})
    yield from manifest.get("patch", {}).values()


def cargo_findings(path: str, manifest: Mapping[str, Any]) -> list[str]:
    findings: list[str] = []
    for table in _dependency_tables(manifest):
        for name, spec in table.items():
            if isinstance(spec, str):
                version = spec
            elif "path" in spec or spec.get("workspace") is True:
                continue
            elif "git" in spec:
                if not SHA.match(str(spec.get("rev", ""))):
                    findings.append(f"{path}: {name}: a git dependency needs a full `rev`")
                continue
            else:
                version = str(spec.get("version", ""))
            if not EXACT.match(version.strip()):
                findings.append(f"{path}: {name}: version `{version}` is not exact (`=x.y.z`)")
    return findings


def marketplace_findings(settings: Mapping[str, Any], root: Path) -> list[str]:
    findings: list[str] = []
    for name, entry in settings.get("extraKnownMarketplaces", {}).items():
        if entry.get("autoUpdate") is not False:
            findings.append(f".claude/settings.json: {name}: set `autoUpdate` to false")
        source = entry.get("source", {})
        kind = source.get("source")
        if kind == "github":
            if not SHA.match(str(source.get("ref", ""))):
                findings.append(
                    f".claude/settings.json: {name}: `ref` must be a full commit SHA, "
                    f"not `{source.get('ref')}`"
                )
        elif kind == "directory":
            catalog = root / str(source.get("path", "")) / ".claude-plugin" / "marketplace.json"
            if not catalog.is_file():
                findings.append(f".claude/settings.json: {name}: no catalog at {catalog}")
                continue
            for plugin in json.loads(catalog.read_text(encoding="utf-8")).get("plugins", []):
                if not SHA.match(str(plugin.get("source", {}).get("sha", ""))):
                    findings.append(
                        f"{catalog.relative_to(root)}: {plugin.get('name')}: "
                        "`sha` must be a full commit SHA"
                    )
        else:
            findings.append(f".claude/settings.json: {name}: unknown source `{kind}`")
    return findings


def main(argv: list[str]) -> int:
    if argv:
        print("usage: check_pins.py", file=sys.stderr)
        return 2
    try:
        listed = subprocess.run(
            ["git", "ls-files", "--", "Cargo.toml", "*/Cargo.toml"],
            cwd=ROOT, check=True, capture_output=True, text=True,
        ).stdout.split()
        findings: list[str] = []
        for path in listed:
            with (ROOT / path).open("rb") as handle:
                findings += cargo_findings(path, tomllib.load(handle))
        settings = json.loads((ROOT / ".claude" / "settings.json").read_text(encoding="utf-8"))
        findings += marketplace_findings(settings, ROOT)
    except (OSError, subprocess.CalledProcessError, tomllib.TOMLDecodeError, json.JSONDecodeError) as error:
        print(f"check_pins: {error}", file=sys.stderr)
        return 2
    for finding in findings:
        print(finding)
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
