# SPDX-License-Identifier: MPL-2.0
"""Unit tests of workspace_dependencies.py."""

from __future__ import annotations

import tomllib
import unittest
from unittest import mock

import workspace_dependencies


class DenyPolicyTest(unittest.TestCase):
    def test_exceptions_go_first_and_keep_the_root_policy(self) -> None:
        root = tomllib.loads((workspace_dependencies.ROOT / "deny.toml").read_text())
        policy = tomllib.loads(workspace_dependencies.deny_policy((("a@1.0.0", "ISC"), ("b@2.0.0", "NCSA")), "test"))
        added = [{"crate": "a@1.0.0", "allow": ["ISC"]}, {"crate": "b@2.0.0", "allow": ["NCSA"]}]
        self.assertEqual(policy["licenses"]["exceptions"], added + root["licenses"]["exceptions"])
        del policy["licenses"]["exceptions"], root["licenses"]["exceptions"]
        self.assertEqual(policy, root)

    def test_unexpected_layout_fails(self) -> None:
        with mock.patch.object(workspace_dependencies.Path, "read_text", return_value='[licenses]\nexceptions = []\n'):
            with self.assertRaisesRegex(ValueError, "for test"):
                workspace_dependencies.deny_policy((("a@1.0.0", "ISC"),), "test")


class CheckTest(unittest.TestCase):
    def test_runs_deny_then_vet_with_the_workspace_store_and_keeps_a_failure(self) -> None:
        with mock.patch.object(workspace_dependencies.subprocess, "call", side_effect=[3, 0]) as call:
            status = workspace_dependencies.check(workspace_dependencies.ROOT, ())
        self.assertEqual(status, 3)
        deny, vet = (args.args[0] for args in call.call_args_list)
        self.assertEqual(deny[:4], ["cargo", "deny", "--locked", "--config"])
        self.assertEqual(vet, ["cargo", "vet", "--locked"])
        self.assertEqual(call.call_args_list[1].kwargs["cwd"], workspace_dependencies.ROOT)


WORKSPACES = (
    workspace_dependencies.ROOT,
    workspace_dependencies.ROOT / "tools" / "compatibility" / "approval-exchange",
    workspace_dependencies.ROOT / "fuzz",
)


class StoreIsolationTest(unittest.TestCase):
    """Each Cargo workspace has its own cargo vet store.

    `cargo vet` without `--locked` drops the records that the current graph
    does not use, so a shared store loses the records of the other workspaces.
    """

    def test_each_workspace_uses_its_default_store(self) -> None:
        for workspace in WORKSPACES:
            with self.subTest(workspace=workspace.name):
                manifest = tomllib.loads((workspace / "Cargo.toml").read_text())
                self.assertIn("workspace", manifest)
                for table in ("workspace", "package"):
                    self.assertNotIn("vet", manifest.get(table, {}).get("metadata", {}))
                for name in ("config.toml", "audits.toml", "imports.lock"):
                    self.assertTrue((workspace / "supply-chain" / name).is_file())

    def test_no_runner_points_vet_at_another_store(self) -> None:
        scripts = [workspace_dependencies.ROOT / "tools" / "workspace_dependencies.py"]
        scripts += [workspace / "check_dependencies.py" for workspace in WORKSPACES[1:]]
        scripts.append(workspace_dependencies.ROOT / ".github" / "workflows" / "rust.yml")
        scripts.append(workspace_dependencies.ROOT / "tools" / "check.py")
        for script in scripts:
            with self.subTest(script=script.name):
                self.assertNotIn("--store-path", script.read_text())


    def test_local_smallvec_audit_requires_the_featureless_graph(self) -> None:
        root = tomllib.loads((workspace_dependencies.ROOT / "deny.toml").read_text())
        self.assertTrue(root["graph"]["all-features"])
        self.assertIn({"crate": "smallvec", "allow": [], "exact": True}, root["bans"]["features"])
        for workspace in WORKSPACES:
            with self.subTest(workspace=workspace.name):
                audits = tomllib.loads((workspace / "supply-chain" / "audits.toml").read_text())
                local = next(a for a in audits["audits"]["smallvec"] if a.get("delta") == "1.16.6 -> 1.16.7")
                self.assertIs(local["importable"], False)
                criteria = "safe-to-run" if workspace.name == "fuzz" else "safe-to-deploy"
                self.assertEqual(local["criteria"], criteria)

    def test_fuzz_store_sets_safe_to_run_for_pact_fuzz(self) -> None:
        config = tomllib.loads((WORKSPACES[2] / "supply-chain" / "config.toml").read_text())
        self.assertEqual(config["policy"]["pact-fuzz"]["criteria"], "safe-to-run")
        root = tomllib.loads((WORKSPACES[0] / "supply-chain" / "config.toml").read_text())
        self.assertNotIn("policy", root)


if __name__ == "__main__":
    unittest.main()
