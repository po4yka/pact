#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""PreToolUse hook: ask the user before an agent changes a protected path.

Protected paths hold the cross-platform test vectors and the pinned
cryptographic profiles (ARCHITECTURE.md §4.5, CRYPTOGRAPHY.md §3 and §15).
They change only with the approval of the user, so the hook returns the
"ask" decision. It does not deny: the user can approve a correct change.

The hook reads the hook payload of Claude Code on stdin. It checks the file
path of Edit, Write, MultiEdit, and NotebookEdit, and the command text of
Bash. A Bash command that names a protected path in any form gets the "ask"
decision, because the hook cannot prove that the command only reads.

If the payload cannot be read, the hook also returns "ask". An agent tool
call that the hook cannot classify is not silently allowed. A path in a
linked worktree (.claude/worktrees/<name>/protocol/...) is protected too.

Limit: if python3 is missing, the hook command fails, and Claude Code
continues the tool call. The hook protects against agent mistakes; it is
not a security boundary.
"""

from __future__ import annotations

import json
import os
import sys
from pathlib import Path
from typing import Any

PROTECTED_PREFIXES: tuple[str, ...] = (
    "protocol/vectors/",
    "protocol/profiles/",
)

WORKTREES_PREFIX: str = ".claude/worktrees/"

FILE_TOOLS: frozenset[str] = frozenset({"Edit", "Write", "MultiEdit", "NotebookEdit"})
PATH_KEYS: tuple[str, ...] = ("file_path", "notebook_path", "path")

REASON_PROTECTED: str = (
    "{path} is a protected Pact path. Test vectors and pinned profiles change "
    "only with the approval of the user (CRYPTOGRAPHY.md §3 and §15, AGENTS.md "
    "invariant 4). Approve only if you asked for this change."
)
REASON_UNREADABLE: str = (
    "The protected-path hook could not read the tool call ({error}). "
    "Approve only if the call does not change protocol/vectors/ or protocol/profiles/."
)


def project_root() -> Path:
    env_root = os.environ.get("CLAUDE_PROJECT_DIR")
    if env_root:
        return Path(env_root).resolve()
    return Path(__file__).resolve().parents[2]


def repo_relative(raw_path: str, cwd: str | None, root: Path) -> str | None:
    """Return the path relative to the project root in lower case, or None outside it.

    A path in a linked worktree under .claude/worktrees/<name>/ is returned
    relative to that worktree, so the same rule applies there.
    """
    candidate = Path(raw_path).expanduser()
    if not candidate.is_absolute():
        candidate = Path(cwd or root) / candidate
    # resolve() follows symbolic links, so a link into a protected folder is caught.
    resolved = candidate.resolve(strict=False)
    # The default macOS file system ignores case. Compare the whole path in
    # lower case, the project root included.
    folded = resolved.as_posix().casefold()
    base = root.as_posix().casefold().rstrip("/") + "/"
    if not folded.startswith(base):
        return None
    relative = folded[len(base):]
    if relative.startswith(WORKTREES_PREFIX):
        _, _, relative = relative[len(WORKTREES_PREFIX):].partition("/")
    return relative


def is_protected(relative: str) -> bool:
    folded = relative.rstrip("/") + "/"
    return any(folded.startswith(prefix) for prefix in PROTECTED_PREFIXES)


def protected_file_path(tool_input: dict[str, Any], cwd: str | None, root: Path) -> str | None:
    for key in PATH_KEYS:
        value = tool_input.get(key)
        if isinstance(value, str) and value:
            relative = repo_relative(value, cwd, root)
            if relative is not None and is_protected(relative):
                return relative
    return None


def protected_command(command: str) -> str | None:
    folded = command.casefold().replace("\\", "/")
    for prefix in PROTECTED_PREFIXES:
        if prefix.rstrip("/") in folded:
            return prefix
    return None


def ask(reason: str) -> None:
    json.dump(
        {
            "hookSpecificOutput": {
                "hookEventName": "PreToolUse",
                "permissionDecision": "ask",
                "permissionDecisionReason": reason,
            }
        },
        sys.stdout,
    )
    sys.stdout.write("\n")


def decide(payload: Any, root: Path) -> str | None:
    """Return the reason to ask, or None when the call does not touch a protected path."""
    if not isinstance(payload, dict):
        return REASON_UNREADABLE.format(error="the payload is not an object")
    tool_name = payload.get("tool_name")
    tool_input = payload.get("tool_input")
    if not isinstance(tool_name, str) or not isinstance(tool_input, dict):
        return REASON_UNREADABLE.format(error="tool_name or tool_input is missing")
    cwd = payload.get("cwd") if isinstance(payload.get("cwd"), str) else None

    if tool_name in FILE_TOOLS:
        if not any(isinstance(tool_input.get(key), str) and tool_input.get(key) for key in PATH_KEYS):
            return REASON_UNREADABLE.format(error=f"{tool_name} has no file path")
        path = protected_file_path(tool_input, cwd, root)
        return REASON_PROTECTED.format(path=path) if path else None
    if tool_name == "Bash":
        command = tool_input.get("command")
        if not isinstance(command, str):
            return REASON_UNREADABLE.format(error="the Bash command is missing")
        prefix = protected_command(command)
        return REASON_PROTECTED.format(path=prefix) if prefix else None
    return None


def main() -> int:
    try:
        payload = json.load(sys.stdin)
    except Exception as error:  # noqa: BLE001 - any read failure asks; it never allows silently
        ask(REASON_UNREADABLE.format(error=type(error).__name__))
        return 0
    try:
        reason = decide(payload, project_root())
    except Exception as error:  # noqa: BLE001 - an unexpected error must not allow the call silently
        reason = REASON_UNREADABLE.format(error=type(error).__name__)
    if reason is not None:
        ask(reason)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
