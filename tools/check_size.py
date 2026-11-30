#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""File length check of docs/STATIC-ANALYSIS.md §8.2 and §8.3.

The script counts the code lines of each Rust, Kotlin, and Swift file and
fails when a file has more code lines than its limit.

- Limit: 400 code lines; 600 in a test file (§8.1).
- Files: the arguments, or each `.rs`, `.kt`, and `.swift` file that git
  tracks when there are no arguments. Paths are relative to the root of the
  repository. Other suffixes and generated code are skipped.
- Counting (§8.2): blank lines and lines that start with `//` are not counted.
  A block comment is not counted only when `/*` starts a line. Nested block
  comments are followed to the matching `*/`. A line with code and a comment
  is a code line; so is a line with a second `/*` after a closed comment,
  because that `/*` does not start the line. A block comment that is open at
  the end of a file is an error. A line ends at CRLF, CR, or LF only.
- Exception (§8.3): a marker comment in the first ten lines,
  `// check-size: <limit> -- <reason>`. The file must be over its normal limit
  and within the marker limit. A marker on a later line, a second marker, or a
  marker without a reason is an error.

Exit status: 0 when each file passes, 1 when a file fails, 2 on a usage or
git error. Standard library only (Python 3.9 or later).
"""

from __future__ import annotations

import os
import re
import subprocess
import sys
from collections.abc import Iterable, Sequence
from dataclasses import dataclass
from pathlib import PurePosixPath

SOURCE_SUFFIXES: tuple[str, ...] = (".rs", ".kt", ".swift")
LIMIT: int = 400
TEST_LIMIT: int = 600
MARKER_LINES: int = 10

# Build directories. Git normally ignores them; the check skips them also
# when a file in them is tracked or named on the command line. Only the
# directories before the first `src` directory are compared, so a source
# package or module with one of these names is checked.
BUILD_DIRS: frozenset[str] = frozenset({"build", "target", ".build", "DerivedData"})

# Generated UniFFI bindings (§8.2): the Kotlin bindings in `:core:ffi` and the
# generated Swift target of `PactCoreFFI`. `tools/packaging/generate-bindings.sh`
# writes these files.
GENERATED_PREFIXES: tuple[str, ...] = (
    "apps/android/core/ffi/src/main/kotlin/dev/po4yka/pact/core/ffi/generated/",
    "apps/ios/Packages/PactCoreFFI/Sources/PactCoreBindings/",
)

LINE_BREAK = re.compile(r"\r\n|\r|\n")
MARKER_START = re.compile(r"^\s*//\s*check-size:")
MARKER = re.compile(r"^\s*//\s*check-size:\s*(\d+)\s+--\s+(\S.*?)\s*$")


class CheckError(Exception):
    """A file that the script cannot check. The check fails closed."""


@dataclass(frozen=True)
class Marker:
    limit: int
    reason: str


def _skip_block_comment(line: str, start: int, depth: int) -> tuple[int, int]:
    """Follow a block comment from `start`. Return (depth, index after it).

    The depth is the count of open `/*`. The index is meaningful only when the
    depth comes back to 0.
    """
    i = start
    while i < len(line):
        pair = line[i : i + 2]
        if pair == "/*":
            depth += 1
            i += 2
        elif pair == "*/":
            depth -= 1
            i += 2
            if depth == 0:
                return 0, i
        else:
            i += 1
    return depth, i


def split_lines(text: str) -> list[str]:
    """Split at CRLF, CR, or LF, like the Swift and Kotlin compilers.

    `str.splitlines` also splits at characters such as U+2028 that can be in a
    string literal.
    """
    lines = LINE_BREAK.split(text)
    if lines and lines[-1] == "":
        lines.pop()
    return lines


def count_code_lines(text: str) -> int:
    """Count the code lines of a source text with the rules of §8.2."""
    count = 0
    depth = 0
    for line in split_lines(text):
        if depth > 0:
            depth, end = _skip_block_comment(line, 0, depth)
            if depth > 0:
                continue
            rest = line[end:].strip()
        else:
            stripped = line.lstrip()
            if stripped == "" or stripped.startswith("//"):
                continue
            if not stripped.startswith("/*"):
                count += 1
                continue
            depth, end = _skip_block_comment(stripped, 0, 0)
            if depth > 0:
                continue
            rest = stripped[end:].strip()
        if rest != "" and not rest.startswith("//"):
            count += 1
    if depth > 0:
        raise CheckError("block comment is not closed at the end of the file")
    return count


def find_marker(text: str) -> Marker | None:
    """Return the size marker of §8.3, or None. Raise CheckError on a bad marker."""
    marker: Marker | None = None
    for number, line in enumerate(split_lines(text), start=1):
        if not MARKER_START.match(line):
            continue
        if number > MARKER_LINES:
            raise CheckError(
                f"line {number}: the check-size marker must be in the first "
                f"{MARKER_LINES} lines"
            )
        if marker is not None:
            raise CheckError(f"line {number}: second check-size marker")
        match = MARKER.match(line)
        if match is None:
            raise CheckError(
                f"line {number}: bad check-size marker; "
                "the form is '// check-size: <limit> -- <reason>'"
            )
        marker = Marker(limit=int(match.group(1)), reason=match.group(2))
    return marker


def is_test_file(path: str) -> bool:
    """Return True when `path` has the test limit (§8.2). The match has case."""
    parts = PurePosixPath(path).parts
    if parts and parts[-1] == "tests.rs":
        return True
    directories = parts[:-1]
    for index, name in enumerate(directories):
        if name == "tests" or name.endswith("Tests"):
            return True
        under_src = index > 0 and directories[index - 1] == "src"
        if under_src and (name.startswith("test") or name == "androidTest"):
            return True
    return False


def is_excluded(path: str) -> bool:
    """Return True for generated code and build directories (§8.2)."""
    directories = PurePosixPath(path).parts[:-1]
    if "src" in directories:
        directories = directories[: directories.index("src")]
    if any(name in BUILD_DIRS for name in directories):
        return True
    return any(
        path == prefix or path.startswith(prefix.rstrip("/") + "/")
        for prefix in GENERATED_PREFIXES
    )


def check_text(path: str, text: str) -> list[str]:
    """Return the failures of one file. An empty list means the file passes."""
    try:
        marker = find_marker(text)
        lines = count_code_lines(text)
    except CheckError as error:
        return [f"{path}: {error}"]
    normal = TEST_LIMIT if is_test_file(path) else LIMIT
    if marker is None:
        if lines > normal:
            return [f"{path}: {lines} code lines; the limit is {normal}"]
        return []
    if lines <= normal:
        return [
            (
                f"{path}: {lines} code lines are within the normal limit of "
                f"{normal}; remove the check-size marker"
            )
        ]
    if lines > marker.limit:
        return [
            (
                f"{path}: {lines} code lines; the check-size marker permits "
                f"{marker.limit}"
            )
        ]
    return []


def normalize(path: str) -> str:
    if os.path.isabs(path):
        path = os.path.relpath(path)
    return PurePosixPath(path.replace(os.sep, "/")).as_posix()


def tracked_files() -> list[str]:
    patterns = [f"*{suffix}" for suffix in SOURCE_SUFFIXES]
    try:
        result = subprocess.run(
            ["git", "ls-files", "-z", "--", *patterns],
            check=True,
            capture_output=True,
        )
    except (OSError, subprocess.CalledProcessError) as error:
        raise CheckError(f"git ls-files failed: {error}") from error
    return [name for name in result.stdout.decode("utf-8").split("\0") if name]


def select(paths: Iterable[str]) -> list[str]:
    selected = []
    for path in paths:
        path = normalize(path)
        if path.endswith(SOURCE_SUFFIXES) and not is_excluded(path):
            selected.append(path)
    return selected


def main(argv: Sequence[str]) -> int:
    try:
        paths = select(argv if argv else tracked_files())
    except CheckError as error:
        print(f"check_size: {error}", file=sys.stderr)
        return 2
    failures: list[str] = []
    for path in paths:
        try:
            with open(path, encoding="utf-8") as handle:
                text = handle.read()
        except (OSError, UnicodeDecodeError) as error:
            failures.append(f"{path}: cannot read: {error}")
            continue
        failures.extend(check_text(path, text))
    for failure in failures:
        print(failure, file=sys.stderr)
    if failures:
        print(
            f"check_size: {len(failures)} of {len(paths)} files fail "
            "(docs/STATIC-ANALYSIS.md §8)",
            file=sys.stderr,
        )
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
