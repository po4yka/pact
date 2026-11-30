# SPDX-License-Identifier: MPL-2.0
"""Tests of the protected-path hook. Run: python3 -m unittest discover -s .claude/hooks -v"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import protected_paths as hook

HOOK = Path(__file__).resolve().parent / "protected_paths.py"


def run_hook(stdin: str, root: Path) -> dict | None:
    env = dict(os.environ, CLAUDE_PROJECT_DIR=str(root))
    result = subprocess.run(
        [sys.executable, str(HOOK)], input=stdin, capture_output=True, text=True, env=env, check=False
    )
    assert result.returncode == 0, result.stderr
    return json.loads(result.stdout) if result.stdout.strip() else None


class DecideTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name).resolve()
        (self.root / "protocol" / "vectors").mkdir(parents=True)
        (self.root / "docs").mkdir()

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def edit(self, path: str, tool: str = "Edit", cwd: str | None = None) -> str | None:
        payload = {"tool_name": tool, "tool_input": {"file_path": path}, "cwd": cwd or str(self.root)}
        return hook.decide(payload, self.root)

    # Positive cases: the hook asks.
    def test_absolute_vector_path_asks(self) -> None:
        self.assertIsNotNone(self.edit(str(self.root / "protocol/vectors/sign.cbor")))

    def test_relative_profile_path_asks(self) -> None:
        self.assertIsNotNone(self.edit("protocol/profiles/pact-sign-1.toml", tool="Write"))

    def test_dot_dot_path_asks(self) -> None:
        self.assertIsNotNone(self.edit(str(self.root / "docs/../protocol/vectors/a.json")))

    def test_upper_case_path_asks(self) -> None:
        self.assertIsNotNone(self.edit("Protocol/Vectors/a.json"))

    def test_case_changed_absolute_root_asks(self) -> None:
        # Review finding: only the part after the root was case-folded.
        self.assertIsNotNone(self.edit(str(self.root).swapcase() + "/protocol/vectors/a.json"))

    def test_worktree_vector_path_asks(self) -> None:
        self.assertIsNotNone(self.edit(".claude/worktrees/w1/protocol/profiles/p.toml", tool="Write"))

    def test_worktree_other_path_is_silent(self) -> None:
        self.assertIsNone(self.edit(".claude/worktrees/w1/docs/ARCHITECTURE.md"))

    def test_file_tool_without_path_asks(self) -> None:
        payload = {"tool_name": "Write", "tool_input": {"content": "x"}}
        self.assertIsNotNone(hook.decide(payload, self.root))

    def test_symlink_into_vectors_asks(self) -> None:
        link = self.root / "docs" / "link"
        link.symlink_to(self.root / "protocol" / "vectors")
        self.assertIsNotNone(self.edit(str(link / "a.json")))

    def test_notebook_path_asks(self) -> None:
        payload = {"tool_name": "NotebookEdit", "tool_input": {"notebook_path": "protocol/vectors/n.ipynb"}}
        self.assertIsNotNone(hook.decide(payload, self.root))

    def test_bash_command_naming_vectors_asks(self) -> None:
        payload = {"tool_name": "Bash", "tool_input": {"command": "sed -i '' s/a/b/ protocol/vectors/x.json"}}
        self.assertIsNotNone(hook.decide(payload, self.root))

    def test_bash_backslash_path_asks(self) -> None:
        payload = {"tool_name": "Bash", "tool_input": {"command": "cp a protocol\\profiles\\p.toml"}}
        self.assertIsNotNone(hook.decide(payload, self.root))

    def test_missing_tool_input_asks(self) -> None:
        self.assertIsNotNone(hook.decide({"tool_name": "Edit"}, self.root))

    def test_non_object_payload_asks(self) -> None:
        self.assertIsNotNone(hook.decide([], self.root))

    # Negative cases: the hook stays silent.
    def test_other_repo_path_is_silent(self) -> None:
        self.assertIsNone(self.edit("docs/ARCHITECTURE.md"))

    def test_similar_prefix_is_silent(self) -> None:
        self.assertIsNone(self.edit("protocol/vectors-notes.md"))

    def test_path_outside_root_is_silent(self) -> None:
        self.assertIsNone(self.edit("/tmp/protocol/vectors/a.json"))

    def test_bash_without_protected_path_is_silent(self) -> None:
        payload = {"tool_name": "Bash", "tool_input": {"command": "git status --short"}}
        self.assertIsNone(hook.decide(payload, self.root))

    def test_read_tool_is_silent(self) -> None:
        payload = {"tool_name": "Read", "tool_input": {"file_path": "protocol/vectors/a.json"}}
        self.assertIsNone(hook.decide(payload, self.root))


class ProcessTests(unittest.TestCase):
    """The hook as a process: the JSON on stdout and the exit code."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name).resolve()

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_protected_edit_returns_ask_json(self) -> None:
        stdin = json.dumps({"tool_name": "Write", "tool_input": {"file_path": "protocol/vectors/a.json"}})
        output = run_hook(stdin, self.root)
        self.assertIsNotNone(output)
        decision = output["hookSpecificOutput"]
        self.assertEqual(decision["hookEventName"], "PreToolUse")
        self.assertEqual(decision["permissionDecision"], "ask")
        self.assertIn("protocol/vectors/a.json", decision["permissionDecisionReason"])

    def test_unprotected_edit_prints_nothing(self) -> None:
        stdin = json.dumps({"tool_name": "Edit", "tool_input": {"file_path": "README.md"}})
        self.assertIsNone(run_hook(stdin, self.root))

    def test_malformed_json_returns_ask(self) -> None:
        output = run_hook("{not json", self.root)
        self.assertIsNotNone(output)
        self.assertEqual(output["hookSpecificOutput"]["permissionDecision"], "ask")


if __name__ == "__main__":
    unittest.main()
