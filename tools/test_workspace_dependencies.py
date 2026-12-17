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
    def test_runs_deny_then_vet_with_the_root_store_and_keeps_a_failure(self) -> None:
        with mock.patch.object(workspace_dependencies.subprocess, "call", side_effect=[3, 0]) as call:
            status = workspace_dependencies.check(workspace_dependencies.ROOT, ())
        self.assertEqual(status, 3)
        deny, vet = (args.args[0] for args in call.call_args_list)
        self.assertEqual(deny[:4], ["cargo", "deny", "--locked", "--config"])
        self.assertEqual(vet, ["cargo", "vet", "--locked", "--store-path", str(workspace_dependencies.STORE)])


if __name__ == "__main__":
    unittest.main()
