# SPDX-License-Identifier: MPL-2.0
"""Tests of tools/check_release_features.py."""

from __future__ import annotations

import unittest
from unittest import mock

import check_release_features as crf


class ParseTreeTest(unittest.TestCase):
    def test_packages_and_features(self) -> None:
        text = (
            "anyhow v1.0.105|default,std\n"
            "async-trait v0.1.92 (proc-macro)|\n"
            "pact-types v0.1.0 (/repo/crates/pact-types)|test-rng\n"
        )
        self.assertEqual(
            crf.parse_tree(text),
            [
                ("anyhow v1.0.105", ["default", "std"]),
                ("async-trait v0.1.92 (proc-macro)", []),
                ("pact-types v0.1.0 (/repo/crates/pact-types)", ["test-rng"]),
            ],
        )

    def test_blank_lines_are_skipped(self) -> None:
        self.assertEqual(crf.parse_tree("\nx v1|\n\n"), [("x v1", [])])

    def test_line_without_separator_fails(self) -> None:
        with self.assertRaises(crf.CheckError):
            crf.parse_tree("anyhow v1.0.105 default\n")

    def test_empty_output_fails(self) -> None:
        with self.assertRaises(crf.CheckError):
            crf.parse_tree("")


class FindTestFeaturesTest(unittest.TestCase):
    def test_prefix_match_only(self) -> None:
        findings = crf.find_test_features(
            [
                ("a v1", ["default", "testing", "test-profiles"]),
                ("b v1", ["contest-x", "test-rng"]),
                ("a v1", ["test-profiles"]),
            ]
        )
        self.assertEqual(
            [str(item) for item in findings],
            [
                "a v1: test feature `test-profiles` is enabled",
                "b v1: test feature `test-rng` is enabled",
            ],
        )

    def test_no_findings(self) -> None:
        self.assertEqual(crf.find_test_features([("a v1", ["std"])]), [])

    def test_trial_parts(self) -> None:
        findings = crf.find_test_features(
            [
                ("pact-ffi v0.1.0 (/repo/crates/pact-ffi)", ["default", "trial"]),
                ("pact-trial v0.1.0 (/repo/crates/pact-trial)", []),
                ("pact-test-vectors v0.1.0", []),
                ("hpke v0.15.3", ["alloc"]),
                ("hpke-like v1", ["trials"]),
            ]
        )
        self.assertEqual(
            [str(item) for item in findings],
            [
                "hpke v0.15.3: test or trial package is in the release graph",
                "pact-ffi v0.1.0 (/repo/crates/pact-ffi): trial feature `trial` is enabled",
                "pact-test-vectors v0.1.0: test or trial package is in the release graph",
                "pact-trial v0.1.0 (/repo/crates/pact-trial): test or trial package is in the release graph",
            ],
        )


class MainTest(unittest.TestCase):
    def test_exit_status(self) -> None:
        cases = [
            ("a v1|std\n", 0),
            ("a v1|test-rng\n", 1),
            ("pact-ffi v0.1.0|trial\n", 1),
            ("hpke v0.15.3|\n", 1),
            ("garbage\n", 2),
        ]
        for output, expected in cases:
            with self.subTest(output=output), mock.patch.object(
                crf, "run_cargo_tree", return_value=output
            ), mock.patch("builtins.print"):
                self.assertEqual(crf.main(["x"]), expected)

    def test_cargo_failure_fails_closed(self) -> None:
        error = crf.CheckError("cargo tree failed")
        with mock.patch.object(
            crf, "run_cargo_tree", side_effect=error
        ), mock.patch("builtins.print"):
            self.assertEqual(crf.main(["x"]), 2)

    def test_arguments_are_rejected(self) -> None:
        with mock.patch("builtins.print"):
            self.assertEqual(crf.main(["x", "extra"]), 2)


if __name__ == "__main__":
    unittest.main()
