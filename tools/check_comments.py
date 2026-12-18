#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Comment ban of docs/STATIC-ANALYSIS.md §6.7, with a ratchet.

The script finds the comments in each source and configuration file that git
tracks and fails when a file has more comment lines than its budget in
`tools/comment_budget.json`. A file that is not in the budget has a budget of
0. A file with fewer comment lines than its budget also fails, so the budget
only goes down: run `--update` to write the lower counts.

Exempt comments do not count:
- Documentation comments: `///`, `//!`, `/** */`, `/*! */`, and Python
  docstrings (which are strings).
- License lines with `SPDX-`, and the change notice of an Apache-2.0 file.
- A Rust `SAFETY:` comment, which Clippy requires before each `unsafe` block.
- Tool directives: `swiftlint:`, `swift-tools-version`, `check-size:`,
  `noqa`, `type: ignore`, `shellcheck`, `zizmor:`, `#:schema`, `REUSE-Ignore`.
- The reason of a suppression (§1, rule 3): a comment on the line of a
  suppression or directly above it, and each comment in `_typos.toml`.
- The version comment of a GitHub Action that is pinned by its commit SHA
  (§1, rule 5).
- The reason of a workflow permission above the minimum: a comment at the
  end of a `<scope>: write` line in `.github/workflows/`, which
  `zizmor --persona=pedantic` requires.

Usage: `check_comments.py` checks; `--list [files]` prints each counted
comment; `--update` writes the budget and refuses to raise an entry.
Exit status: 0 on success, 1 when a check fails, 2 on a usage or git error.
Standard library only (Python 3.9 or later).
"""

from __future__ import annotations

import io
import json
import re
import subprocess
import sys
import tokenize
from collections.abc import Iterator, Sequence
from dataclasses import dataclass
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parent.parent
BUDGET_FILE = ROOT / "tools" / "comment_budget.json"

C_STYLE = {".rs", ".swift", ".kt", ".kts", ".go", ".h"}
HASH_STYLE = {".sh", ".toml", ".yml", ".yaml", ".pro", ".properties"}
SUFFIXES = C_STYLE | HASH_STYLE | {".py", ".xml"}

SKIP_PREFIXES: tuple[str, ...] = (
    "apps/android/core/ffi/bindings/src/main/kotlin/dev/po4yka/pact/core/ffi/generated/",
    "apps/ios/Packages/PactCoreFFI/Sources/PactCoreBindings/",
    "apps/ios/Packages/PactCoreFFI/Headers/PactCoreRustFFI/",
    "apps/android/core/ffi/bindings/src/debug/kotlin/dev/po4yka/pact/core/ffi/generated/",
    "apps/ios/Packages/PactCoreFFI/Sources/PactTrialBindings/",
    "apps/ios/Packages/PactCoreFFI/Headers/PactTrialRustFFI/",
    "supply-chain/",
    "fuzz/supply-chain/",
    "tools/compatibility/approval-exchange/supply-chain/",
    "apps/android/gradle/wrapper/",
)
SKIP_NAMES = {"verification-metadata.xml", "gradlew"}

DIRECTIVE = re.compile(
    r"SPDX-|swiftlint:|swift-tools-version|check-size:|noqa|type: ignore"
    r"|REUSE-Ignore|shellcheck |zizmor:|^#:schema|\(Apache-2\.0, see REUSE\.toml\)"
)
SUPPRESSION = re.compile(
    r"@Suppress|#!?\[(allow|expect)\(|swiftlint:disable|<issue |<ignore "
    r"|tools:ignore|-dontwarn|noqa|zizmor:|id = \"RUSTSEC-"
)
PINNED_ACTION = re.compile(r"uses:\s*\S+@[0-9a-f]{40}\b")
WRITE_PERMISSION = re.compile(r"^\s*[a-z-]+:\s*write\s*#\s*\S")
WORKFLOWS = ".github/workflows/"
REASON_FILES = {"_typos.toml"}


class CheckError(Exception):
    """A file that the script cannot read. The check fails closed."""


@dataclass(frozen=True)
class Comment:
    line: int
    text: str
    doc: bool = False
    trailing: bool = False


def _c_style(src: str, suffix: str) -> Iterator[Comment]:
    i, n, line = 0, len(src), 1
    code_on_line = False
    while i < n:
        ch = src[i]
        if ch == "\n":
            line, code_on_line = line + 1, False
            i += 1
        elif src.startswith("//", i):
            end = src.find("\n", i)
            end = n if end == -1 else end
            text = src[i:end]
            doc = (text.startswith("///") and not text.startswith("////")) or text.startswith("//!")
            yield Comment(line, text.strip(), doc, code_on_line)
            i = end
        elif src.startswith("/*", i):
            start_line, depth, j = line, 1, i + 2
            doc = (src.startswith("/**", i) and not src.startswith("/**/", i)) or src.startswith("/*!", i)
            while j < n and depth:
                if src.startswith("/*", j) and suffix != ".go":
                    depth, j = depth + 1, j + 2
                elif src.startswith("*/", j):
                    depth, j = depth - 1, j + 2
                else:
                    j += 1
            if depth:
                raise CheckError(f"line {start_line}: block comment is not closed")
            for k, text in enumerate(src[i:j].split("\n")):
                yield Comment(start_line + k, text.strip(), doc, code_on_line and k == 0)
            line += src.count("\n", i, j)
            i = j
        elif ch == '"' or (ch in "r#b" and suffix in (".rs", ".swift") and re.match(r'(b?r)?#*"', src[i:i + 40])):
            i, line = _skip_string(src, i, line, suffix)
            code_on_line = True
        elif ch == "'" and suffix in (".rs", ".kt", ".kts"):
            m = re.match(r"'(\\.[^']{0,9}|[^\\'\n])'", src[i:i + 14])
            i += len(m.group(0)) if m else 1
            code_on_line = True
        else:
            code_on_line = code_on_line or not ch.isspace()
            i += 1


def _skip_string(src: str, i: int, line: int, suffix: str) -> tuple[int, int]:
    m = re.match(r'(b?r)?(#*)("""|")', src[i:i + 40])
    if not m:
        return i + 1, line
    raw, hashes, quote = m.group(1), m.group(2), m.group(3)
    if suffix == ".rs" and hashes and not raw:
        return i + 1, line
    close = quote + hashes
    j = i + len(m.group(0))
    while j < len(src):
        if src[j] == "\\" and not raw:
            j += 2
            continue
        if src.startswith(close, j):
            j += len(close)
            break
        if src[j] == "\n" and quote == '"' and suffix != ".rs":
            break
        j += 1
    return j, line + src.count("\n", i, j)


