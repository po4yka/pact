#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Prepare Android Lint and detekt reports for GitHub code scanning."""

import argparse
import json
from pathlib import Path
from urllib.parse import unquote, urlsplit

ANDROID = Path("apps/android")
ROOT = Path(__file__).resolve().parents[1] / ANDROID


def rebase(location: dict) -> None:
    uri = location.get("uri")
    if not uri or location.get("uriBaseId") not in (None, "%SRCROOT%"):
        return
    path = urlsplit(uri)
    if path.scheme or path.netloc or path.path.startswith("/"):
        return
    if ".." in unquote(path.path).split("/"):
        raise ValueError(f"Path outside the Android project: {uri}")
    prefix = ANDROID.as_posix() + "/"
    location["uri"] = uri if uri.startswith(prefix) else prefix + uri
    location.pop("uriBaseId", None)


def rebase_report(report: dict) -> None:
    """Update the artifact table and all references, including related locations and fixes."""
    def visit(node: object) -> None:
        if isinstance(node, dict):
            if "artifactLocation" in node:
                rebase(node["artifactLocation"])
            for child in node.values():
                visit(child)
        elif isinstance(node, list):
            for child in node:
                visit(child)

    for run in report["runs"]:
        for artifact in run.get("artifacts", []):
            if "location" in artifact:
                rebase(artifact["location"])
        visit(run)


def deduplicate_detekt(report: dict) -> None:
    """Keep the first copy of each identical result within a single SARIF run."""
    for run in report["runs"]:
        seen = set()
        unique = []
        for result in run["results"]:
            key = json.dumps(result, sort_keys=True)
            if key not in seen:
                seen.add(key)
                unique.append(result)
        run["results"] = unique


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--detekt", action="store_true", help="Process detekt instead of Android Lint.")
    if parser.parse_args().detekt:
        directory = ROOT / "build/reports/detekt"
        source, output = "detekt.sarif", "detekt-github.sarif"
        transform = deduplicate_detekt
    else:
        directory = ROOT / "app/build/reports"
        source, output = "lint-results-release.sarif", "lint-github.sarif"
        transform = rebase_report
    report = json.loads((directory / source).read_text(encoding="utf-8"))
    transform(report)
    (directory / output).write_text(json.dumps(report) + "\n", encoding="utf-8")
