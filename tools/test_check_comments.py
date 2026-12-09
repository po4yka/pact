# SPDX-License-Identifier: MPL-2.0
"""Tests of the comment ban. Run: python3 -m unittest discover -s tools -v"""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))

import check_comments as cc

SPDX_TAG = "SPDX-" "License-Identifier: MPL-2.0"


def lines(path: str, src: str) -> list[int]:
    return [c.line for c in cc.counted(path, src)]


class RustTest(unittest.TestCase):
    def test_plain_comments_count_and_docs_do_not(self) -> None:
        src = "// " + SPDX_TAG + "\n/// doc\n//! inner\n// plain\nfn f() {} // trailing\n/** k */\n"
        self.assertEqual(lines("a.rs", src), [4, 5])

    def test_block_comment_counts_each_line_and_nests(self) -> None:
        self.assertEqual(lines("a.rs", "/* a\n/* b */\nc */\nfn f() {}\n"), [1, 2, 3])

    def test_comment_markers_in_strings_and_chars_are_code(self) -> None:
        src = 'let a = "// no";\nlet b = r#"/* "no" // "#;\nlet c = \'"\';\nfn g<\'a>(x: &\'a str) {} // yes\n'
        self.assertEqual(lines("a.rs", src), [4])

    def test_safety_unit_is_exempt(self) -> None:
        src = "// SAFETY: the pointer is valid\n// for the whole call.\nunsafe { f() }\n// counted\n"
        self.assertEqual(lines("a.rs", src), [4])

    def test_suppression_reason_above_or_on_the_line_is_exempt(self) -> None:
        src = "// The reason.\n\n#[allow(clippy::x)]\nfn f() {}\n#[expect(dead_code)] // reason\nfn g() {}\n"
        self.assertEqual(lines("a.rs", src), [])

    def test_unclosed_block_comment_fails_closed(self) -> None:
        with self.assertRaises(cc.CheckError):
            cc.counted("a.rs", "/* open\nfn f() {}\n")


class OtherLanguageTest(unittest.TestCase):
    def test_kotlin_raw_string_and_suppress(self) -> None:
        src = 'val s = """\n// no\n"""\n// why\n@Suppress("X")\nfun f() {}\n// yes\n'
        self.assertEqual(lines("A.kt", src), [7])

    def test_swift_directives_are_exempt(self) -> None:
        src = "// swift-tools-version:6.2\n// swiftlint:disable:next force_cast\nlet x = 1 // yes\n"
        self.assertEqual(lines("Package.swift", src), [3])

    def test_python_uses_tokens(self) -> None:
        src = '#!/usr/bin/env python3\n"""Doc."""\nx = "# no"  # yes\n# yes\ny = 1  # noqa: E501\n'
        self.assertEqual(lines("a.py", src), [3, 4])

    def test_shell_quotes_parameters_and_heredocs(self) -> None:
        src = "#!/bin/sh\necho \"$#\" '#' ${#x}\ncat <<'EOF'\n# no\nEOF\necho a # yes\n"
        self.assertEqual(lines("a.sh", src), [6])

    def test_yaml_pinned_action_comment_is_exempt(self) -> None:
        sha = "a" * 40
        src = f"# yes\n- uses: actions/checkout@{sha} # v6.0.0\n- uses: x/y@v1 # yes\nurl: https://a#b\n"
        self.assertEqual(lines("w.yml", src), [1, 3])

    def test_workflow_permission_reason_is_exempt(self) -> None:
        src = "permissions:\n  contents: read # no\n  security-events: write # SARIF upload\n  checks: write #\n"
        self.assertEqual(lines(".github/workflows/w.yml", src), [2, 4])
        self.assertEqual(lines("other/w.yml", src), [2, 3, 4])

    def test_xml_comment_lines(self) -> None:
        src = f"<?xml version=\"1.0\"?>\n<!-- {SPDX_TAG} -->\n<!--\n a\n-->\n<a/> <!-- b -->\n"
        self.assertEqual(lines("a.xml", src), [3, 4, 5, 6])

    def test_advisory_exception_reason_is_exempt(self) -> None:
        src = 'ignore = [\n  # Approved on 2026-11-30.\n  { id = "RUSTSEC-2026-0001", reason = "r" },\n]\n'
        self.assertEqual(lines("deny.toml", src), [])

    def test_reason_file_is_exempt(self) -> None:
        self.assertEqual(lines("_typos.toml", "# reason\nx = 1\n"), [])


class RatchetTest(unittest.TestCase):
    def setUp(self) -> None:
        self.found = {"a.rs": [cc.Comment(1, "// x"), cc.Comment(2, "// y")]}

    def test_count_equal_to_budget_passes(self) -> None:
        self.assertEqual(cc.check(self.found, {"a.rs": 2}), [])

    def test_count_over_budget_or_unlisted_fails(self) -> None:
        self.assertEqual(len(cc.check(self.found, {"a.rs": 1})), 1)
        self.assertEqual(len(cc.check(self.found, {})), 1)

    def test_count_under_budget_asks_for_update(self) -> None:
        errors = cc.check(self.found, {"a.rs": 3, "gone.rs": 1})
        self.assertEqual(len(errors), 2)
        self.assertTrue(all("--update" in e for e in errors))

    def test_update_lowers_and_refuses_to_raise(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            budget = Path(tmp) / "budget.json"
            budget.write_text(json.dumps({"a.rs": 3, "gone.rs": 1}))
            with mock.patch.object(cc, "BUDGET_FILE", budget), \
                    mock.patch.object(cc, "tracked_files", return_value=["a.rs"]), \
                    mock.patch.object(cc, "count_all", return_value=self.found):
                self.assertEqual(cc.main(["--update"]), 0)
                self.assertEqual(json.loads(budget.read_text()), {"a.rs": 2})
                budget.write_text(json.dumps({"a.rs": 1}))
                self.assertEqual(cc.main(["--update"]), 1)
                self.assertEqual(json.loads(budget.read_text()), {"a.rs": 1})

    def test_invalid_budget_fails_closed(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            budget = Path(tmp) / "budget.json"
            budget.write_text(json.dumps({"a.rs": 0}))
            with mock.patch.object(cc, "BUDGET_FILE", budget), self.assertRaises(cc.CheckError):
                cc.load_budget()


if __name__ == "__main__":
    unittest.main()
