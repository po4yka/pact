#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Make Android Lint source paths relative to the Git checkout for code scanning."""

import json
from pathlib import Path
from urllib.parse import unquote, urlsplit

ANDROID = Path("apps/android")
REPORTS = Path(__file__).resolve().parents[1] / ANDROID / "app/build/reports"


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


if __name__ == "__main__":
    report = json.loads((REPORTS / "lint-results-release.sarif").read_text(encoding="utf-8"))
    rebase_report(report)
    (REPORTS / "lint-github.sarif").write_text(json.dumps(report) + "\n", encoding="utf-8")
