#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""PreToolUse hook: ask the user before an agent changes a protected path.

Protected paths hold the cross-platform test vectors and the pinned
cryptographic profiles (ARCHITECTURE.md §4.5, CRYPTOGRAPHY.md §3 and §15).
They change only with the approval of the user, so in Claude Code the hook
returns the "ask" decision. There it does not deny: the user can approve a
correct change. Codex has no "ask" decision; see below.

The hook reads the hook payload of Claude Code on stdin. It checks the file
path of Edit, Write, MultiEdit, and NotebookEdit, and the command text of
Bash. A Bash command that names a protected path in any form gets the "ask"
decision, because the hook cannot prove that the command only reads.

If the payload cannot be read, the hook also returns "ask". An agent tool
call that the hook cannot classify is not silently allowed. A path in a
linked worktree (.claude/worktrees/<name>/protocol/...) is protected too.

Codex (option --codex, registered in .codex/hooks.json): the hook also reads
the Codex payload. It checks each path of an apply_patch call ("*** Add
File:", "*** Update File:", "*** Delete File:", "*** Move to:") and the
command text of Bash. Codex 0.172.0 does not support "ask" in a PreToolUse
hook: it records the hook as failed and runs the tool call. Thus the hook
returns "deny" in Codex. The reason tells the user how to approve. In Codex
mode the project root is the location of this script; CLAUDE_PROJECT_DIR is
ignored, because it can point to a different checkout. When that root is a
linked git worktree, the hook also protects the paths of the main checkout.
Codex sends the workdir of a shell call as "cwd", so a Bash call that runs
in a protected folder is refused too.

Limit: if python3 is missing, the hook command fails, and the agent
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

# The Codex file-edit tool. Its tool_input is {"command": "<patch text>"}.
APPLY_PATCH_TOOL: str = "apply_patch"
# Lines of the apply_patch format that name a file (codex-rs/apply-patch/src/parser.rs).
PATCH_PATH_MARKERS: tuple[str, ...] = (
    "*** Add File: ",
    "*** Update File: ",
    "*** Delete File: ",
    "*** Move to: ",
)

CODEX_FLAG: str = "--codex"

# The approval sentences are for Claude Code, which asks the user. Codex mode
# removes them, because Codex denies the call.
APPROVE_PROTECTED: str = " Approve only if you asked for this change."
APPROVE_UNREADABLE: str = " Approve only if the call does not change protocol/vectors/ or protocol/profiles/."
REASON_PROTECTED: str = (
    "{path} is a protected Pact path. Test vectors and pinned profiles change "
    "only with the approval of the user (CRYPTOGRAPHY.md §3 and §15, AGENTS.md "
    "invariant 4)." + APPROVE_PROTECTED
)
REASON_UNREADABLE: str = "The protected-path hook could not read the tool call ({error})." + APPROVE_UNREADABLE
REASON_CODEX_DENY: str = (
    " Codex hooks cannot ask the user, so the hook denied this call. To approve it, "
    "the user makes the change, or turns this hook off in /hooks for the change "
    "and on again after it."
)


def project_root(codex: bool = False) -> Path:
    env_root = None if codex else os.environ.get("CLAUDE_PROJECT_DIR")
    if env_root:
        return Path(env_root).resolve()
    return Path(__file__).resolve().parents[2]


def main_checkout(root: Path) -> Path | None:
    """Return the main checkout when root is a linked git worktree, else None.

    A linked worktree has a ".git" file with "gitdir: <main>/.git/worktrees/<name>".
    """
    marker = root / ".git"
    if not marker.is_file():
        return None
    try:
        lines = marker.read_text(encoding="utf-8").splitlines()
    except (OSError, UnicodeDecodeError):
        return None
    for line in lines:
        if line.startswith("gitdir:"):
            gitdir = Path(line[len("gitdir:"):].strip())
            if not gitdir.is_absolute():
                gitdir = root / gitdir
            gitdir = gitdir.resolve(strict=False)
            if gitdir.parent.name == "worktrees" and gitdir.parents[1].name == ".git":
                return gitdir.parents[2]
    return None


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


def protected_relative(raw_path: str, cwd: str | None, roots: tuple[Path, ...]) -> str | None:
    """Return the protected path relative to the first root that contains it, or None."""
    for root in roots:
        relative = repo_relative(raw_path, cwd, root)
        if relative is not None and is_protected(relative):
            return relative
    return None


def protected_file_path(tool_input: dict[str, Any], cwd: str | None, roots: tuple[Path, ...]) -> str | None:
    for key in PATH_KEYS:
        value = tool_input.get(key)
        if isinstance(value, str) and value:
            relative = protected_relative(value, cwd, roots)
            if relative is not None:
                return relative
    return None


def patch_paths(patch: str) -> list[str]:
    """Return each file path that an apply_patch text names, in order."""
    paths: list[str] = []
    for line in patch.splitlines():
        stripped = line.strip()
        for marker in PATCH_PATH_MARKERS:
            if stripped.startswith(marker):
                path = stripped[len(marker):].strip()
                if path:
                    paths.append(path)
    return paths


def protected_command(command: str) -> str | None:
    folded = command.casefold().replace("\\", "/")
    for prefix in PROTECTED_PREFIXES:
        if prefix.rstrip("/") in folded:
            return prefix
    return None


def codex_reason(reason: str) -> str:
    """Replace the Claude Code approval sentence with the Codex instruction."""
    for sentence in (APPROVE_PROTECTED, APPROVE_UNREADABLE):
        reason = reason.removesuffix(sentence)
    return reason + REASON_CODEX_DENY


def emit_decision(reason: str, codex: bool = False) -> None:
    """Write the decision: "ask" for Claude Code, "deny" for Codex (it has no "ask")."""
    json.dump(
        {
            "hookSpecificOutput": {
                "hookEventName": "PreToolUse",
                "permissionDecision": "deny" if codex else "ask",
                "permissionDecisionReason": codex_reason(reason) if codex else reason,
            }
        },
        sys.stdout,
    )
    sys.stdout.write("\n")


def decide(payload: Any, root: Path, *, codex: bool = False, other_roots: tuple[Path, ...] = ()) -> str | None:
    """Return the reason to ask, or None when the call does not touch a protected path.

    other_roots are more checkouts whose protected paths count (Codex: the
    main checkout of a linked worktree). codex=True also refuses a Bash call
    whose working directory is in a protected folder.
    """
    if not isinstance(payload, dict):
        return REASON_UNREADABLE.format(error="the payload is not an object")
    tool_name = payload.get("tool_name")
    tool_input = payload.get("tool_input")
    if not isinstance(tool_name, str) or not isinstance(tool_input, dict):
        return REASON_UNREADABLE.format(error="tool_name or tool_input is missing")
    cwd = payload.get("cwd") if isinstance(payload.get("cwd"), str) else None
    roots = (root, *other_roots)

    if tool_name in FILE_TOOLS:
        if not any(isinstance(tool_input.get(key), str) and tool_input.get(key) for key in PATH_KEYS):
            return REASON_UNREADABLE.format(error=f"{tool_name} has no file path")
        path = protected_file_path(tool_input, cwd, roots)
        return REASON_PROTECTED.format(path=path) if path else None
    if tool_name == "Bash":
        command = tool_input.get("command")
        if not isinstance(command, str):
            return REASON_UNREADABLE.format(error="the Bash command is missing")
        prefix = protected_command(command)
        if prefix:
            return REASON_PROTECTED.format(path=prefix)
        # Codex sends the workdir of the shell call as cwd.
        workdir = protected_relative(cwd, None, roots) if codex and cwd else None
        return REASON_PROTECTED.format(path=workdir) if workdir else None
    if tool_name == APPLY_PATCH_TOOL:
        patch = tool_input.get("command")
        if not isinstance(patch, str):
            return REASON_UNREADABLE.format(error="the apply_patch text is missing")
        paths = patch_paths(patch)
        if not paths:
            return REASON_UNREADABLE.format(error="the apply_patch text names no file")
        for raw_path in paths:
            relative = protected_relative(raw_path, cwd, roots)
            if relative is not None:
                return REASON_PROTECTED.format(path=relative)
        return None
    return None


def main(argv: list[str] | None = None) -> int:
    codex = CODEX_FLAG in (sys.argv[1:] if argv is None else argv)
    try:
        payload = json.load(sys.stdin)
    except Exception as error:  # noqa: BLE001 - any read failure asks; it never allows silently
        emit_decision(REASON_UNREADABLE.format(error=type(error).__name__), codex)
        return 0
    try:
        root = project_root(codex)
        main_root = main_checkout(root) if codex else None
        other_roots = (main_root,) if main_root is not None else ()
        reason = decide(payload, root, codex=codex, other_roots=other_roots)
    except Exception as error:  # noqa: BLE001 - an unexpected error must not allow the call silently
        reason = REASON_UNREADABLE.format(error=type(error).__name__)
    if reason is not None:
        emit_decision(reason, codex)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
