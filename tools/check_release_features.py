#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Release feature check of docs/STATIC-ANALYSIS.md §3.5.

A test feature (test RNG, test profiles) MUST NOT be in a release build
(INVARIANTS.md, invariant 10). A test feature is a Cargo feature whose name
starts with `test-`.

The release artifact is the `pact-ffi` library. The packaging scripts build
it with its default features. The script asks `cargo tree` for each package
in the normal dependency graph of `pact-ffi` on each target, with the
features that Cargo enables, and fails when a feature name starts with
`test-`. Build and development dependencies are not part of the artifact.
Cargo resolves features without regard to the profile, so the result is the
same for the release profile.

The trial path of ADR-038 MUST NOT be in a release build either
(ARCHITECTURE.md §18.2). The script also fails when the graph contains the
package `pact-trial` or `hpke`, or a package with the feature `trial`.
The test cases in `pact-test-vectors` must also stay out of this graph.

Exit status: 0 when no test feature and no trial part is enabled, 1 when one
is enabled, 2 when `cargo tree` fails or its output cannot be read. Standard library only
(Python 3.9 or later).
"""

from __future__ import annotations

import subprocess
import sys
from collections.abc import Iterable, Sequence
from dataclasses import dataclass

RELEASE_PACKAGE: str = "pact-ffi"
TEST_FEATURE_PREFIX: str = "test-"
TRIAL_FEATURE: str = "trial"
BLOCKED_PACKAGES: frozenset[str] = frozenset({"pact-trial", "hpke", "pact-test-vectors"})
SEPARATOR: str = "|"

CARGO_TREE: tuple[str, ...] = (
    "cargo",
    "tree",
    "--locked",
    "--package",
    RELEASE_PACKAGE,
    "--edges",
    "normal",
    "--target",
    "all",
    "--prefix",
    "none",
    "--format",
    "{p}" + SEPARATOR + "{f}",
)


class CheckError(Exception):
    """The script cannot read the dependency graph. The check fails closed."""


@dataclass(frozen=True)
class Finding:
    package: str
    feature: str

    def __str__(self) -> str:
        if not self.feature:
            return f"{self.package}: test or trial package is in the release graph"
        if self.feature == TRIAL_FEATURE:
            return f"{self.package}: trial feature `{self.feature}` is enabled"
        return f"{self.package}: test feature `{self.feature}` is enabled"


def parse_tree(text: str) -> list[tuple[str, list[str]]]:
    """Return (package, features) for each line of the `cargo tree` output."""
    entries: list[tuple[str, list[str]]] = []
    for number, line in enumerate(text.splitlines(), start=1):
        if not line.strip():
            continue
        package, separator, features = line.rpartition(SEPARATOR)
        if not separator or not package.strip():
            raise CheckError(f"line {number} of cargo tree has no separator: {line!r}")
        names = [name for name in features.strip().split(",") if name]
        entries.append((package.strip(), names))
    if not entries:
        raise CheckError("cargo tree gave no package")
    return entries


def find_test_features(entries: Iterable[tuple[str, Sequence[str]]]) -> list[Finding]:
    """Return each enabled test or trial feature and blocked package once.

    A test feature has a name that starts with `test-`. A package from
    `BLOCKED_PACKAGES` gives a finding with an empty feature.
    """
    findings: set[Finding] = set()
    for package, features in entries:
        if package.split(" ", 1)[0] in BLOCKED_PACKAGES:
            findings.add(Finding(package, ""))
        for feature in features:
            if feature.startswith(TEST_FEATURE_PREFIX) or feature == TRIAL_FEATURE:
                findings.add(Finding(package, feature))
    return sorted(findings, key=lambda item: (item.package, item.feature))


def run_cargo_tree() -> str:
    try:
        result = subprocess.run(
            CARGO_TREE, capture_output=True, text=True, check=False
        )
    except OSError as error:
        raise CheckError(f"cannot run cargo: {error}") from error
    if result.returncode != 0:
        raise CheckError(f"cargo tree failed:\n{result.stderr.strip()}")
    return result.stdout


def main(argv: Sequence[str]) -> int:
    if len(argv) > 1:
        print("usage: python3 tools/check_release_features.py", file=sys.stderr)
        return 2
    try:
        entries = parse_tree(run_cargo_tree())
    except CheckError as error:
        print(f"check_release_features: {error}", file=sys.stderr)
        return 2
    findings = find_test_features(entries)
    for finding in findings:
        print(finding)
    if findings:
        return 1
    print(f"{len(entries)} packages of {RELEASE_PACKAGE}: no test or trial dependency or feature")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
