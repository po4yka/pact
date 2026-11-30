#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Check the length of each Rust, Kotlin, and Swift source file.

docs/STATIC-ANALYSIS.md §8.2 defines the check:

- A file has at most 400 code lines, or 600 in a test file.
- A code line is a line that is not blank and not only a comment.
- A marker comment in the first ten lines permits a larger limit:
  ``// check-size: <limit> -- <reason>``. The marker fails when the file is
  within the normal limit, so it does not stay after the file becomes short.
- Generated code and build directories are excluded.

The script reads the files that git tracks. It uses the Python standard
library only.

Usage: ``python3 tools/check_size.py [path ...]``. Without a path, it checks
each tracked file of the repository.
"""

from __future__ import annotations

import re
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path, PurePosixPath

SOURCE_SUFFIXES = (".rs", ".kt", ".swift")
CODE_LIMIT = 400
TEST_LIMIT = 600
MARKER_LINES = 10
MARKER = re.compile(r"^\s*//\s*check-size:\s*(\d+)\s*--\s*(\S.*)$")

# Generated code (§8.2): the UniFFI bindings and the build directories.
EXCLUDED_PREFIXES = (
    "apps/android/core/ffi/src/main/kotlin/dev/po4yka/pact/core/ffi/generated/",
    "apps/ios/Packages/PactCoreFFI/Sources/PactCoreBindings/",
)
# Build output directories. `build` and `target` are build outputs only outside
# a source directory, so a module named `build` under `src/` is still checked.
TOOL_DIRECTORIES = frozenset({".build", ".gradle", "DerivedData"})
OUTPUT_DIRECTORIES = frozenset({"build", "target"})


class CountError(Exception):
    """The script cannot count the lines of a file."""


@dataclass(frozen=True)
class Finding:
    """One defect of one file."""

    path: str
    message: str

    def __str__(self) -> str:
        return f"{self.path}: {self.message}"


def count_code_lines(text: str) -> int:
    """Return the number of code lines in ``text``.

    A line that starts with ``//`` after leading whitespace is a comment. A
    block comment counts only when ``/*`` starts a line after leading
    whitespace. Nested block comments are followed to the matching ``*/``. A
    line that has code and a comment is a code line.
    """
    depth = 0
    count = 0
    for line in text.splitlines():
        stripped = line.strip()
        if depth == 0:
            if not stripped or stripped.startswith("//"):
                continue
            if not stripped.startswith("/*"):
                count += 1
                continue
            depth, rest = _scan_block(stripped, 0)
            if depth == 0 and rest.strip() and not rest.strip().startswith("//"):
                count += 1
            continue
        depth, rest = _scan_block(stripped, depth)
        if depth == 0 and rest.strip() and not rest.strip().startswith("//"):
            count += 1
    if depth != 0:
        raise CountError("a block comment is not closed at the end of the file")
    return count


def _scan_block(text: str, depth: int) -> tuple[int, str]:
    """Follow block comment delimiters in ``text``.

    Return the depth at the end of the comment part and the text after the
    comment that closes at depth zero.
    """
    index = 0
    while index < len(text):
        pair = text[index : index + 2]
        if pair == "/*":
            depth += 1
            index += 2
        elif pair == "*/" and depth > 0:
            depth -= 1
            index += 2
            if depth == 0:
                return 0, text[index:]
        else:
            index += 1
    return depth, ""


def is_test_file(path: str) -> bool:
    """Return whether ``path`` has the limit of a test file."""
    posix = PurePosixPath(path)
    if posix.name == "tests.rs":
        return True
    parts = posix.parts[:-1]
    for index, part in enumerate(parts):
        if part in ("tests", "Tests") or part.endswith("Tests"):
            return True
        if part == "androidTest" and index > 0 and parts[index - 1] == "src":
            return True
        if part.startswith("test") and index > 0 and parts[index - 1] == "src":
            return True
    return False


def is_excluded(path: str) -> bool:
    """Return whether ``path`` is generated code or a build output."""
    if any(path.startswith(prefix) for prefix in EXCLUDED_PREFIXES):
        return True
    parts = PurePosixPath(path).parts[:-1]
    for index, part in enumerate(parts):
        if part in TOOL_DIRECTORIES:
            return True
        if part in OUTPUT_DIRECTORIES and "src" not in parts[:index]:
            return True
    return False


def check_text(path: str, text: str) -> list[Finding]:
    """Return the defects of one file with the content ``text``."""
    try:
        count = count_code_lines(text)
    except CountError as error:
        return [Finding(path, str(error))]
    normal = TEST_LIMIT if is_test_file(path) else CODE_LIMIT
    limit = normal
    for line in text.splitlines()[:MARKER_LINES]:
        match = MARKER.match(line)
        if match:
            limit = int(match.group(1))
            if count <= normal:
                return [
                    Finding(
                        path,
                        f"has a check-size marker, but its {count} code lines are within "
                        f"the normal limit of {normal}: remove the marker",
                    )
                ]
            break
    if count > limit:
        return [Finding(path, f"has {count} code lines; the limit is {limit}")]
    return []


def tracked_files(root: Path) -> list[str]:
    """Return the source files that git tracks under ``root``."""
    output = subprocess.run(
        ["git", "ls-files", "-z", "--", *[f"*{suffix}" for suffix in SOURCE_SUFFIXES]],
        cwd=root,
        check=True,
        capture_output=True,
    ).stdout
    return sorted(name for name in output.decode("utf-8").split("\0") if name)


def main(arguments: list[str]) -> int:
    """Check the files of ``arguments``, or each tracked file."""
    root = Path(__file__).resolve().parent.parent
    paths = arguments or tracked_files(root)
    findings: list[Finding] = []
    checked = 0
    for path in paths:
        if not path.endswith(SOURCE_SUFFIXES) or is_excluded(path):
            continue
        checked += 1
        text = (root / path).read_text(encoding="utf-8")
        findings.extend(check_text(path, text))
    for finding in findings:
        print(finding, file=sys.stderr)
    if findings:
        return 1
    print(f"check_size: {checked} files are within the limits.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
