#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""SubagentStop hook: log each finished subagent and flag an auditor without a verdict.

The hook only observes. It never blocks and never prints to stdout: a
"block" decision on SubagentStop would keep the subagent running. It always
exits with 0.

Log file: .claude/logs/subagent-stop.log (ignored by git). Each line has the
UTC time, the agent type, the agent ID, and the length of the text of the
last assistant turn (text blocks and tool call inputs).
The hook does not write the message text: a report can quote test data.

The Pact auditors end their report with a line "Verdict: ...". When an
auditor finishes without that line, the hook adds a WARNING line, because
the run probably stopped early (for example at its turn limit). The hook
reads the final message from "last_assistant_message" when the payload has
it. Otherwise it reads the last assistant records of the subagent transcript
("agent_transcript_path"): Claude Code 2.1.332 sends only the transcript.

Disable: PACT_SUBAGENT_LOG=off
"""

from __future__ import annotations

import json
import os
import re
import sys
from datetime import datetime, timezone
from pathlib import Path

AUDITORS: frozenset[str] = frozenset(
    {"unsafe-auditor", "ffi-boundary-auditor", "layer-auditor", "privacy-reviewer", "vector-reviewer"}
)
TRANSCRIPT_TAIL_BYTES = 2 * 1024 * 1024
ASSISTANT_TEXTS_LIMIT = 20
VERDICT_LINE = re.compile(r"^\s*\**Verdict:\**\s*(pass|findings|blocked)\b", re.IGNORECASE | re.MULTILINE)


def project_root() -> Path:
    env_root = os.environ.get("CLAUDE_PROJECT_DIR")
    if env_root:
        return Path(env_root).resolve()
    return Path(__file__).resolve().parents[2]


def _strings(value: object) -> list[str]:
    if isinstance(value, str):
        return [value]
    if isinstance(value, dict):
        return [text for nested in value.values() for text in _strings(nested)]
    if isinstance(value, list):
        return [text for nested in value for text in _strings(nested)]
    return []


def _is_prompt(message: dict) -> bool:
    """True for a user message that starts a turn; False for a tool result."""
    content = message.get("content")
    if isinstance(content, str):
        return True
    if isinstance(content, list):
        return not any(isinstance(block, dict) and block.get("type") == "tool_result" for block in content)
    return False


def transcript_text(path: str, max_bytes: int = TRANSCRIPT_TAIL_BYTES) -> str:
    """Return the text of the last assistant records of a subagent transcript (JSONL).

    The final report can be a text block or the input of a tool call (some
    harnesses hand the report back through a tool), so both count.
    """
    with open(path, "rb") as transcript:
        transcript.seek(0, os.SEEK_END)
        size = transcript.tell()
        transcript.seek(max(0, size - max_bytes))
        tail = transcript.read().decode("utf-8", errors="replace")
    texts: list[str] = []
    for line in tail.splitlines()[::-1]:
        try:
            record = json.loads(line)
        except json.JSONDecodeError:
            continue
        message = record.get("message") if isinstance(record, dict) else None
        if not isinstance(message, dict):
            continue
        if message.get("role") == "user" and texts and _is_prompt(message):
            # Keep only the last assistant turn. An earlier report (for
            # example before a SendMessage continuation) must not count.
            break
        if message.get("role") != "assistant":
            continue
        content = message.get("content")
        for block in content if isinstance(content, list) else [content]:
            if isinstance(block, str):
                texts.append(block)
            elif isinstance(block, dict) and block.get("type") == "text":
                texts.extend(_strings(block.get("text")))
            elif isinstance(block, dict) and block.get("type") == "tool_use":
                texts.extend(_strings(block.get("input")))
        if len(texts) >= ASSISTANT_TEXTS_LIMIT:
            break
    return "\n".join(reversed(texts))


def final_message(payload: dict) -> str:
    message = payload.get("last_assistant_message")
    if isinstance(message, str) and message:
        return message
    transcript = payload.get("agent_transcript_path")
    if isinstance(transcript, str) and transcript:
        try:
            return transcript_text(transcript)
        except OSError:
            return ""
    return ""


def log_lines(payload: dict, now: str) -> list[str]:
    agent_type = str(payload.get("agent_type") or "")
    if not agent_type:
        return []
    agent_id = str(payload.get("agent_id") or "")
    message = final_message(payload)
    lines = [f"{now} agent_type={agent_type} agent_id={agent_id} msg_len={len(message)}"]
    if agent_type in AUDITORS and not VERDICT_LINE.search(message):
        lines.append(f"{now} WARNING {agent_type} finished without a 'Verdict:' line")
    return lines


def main() -> int:
    if os.environ.get("PACT_SUBAGENT_LOG", "on") == "off":
        return 0
    try:
        payload = json.load(sys.stdin)
        if not isinstance(payload, dict):
            return 0
        now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        lines = log_lines(payload, now)
        if lines:
            log_dir = project_root() / ".claude" / "logs"
            log_dir.mkdir(parents=True, exist_ok=True)
            with (log_dir / "subagent-stop.log").open("a", encoding="utf-8") as log:
                log.write("\n".join(lines) + "\n")
    except Exception:  # noqa: BLE001 - an observer hook must never disturb the session
        return 0
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