def _hash_style(src: str, suffix: str) -> Iterator[Comment]:
    heredoc: str | None = None
    for no, raw in enumerate(src.split("\n"), 1):
        if heredoc is not None:
            if raw.strip() == heredoc:
                heredoc = None
            continue
        if no == 1 and raw.startswith("#!"):
            continue
        quote, code, escaped = "", False, False
        for k, ch in enumerate(raw):
            if quote:
                if escaped:
                    escaped = False
                elif ch == "\\" and quote == '"':
                    escaped = True
                elif ch == quote:
                    quote = ""
            elif ch in "'\"" and suffix != ".pro":
                quote, code = ch, True
            elif ch == "#" and (k == 0 or raw[k - 1] in " \t"):
                if suffix != ".properties" or not code:
                    yield Comment(no, raw[k:].strip(), False, code)
                break
            elif not ch.isspace():
                code = True
        if suffix == ".sh":
            m = re.search(r"<<-?\s*['\"]?(\w+)['\"]?", raw.split("#")[0])
            heredoc = m.group(1) if m else None


def _python(src: str) -> Iterator[Comment]:
    try:
        tokens = list(tokenize.generate_tokens(io.StringIO(src).readline))
    except (tokenize.TokenError, SyntaxError) as exc:
        raise CheckError(str(exc)) from exc
    code_lines = {t.start[0] for t in tokens if t.type not in (
        tokenize.COMMENT, tokenize.NL, tokenize.NEWLINE, tokenize.INDENT, tokenize.DEDENT)}
    for t in tokens:
        if t.type == tokenize.COMMENT and not (t.start[0] == 1 and t.string.startswith("#!")):
            yield Comment(t.start[0], t.string.strip(), False, t.start[0] in code_lines)


def _xml(src: str) -> Iterator[Comment]:
    for m in re.finditer(r"<!--.*?-->", src, re.DOTALL):
        first = src.count("\n", 0, m.start()) + 1
        before = src[src.rfind("\n", 0, m.start()) + 1:m.start()]
        for k, text in enumerate(m.group(0).split("\n")):
            yield Comment(first + k, text.strip(), False, bool(before.strip()) and k == 0)


def comments(path: str, src: str) -> list[Comment]:
    suffix = PurePosixPath(path).suffix
    if suffix in C_STYLE:
        return list(_c_style(src, suffix))
    if suffix in HASH_STYLE:
        return list(_hash_style(src, suffix))
    if suffix == ".py":
        return list(_python(src))
    return list(_xml(src))


