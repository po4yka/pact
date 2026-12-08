# SPDX-License-Identifier: MPL-2.0
"""Tests of the SubagentStop log hook. Run: python3 -m unittest discover -s .claude/hooks -v"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import subagent_stop_log as hook

HOOK = Path(__file__).resolve().parent / "subagent_stop_log.py"
NOW = "2026-11-30T00:00:00Z"


class LogLineTests(unittest.TestCase):
    def test_line_has_type_id_and_length(self) -> None:
        payload = {"agent_type": "Explore", "agent_id": "a1", "last_assistant_message": "four"}
        self.assertEqual(hook.log_lines(payload, NOW), [f"{NOW} agent_type=Explore agent_id=a1 msg_len=4"])

    def test_message_text_is_not_logged(self) -> None:
        payload = {"agent_type": "Explore", "last_assistant_message": "secret-looking text"}
        self.assertNotIn("secret-looking", hook.log_lines(payload, NOW)[0])

    def test_missing_agent_type_logs_nothing(self) -> None:
        self.assertEqual(hook.log_lines({"agent_id": "x"}, NOW), [])

    def test_codex_payload_without_message_has_length_zero(self) -> None:
        payload = {"hook_event_name": "SubagentStop", "agent_id": "019a-thread", "agent_type": "reviewer",
                   "agent_transcript_path": None, "last_assistant_message": None, "turn_id": "t1"}
        self.assertIn("msg_len=0", hook.log_lines(payload, NOW)[0])


def write_transcript(directory: Path, records: list[dict]) -> str:
    path = directory / "agent.jsonl"
    path.write_text("\n".join(json.dumps(record) for record in records) + "\n", encoding="utf-8")
    return str(path)


def assistant(*blocks: dict) -> dict:
    return {"type": "assistant", "message": {"role": "assistant", "content": list(blocks)}}


class TranscriptTests(unittest.TestCase):
    """Claude Code 2.1.332 sends agent_transcript_path and no last_assistant_message."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def final(self, records: list[dict]) -> str:
        return hook.final_message({"agent_transcript_path": write_transcript(self.dir, records)})

    def test_verdict_in_last_text_block(self) -> None:
        records = [
            {"type": "user", "message": {"role": "user", "content": "audit"}},
            assistant({"type": "text", "text": "No findings.\nVerdict: pass"}),
            {"type": "attachment"},
        ]
        self.assertIn("Verdict: pass", self.final(records))

    def test_verdict_in_tool_call_input(self) -> None:
        records = [assistant({"type": "tool_use", "name": "Handback", "input": {"report": "Findings: 1\nVerdict: findings"}})]
        self.assertIn("Verdict: findings", self.final(records))

    def test_invalid_transcript_line_is_skipped(self) -> None:
        records = [assistant({"type": "text", "text": "I read three files."}), "not json"]
        path = self.dir / "agent.jsonl"
        path.write_text(json.dumps(records[0]) + "\nnot json\n", encoding="utf-8")
        self.assertEqual(hook.final_message({"agent_transcript_path": str(path)}), "I read three files.")

    def test_user_text_with_verdict_does_not_count(self) -> None:
        records = [{"type": "user", "message": {"role": "user", "content": "End with Verdict: pass"}}]
        self.assertEqual(self.final(records), "")

    def test_old_verdict_before_continuation_does_not_count(self) -> None:
        records = [
            assistant({"type": "text", "text": "No findings.\nVerdict: pass"}),
            {"type": "user", "message": {"role": "user", "content": "Continue with the next crate."}},
            assistant({"type": "tool_use", "name": "Read", "input": {"file_path": "crates/x/src/lib.rs"}}),
            {"type": "user", "message": {"role": "user", "content": [{"type": "tool_result", "content": "..."}]}},
            assistant({"type": "text", "text": "I am still reading."}),
        ]
        self.assertNotIn("Verdict", self.final(records))

    def test_verdict_before_tool_result_in_same_turn_counts(self) -> None:
        records = [
            {"type": "user", "message": {"role": "user", "content": "audit"}},
            assistant({"type": "text", "text": "Findings: none.\nVerdict: pass"}),
            assistant({"type": "tool_use", "name": "Handback", "input": {"report": "see above"}}),
            {"type": "user", "message": {"role": "user", "content": [{"type": "tool_result", "content": "ok"}]}},
        ]
        self.assertIn("Verdict: pass", self.final(records))

    def test_missing_transcript_file_gives_empty_text(self) -> None:
        self.assertEqual(hook.final_message({"agent_transcript_path": str(self.dir / "absent.jsonl")}), "")


class ProcessTests(unittest.TestCase):
    def run_hook(self, stdin: str, root: Path, extra_env: dict | None = None) -> subprocess.CompletedProcess:
        env = dict(os.environ, CLAUDE_PROJECT_DIR=str(root), **(extra_env or {}))
        return subprocess.run(
            [sys.executable, str(HOOK)], input=stdin, capture_output=True, text=True, env=env, check=False
        )

    def test_writes_log_and_prints_nothing(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            result = self.run_hook(json.dumps({"agent_type": "reviewer", "agent_id": "z"}), root)
            self.assertEqual(result.returncode, 0)
            self.assertEqual(result.stdout, "")
            log = (root / ".claude/logs/subagent-stop.log").read_text(encoding="utf-8")
            self.assertIn("agent_type=reviewer agent_id=z msg_len=0", log)

    def test_malformed_input_exits_zero(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            result = self.run_hook("{bad", Path(tmp))
            self.assertEqual(result.returncode, 0)
            self.assertEqual(result.stdout, "")

    def test_disabled_writes_nothing(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.run_hook(json.dumps({"agent_type": "Explore"}), root, {"PACT_SUBAGENT_LOG": "off"})
            self.assertFalse((root / ".claude/logs").exists())


if __name__ == "__main__":
    unittest.main()
