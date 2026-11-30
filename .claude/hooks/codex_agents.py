#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Generate the Codex agent roles (.codex/agents/<name>.toml) from the Claude Code agents.

The source of each auditor is .claude/agents/<name>.md. This script copies
its name, description, and instructions into a Codex role file, so the two
clients cannot diverge. Do not edit a generated file. Edit the Markdown
file, then run:

    python3 .claude/hooks/codex_agents.py          # write the TOML files
    python3 .claude/hooks/codex_agents.py --check  # exit 1 if a file is stale

test_codex_agents.py runs the check, so a stale file fails the hook tests.

Codex 0.172.0 applies only some keys of a role file: the instructions, the
model settings, feature switches that turn a tool off, and skills that are
turned off. It ignores "sandbox_mode", and a role cannot preload a skill.
Thus the generated file:
- sets sandbox_mode = "read-only" for a Codex version that applies it, and
  a comment says that 0.172.0 ignores it;
- names the skills of the Markdown file in the first line of the
  instructions, because Codex cannot preload them;
- has no tool list and no turn limit: Codex has no such role keys;
- replaces the claim "it has no Edit or Write tool" in the description,
  because a Codex role keeps apply_patch. Codex uses the description to
  choose a role, so the claim must be true there.

The parser reads only the front matter that the Pact agents use: lines
"key: value" and a "skills:" list of "  - item" lines. Other syntax, a
quoted value, and a key that is not in CODEX_KEYS or IGNORED_KEYS are
errors, so a new front matter form is not dropped silently.
"""

from __future__ import annotations

import sys
from pathlib import Path

REPO: Path = Path(__file__).resolve().parents[2]
SOURCE_DIR: Path = REPO / ".claude" / "agents"
TARGET_DIR: Path = REPO / ".codex" / "agents"
# The tag is split in the source: REUSE reads each line that has the whole tag
# as a license declaration, and this line is not one.
SPDX_TAG: str = "SPDX-" "License-Identifier: MPL-2.0"
SPDX_COMMENT: str = f"<!-- {SPDX_TAG} -->"

# Front matter keys that the Codex role uses, and keys that have no Codex equivalent.
CODEX_KEYS: frozenset[str] = frozenset({"name", "description", "skills"})
IGNORED_KEYS: frozenset[str] = frozenset({"tools", "maxTurns", "color"})

CLAUDE_TOOL_CLAIM: str = "it has no Edit or Write tool and its prompt forbids changes"
CODEX_TOOL_CLAIM: str = (
    "in Codex it keeps the apply_patch tool and the sandbox of the parent session, "
    "but its prompt forbids changes"
)


class FrontMatterError(ValueError):
    pass


def split_front_matter(text: str, source: str) -> tuple[dict[str, object], str]:
    """Return the front matter fields and the body of an agent Markdown file."""
    # split("\n"), not splitlines(): splitlines() also splits on other characters
    # (form feed, U+2028), and the join below would change them silently.
    lines = [line.removesuffix("\r") for line in text.split("\n")]
    if not lines or lines[0] != "---":
        raise FrontMatterError(f"{source}: the file does not start with '---'")
    try:
        end = lines.index("---", 1)
    except ValueError as error:
        raise FrontMatterError(f"{source}: the front matter has no closing '---'") from error
    fields: dict[str, object] = {}
    current_list: list[str] | None = None
    for number, line in enumerate(lines[1:end], start=2):
        if line.startswith("  - ") and current_list is not None:
            current_list.append(line[4:].strip())
            continue
        key, separator, value = line.partition(":")
        if not separator or not key or key != key.strip() or " " in key:
            raise FrontMatterError(f"{source}:{number}: unsupported front matter line: {line!r}")
        value = value.strip()
        if key not in CODEX_KEYS | IGNORED_KEYS:
            raise FrontMatterError(f"{source}:{number}: unknown key {key!r}; add it to CODEX_KEYS or IGNORED_KEYS")
        if value[:1] in ("'", '"', "|", ">"):
            raise FrontMatterError(f"{source}:{number}: quoted or block values are not supported")
        if key in fields:
            raise FrontMatterError(f"{source}:{number}: duplicate key {key!r}")
        if value:
            fields[key] = value
            current_list = None
        else:
            current_list = []
            fields[key] = current_list
    body = "\n".join(lines[end + 1:]).strip("\n")
    if body.startswith(SPDX_COMMENT):
        body = body[len(SPDX_COMMENT):].lstrip("\n")
    return fields, body + "\n"


def check_characters(value: str, allowed: str) -> None:
    """Reject a control character that TOML does not permit in a basic string."""
    for character in value:
        if (ord(character) < 0x20 and character not in allowed) or ord(character) == 0x7F:
            raise FrontMatterError(f"the value has the control character U+{ord(character):04X}")


def toml_description(description: str) -> str:
    """Return the Codex description: the Claude Code tool claim is not true in Codex."""
    return description.replace(CLAUDE_TOOL_CLAIM, CODEX_TOOL_CLAIM)


def toml_basic(value: str) -> str:
    check_characters(value, "\t")
    escaped = value.replace("\\", "\\\\").replace('"', '\\"')
    return f'"{escaped}"'


def toml_multiline(value: str) -> str:
    check_characters(value, "\t\n")
    # Escape each backslash and each quote: a multi-line basic string accepts
    # both escapes, and no run of three quotes can then close the string.
    escaped = value.replace("\\", "\\\\").replace('"', '\\"')
    # TOML removes the newline right after the opening quotes.
    return f'"""\n{escaped}"""'


def render(source: Path) -> str:
    fields, body = split_front_matter(source.read_text(encoding="utf-8"), source.name)
    name = fields.get("name")
    description = fields.get("description")
    if not isinstance(name, str) or not isinstance(description, str):
        raise FrontMatterError(f"{source.name}: 'name' and 'description' must be single-line values")
    if name != source.stem:
        raise FrontMatterError(f"{source.name}: the name {name!r} differs from the file name")
    skills = fields.get("skills", [])
    if not isinstance(skills, list):
        raise FrontMatterError(f"{source.name}: 'skills' must be a list")
    description = toml_description(description)
    if "Edit or Write tool" in description:
        raise FrontMatterError(f"{source.name}: the description claims no Edit or Write tool; that is false in Codex")

    preamble: list[str] = []
    if skills:
        names = ", ".join(f"`{skill}`" for skill in skills)
        preamble.append(
            f"Before you start, load these skills when your skill list names them: {names}. "
            "Codex cannot preload them for you."
        )
    instructions = ("\n".join(preamble) + "\n\n" if preamble else "") + body

    relative_source = source.relative_to(REPO).as_posix()
    return "\n".join(
        [
            f"# {SPDX_TAG}",
            f"# Generated from {relative_source} by .claude/hooks/codex_agents.py. Do not edit.",
            f"name = {toml_basic(name)}",
            f"description = {toml_basic(description)}",
            "# Codex 0.172.0 ignores sandbox_mode in a role file: the subagent keeps the",
            "# sandbox of the parent session. The instructions forbid changes.",
            'sandbox_mode = "read-only"',
            f"developer_instructions = {toml_multiline(instructions)}",
            "",
        ]
    )


def expected_files() -> dict[Path, str]:
    return {TARGET_DIR / f"{source.stem}.toml": render(source) for source in sorted(SOURCE_DIR.glob("*.md"))}


def main(argv: list[str] | None = None) -> int:
    check = "--check" in (sys.argv[1:] if argv is None else argv)
    expected = expected_files()
    stale = [path for path, text in expected.items() if not path.is_file() or path.read_text(encoding="utf-8") != text]
    generated = {path.name for path in expected}
    extra = sorted(path for path in TARGET_DIR.glob("*.toml") if path.name not in generated) if TARGET_DIR.is_dir() else []
    if check:
        for path in stale:
            print(f"stale: {path.relative_to(REPO)}", file=sys.stderr)
        for path in extra:
            print(f"no source in .claude/agents/: {path.relative_to(REPO)}", file=sys.stderr)
        return 1 if stale or extra else 0
    TARGET_DIR.mkdir(parents=True, exist_ok=True)
    for path in stale:
        path.write_text(expected[path], encoding="utf-8")
        print(f"wrote {path.relative_to(REPO)}")
    for path in extra:
        print(f"no source in .claude/agents/ (not removed): {path.relative_to(REPO)}", file=sys.stderr)
    return 1 if extra else 0


if __name__ == "__main__":
    raise SystemExit(main())