def counted(path: str, src: str) -> list[Comment]:
    """Return the comments of `path` that the ban counts."""
    lines = src.split("\n")
    found = [c for c in comments(path, src) if not c.doc]
    by_line = {c.line for c in found}
    out: list[Comment] = []
    unit: list[Comment] = []

    def flush() -> None:
        if not unit:
            return
        nxt = unit[-1].line
        while nxt < len(lines) and (nxt + 1 in by_line or not lines[nxt].strip()):
            nxt += 1
        following = lines[nxt] if nxt < len(lines) else ""
        exempt = (
            PurePosixPath(path).name in REASON_FILES
            or unit[0].text.lstrip("/# ").startswith("SAFETY:")
            or bool(SUPPRESSION.search(following))
        )
        if not exempt:
            out.extend(c for c in unit if not DIRECTIVE.search(c.text))
        unit.clear()

    for c in found:
        code_line = lines[c.line - 1]
        if c.trailing:
            permission = path.startswith(WORKFLOWS) and bool(WRITE_PERMISSION.match(code_line))
            if not (
                DIRECTIVE.search(c.text) or SUPPRESSION.search(code_line) or PINNED_ACTION.search(code_line)
                or permission
            ):
                out.append(c)
            continue
        if unit and c.line != unit[-1].line + 1:
            flush()
        unit.append(c)
    flush()
    return sorted(out, key=lambda c: c.line)


def tracked_files() -> list[str]:
    try:
        result = subprocess.run(["git", "ls-files", "-z"], cwd=ROOT, check=True, capture_output=True)
    except (OSError, subprocess.CalledProcessError) as exc:
        raise CheckError(f"git ls-files failed: {exc}") from exc
    return [p for p in result.stdout.decode().split("\0") if p and in_scope(p)]


def in_scope(path: str) -> bool:
    p = PurePosixPath(path)
    return p.suffix in SUFFIXES and p.name not in SKIP_NAMES and not path.startswith(SKIP_PREFIXES)


def count_all(paths: Sequence[str]) -> dict[str, list[Comment]]:
    result: dict[str, list[Comment]] = {}
    for path in paths:
        try:
            src = (ROOT / path).read_text(encoding="utf-8")
            found = counted(path, src)
        except (OSError, UnicodeDecodeError, CheckError) as exc:
            raise CheckError(f"{path}: {exc}") from exc
        if found:
            result[path] = found
    return result


def load_budget() -> dict[str, int]:
    try:
        data = json.loads(BUDGET_FILE.read_text(encoding="utf-8"))
    except FileNotFoundError:
        return {}
    except (OSError, ValueError) as exc:
        raise CheckError(f"{BUDGET_FILE.name}: {exc}") from exc
    if not isinstance(data, dict) or not all(isinstance(v, int) and v > 0 for v in data.values()):
        raise CheckError(f"{BUDGET_FILE.name}: expected an object of positive counts")
    return data


def check(found: dict[str, list[Comment]], budget: dict[str, int]) -> list[str]:
    errors = []
    for path in sorted(set(found) | set(budget)):
        have, allowed = len(found.get(path, [])), budget.get(path, 0)
        if have > allowed:
            first = found[path][0]
            errors.append(f"{path}: {have} comment lines, budget {allowed} "
                          f"(first at line {first.line}: {first.text[:60]})")
        elif have < allowed:
            errors.append(f"{path}: {have} comment lines, budget {allowed}; "
                          f"run `python3 tools/check_comments.py --update` to lower it")
    return errors


def main(argv: Sequence[str]) -> int:
    args = list(argv)
    mode = args.pop(0) if args and args[0] in ("--list", "--update") else "--check"
    try:
        if mode == "--list":
            paths = [p for p in args if in_scope(p)] if args else tracked_files()
            for path, items in count_all(paths).items():
                for c in items:
                    print(f"{path}:{c.line}: {c.text}")
            return 0
        if args:
            print("usage: check_comments.py [--list [files] | --update]", file=sys.stderr)
            return 2
        found, budget = count_all(tracked_files()), load_budget()
        if mode == "--update":
            raised = [p for p, items in found.items() if len(items) > budget.get(p, 0)]
            if raised:
                print("refusing to raise the budget of:\n  " + "\n  ".join(raised), file=sys.stderr)
                return 1
            new = {p: len(items) for p, items in sorted(found.items())}
            BUDGET_FILE.write_text(json.dumps(new, indent=2) + "\n", encoding="utf-8")
            return 0
        errors = check(found, budget)
    except CheckError as exc:
        print(f"check_comments: {exc}", file=sys.stderr)
        return 2
    for error in errors:
        print(error, file=sys.stderr)
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
