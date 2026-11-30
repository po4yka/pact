#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""SubagentStop hook: log each finished subagent and flag an auditor without a verdict.

The hook only observes. It never blocks and never prints to stdout: a
"block" decision on SubagentStop would keep the subagent running. It always
exits with 0.

Log file: .claude/logs/subagent-stop.log (ignored by git). Each line has the
UTC time, the agent type, the agent ID, and the length of the last message.
The hook does not write the message text: a report can quote test data.

The Pact auditors end their report with a line "Verdict: ...". When an
auditor finishes without that line, the hook adds a WARNING line, because
the run probably stopped early (for example at its turn limit).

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
VERDICT_LINE = re.compile(r"^\s*\**Verdict:\**\s*(pass|findings|blocked)\b", re.IGNORECASE | re.MULTILINE)


def project_root() -> Path:
    env_root = os.environ.get("CLAUDE_PROJECT_DIR")
    if env_root:
        return Path(env_root).resolve()
    return Path(__file__).resolve().parents[2]


def log_lines(payload: dict, now: str) -> list[str]:
    agent_type = str(payload.get("agent_type") or "")
    if not agent_type:
        return []
    agent_id = str(payload.get("agent_id") or "")
    message = payload.get("last_assistant_message")
    message = message if isinstance(message, str) else ""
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
