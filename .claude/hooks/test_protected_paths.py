# SPDX-License-Identifier: MPL-2.0
"""Tests of the protected-path hook. Run: python3 -m unittest discover -s .claude/hooks -v"""

from __future__ import annotations

import io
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


def run_hook(stdin: str, root: Path, *args: str) -> dict | None:
    env = dict(os.environ, CLAUDE_PROJECT_DIR=str(root))
    result = subprocess.run(
        [sys.executable, str(HOOK), *args], input=stdin, capture_output=True, text=True, env=env, check=False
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


def patch(*lines: str) -> str:
    return "\n".join(("*** Begin Patch", *lines, "*** End Patch")) + "\n"


class CodexApplyPatchTests(unittest.TestCase):
    """The Codex apply_patch payload: {"tool_name": "apply_patch", "tool_input": {"command": <patch>}}."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name).resolve()
        (self.root / "protocol" / "vectors").mkdir(parents=True)
        (self.root / "docs").mkdir()

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def decide(self, command: object, cwd: str | None = None) -> str | None:
        payload = {
            "tool_name": "apply_patch",
            "tool_input": {"command": command},
            "cwd": cwd or str(self.root),
            "turn_id": "t1",
        }
        return hook.decide(payload, self.root)

    # Positive cases: the hook refuses.
    def test_add_file_in_vectors_refuses(self) -> None:
        self.assertIsNotNone(self.decide(patch("*** Add File: protocol/vectors/a.json", "+{}")))

    def test_update_file_in_profiles_refuses(self) -> None:
        reason = self.decide(patch("*** Update File: protocol/profiles/p.toml", "@@", "-a", "+b"))
        self.assertIsNotNone(reason)
        self.assertIn("protocol/profiles/p.toml", reason)

    def test_delete_file_in_vectors_refuses(self) -> None:
        self.assertIsNotNone(self.decide(patch("*** Delete File: protocol/vectors/old.cbor")))

    def test_move_into_vectors_refuses(self) -> None:
        command = patch("*** Update File: docs/a.md", "*** Move to: protocol/vectors/a.md", "@@", "-a", "+b")
        self.assertIsNotNone(self.decide(command))

    def test_move_out_of_vectors_refuses(self) -> None:
        command = patch("*** Update File: protocol/vectors/a.md", "*** Move to: docs/a.md", "@@", "-a", "+b")
        self.assertIsNotNone(self.decide(command))

    def test_second_file_in_vectors_refuses(self) -> None:
        command = patch("*** Add File: docs/a.md", "+a", "*** Add File: protocol/vectors/b.json", "+{}")
        self.assertIsNotNone(self.decide(command))

    def test_absolute_upper_case_dot_dot_path_refuses(self) -> None:
        raw = str(self.root).swapcase() + "/docs/../Protocol/Vectors/a.json"
        self.assertIsNotNone(self.decide(patch(f"*** Add File: {raw}", "+{}")))

    def test_relative_path_from_subdirectory_refuses(self) -> None:
        cwd = str(self.root / "docs")
        self.assertIsNotNone(self.decide(patch("*** Add File: ../protocol/vectors/a.json", "+{}"), cwd=cwd))

    def test_worktree_path_refuses(self) -> None:
        self.assertIsNotNone(self.decide(patch("*** Add File: .claude/worktrees/w1/protocol/profiles/p.toml", "+x")))

    def test_indented_marker_refuses(self) -> None:
        self.assertIsNotNone(self.decide(patch("  *** Add File: protocol/vectors/a.json", "+{}")))

    def test_symlink_into_vectors_refuses(self) -> None:
        (self.root / "docs" / "link").symlink_to(self.root / "protocol" / "vectors")
        self.assertIsNotNone(self.decide(patch("*** Add File: docs/link/a.json", "+{}")))

    def test_patch_without_file_line_refuses(self) -> None:
        self.assertIsNotNone(self.decide(patch("+just text")))

    def test_missing_patch_text_refuses(self) -> None:
        self.assertIsNotNone(self.decide(None))

    def test_codex_bash_naming_vectors_refuses(self) -> None:
        payload = {"tool_name": "Bash", "tool_input": {"command": "rm protocol/vectors/a.json"}, "turn_id": "t1"}
        self.assertIsNotNone(hook.decide(payload, self.root))

    def test_codex_bash_heredoc_apply_patch_refuses(self) -> None:
        command = "apply_patch <<'EOF'\n" + patch("*** Add File: protocol/profiles/p.toml", "+x") + "EOF\n"
        payload = {"tool_name": "Bash", "tool_input": {"command": command}, "turn_id": "t1"}
        self.assertIsNotNone(hook.decide(payload, self.root))

    # Negative cases: the hook stays silent.
    def test_other_file_is_silent(self) -> None:
        self.assertIsNone(self.decide(patch("*** Update File: docs/ARCHITECTURE.md", "@@", "-a", "+b")))

    def test_similar_prefix_is_silent(self) -> None:
        self.assertIsNone(self.decide(patch("*** Add File: protocol/vectors-notes.md", "+a")))

    def test_path_outside_root_is_silent(self) -> None:
        self.assertIsNone(self.decide(patch("*** Add File: /tmp/protocol/vectors/a.json", "+a")))

    def test_marker_text_in_added_content_is_silent(self) -> None:
        # An added line starts with "+", so a marker inside the content is not a file line.
        self.assertIsNone(self.decide(patch("*** Add File: docs/a.md", "+*** Add File: protocol/vectors/a.json")))

    def test_move_between_other_files_is_silent(self) -> None:
        command = patch("*** Update File: docs/a.md", "*** Move to: docs/b.md", "@@", "-a", "+b")
        self.assertIsNone(self.decide(command))

    def test_codex_bash_without_protected_path_is_silent(self) -> None:
        payload = {"tool_name": "Bash", "tool_input": {"command": "git diff --stat"}, "turn_id": "t1"}
        self.assertIsNone(hook.decide(payload, self.root))

    def test_codex_bash_in_protected_workdir_refuses(self) -> None:
        # Codex sends the workdir of the shell call as cwd.
        payload = {"tool_name": "Bash", "tool_input": {"command": "rm a.json"}, "cwd": str(self.root / "protocol/vectors")}
        self.assertIsNotNone(hook.decide(payload, self.root, codex=True))

    def test_codex_bash_in_other_workdir_is_silent(self) -> None:
        payload = {"tool_name": "Bash", "tool_input": {"command": "rm a.json"}, "cwd": str(self.root / "docs")}
        self.assertIsNone(hook.decide(payload, self.root, codex=True))

    def test_claude_bash_workdir_is_not_checked(self) -> None:
        # Claude Code behavior stays as before: only the command text counts.
        payload = {"tool_name": "Bash", "tool_input": {"command": "ls"}, "cwd": str(self.root / "protocol/vectors")}
        self.assertIsNone(hook.decide(payload, self.root))

    def test_patch_paths_lists_each_marker(self) -> None:
        command = patch(
            "*** Add File: a",
            "+x",
            "*** Delete File: b",
            "*** Update File: c",
            "*** Move to: d",
        )
        self.assertEqual(hook.patch_paths(command), ["a", "b", "c", "d"])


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


class LinkedWorktreeTests(unittest.TestCase):
    """Codex mode in a linked worktree also protects the paths of the main checkout."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.main = Path(self.tmp.name).resolve() / "pact"
        (self.main / ".git" / "worktrees" / "w1").mkdir(parents=True)
        (self.main / "protocol" / "vectors").mkdir(parents=True)
        self.worktree = self.main / ".claude" / "worktrees" / "w1"
        (self.worktree / "docs").mkdir(parents=True)
        (self.worktree / ".git").write_text(f"gitdir: {self.main}/.git/worktrees/w1\n", encoding="utf-8")

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def decide(self, raw_path: str, other_roots: tuple[Path, ...]) -> str | None:
        payload = {
            "tool_name": "apply_patch",
            "tool_input": {"command": patch(f"*** Add File: {raw_path}", "+x")},
            "cwd": str(self.worktree),
        }
        return hook.decide(payload, self.worktree, codex=True, other_roots=other_roots)

    def test_main_checkout_of_linked_worktree(self) -> None:
        self.assertEqual(hook.main_checkout(self.worktree), self.main)

    def test_relative_gitdir_is_resolved(self) -> None:
        (self.worktree / ".git").write_text("gitdir: ../../../.git/worktrees/w1\n", encoding="utf-8")
        self.assertEqual(hook.main_checkout(self.worktree), self.main)

    def test_main_checkout_itself_has_none(self) -> None:
        self.assertIsNone(hook.main_checkout(self.main))

    def test_submodule_gitdir_has_none(self) -> None:
        (self.worktree / ".git").write_text(f"gitdir: {self.main}/.git/modules/m\n", encoding="utf-8")
        self.assertIsNone(hook.main_checkout(self.worktree))

    def test_absolute_main_path_refuses(self) -> None:
        raw = str(self.main / "protocol/vectors/a.json")
        self.assertIsNone(self.decide(raw, ()))  # the gap without the main checkout
        self.assertIsNotNone(self.decide(raw, (self.main,)))

    def test_relative_main_path_refuses(self) -> None:
        self.assertIsNotNone(self.decide("../../../protocol/vectors/a.json", (self.main,)))

    def test_other_main_path_is_silent(self) -> None:
        self.assertIsNone(self.decide(str(self.main / "docs/a.md"), (self.main,)))

    def run_main(self, stdin: str, *args: str) -> str:
        # main() with the script root moved into the temporary worktree.
        saved = (hook.project_root, sys.stdin, sys.stdout)
        hook.project_root = lambda codex=False: self.worktree
        sys.stdin, sys.stdout = io.StringIO(stdin), io.StringIO()
        try:
            hook.main(list(args))
            return sys.stdout.getvalue()
        finally:
            hook.project_root, sys.stdin, sys.stdout = saved

    def test_main_adds_main_checkout_in_codex_mode(self) -> None:
        stdin = json.dumps(
            {
                "tool_name": "apply_patch",
                "tool_input": {"command": patch(f"*** Add File: {self.main}/protocol/vectors/a.json", "+x")},
                "cwd": str(self.worktree),
            }
        )
        output = self.run_main(stdin, "--codex")
        self.assertEqual(json.loads(output)["hookSpecificOutput"]["permissionDecision"], "deny")
        # Claude Code mode is unchanged: it does not add the main checkout.
        self.assertEqual(self.run_main(stdin), "")


class CodexProcessTests(unittest.TestCase):
    """The hook as a Codex process (--codex): "deny" with a reason, never "ask".

    In Codex mode the root is the location of the script, so the payload cwd is
    the repository that contains the hook. CLAUDE_PROJECT_DIR points to an
    unrelated folder to prove that Codex mode ignores it.
    """

    REPO = HOOK.parents[2]

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.other = Path(self.tmp.name).resolve()

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def payload(self, tool: str, command: str) -> str:
        return json.dumps(
            {
                "hook_event_name": "PreToolUse",
                "tool_name": tool,
                "tool_input": {"command": command},
                "cwd": str(self.REPO),
                "turn_id": "t1",
            }
        )

    def assert_deny(self, output: dict | None) -> str:
        self.assertIsNotNone(output)
        decision = output["hookSpecificOutput"]
        self.assertEqual(decision["hookEventName"], "PreToolUse")
        self.assertEqual(decision["permissionDecision"], "deny")
        self.assertIn("/hooks", decision["permissionDecisionReason"])
        # The Claude Code sentence "Approve only if ..." contradicts a denial.
        self.assertNotIn("Approve only", decision["permissionDecisionReason"])
        return decision["permissionDecisionReason"]

    def test_protected_patch_returns_deny_json(self) -> None:
        stdin = self.payload("apply_patch", patch("*** Add File: protocol/vectors/probe.txt", "+x"))
        reason = self.assert_deny(run_hook(stdin, self.other, "--codex"))
        self.assertIn("protocol/vectors/probe.txt", reason)

    def test_protected_bash_returns_deny_json(self) -> None:
        stdin = self.payload("Bash", "touch protocol/profiles/probe.txt")
        self.assert_deny(run_hook(stdin, self.other, "--codex"))

    def test_malformed_json_returns_deny(self) -> None:
        self.assert_deny(run_hook("{not json", self.other, "--codex"))

    def test_unprotected_patch_prints_nothing(self) -> None:
        stdin = self.payload("apply_patch", patch("*** Add File: scratch-probe/control.txt", "+x"))
        self.assertIsNone(run_hook(stdin, self.other, "--codex"))

    def test_unprotected_bash_prints_nothing(self) -> None:
        self.assertIsNone(run_hook(self.payload("Bash", "ls docs"), self.other, "--codex"))

    @unittest.skipIf(hook.main_checkout(REPO) is None, "the tests do not run in a linked worktree")
    def test_main_checkout_path_from_worktree_returns_deny(self) -> None:
        main = hook.main_checkout(self.REPO)
        stdin = self.payload("apply_patch", patch(f"*** Add File: {main}/protocol/vectors/probe.txt", "+x"))
        self.assert_deny(run_hook(stdin, self.other, "--codex"))

    def test_codex_mode_ignores_claude_project_dir(self) -> None:
        # Without --codex the root comes from CLAUDE_PROJECT_DIR, so the repository path is outside it.
        stdin = self.payload("apply_patch", patch("*** Add File: protocol/vectors/probe.txt", "+x"))
        self.assertIsNone(run_hook(stdin, self.other))
        self.assert_deny(run_hook(stdin, self.other, "--codex"))


if __name__ == "__main__":
    unittest.main()
