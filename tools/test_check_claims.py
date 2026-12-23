# SPDX-License-Identifier: MPL-2.0
"""Unit tests of check_claims.py."""

from __future__ import annotations

import contextlib
import io
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import check_claims


class ClaimsTest(unittest.TestCase):
    def test_absolute_claims_fail(self) -> None:
        for text in (
            "Your approval is unbreakable.",
            "Quantum-proof signatures",
            "Fraud is impossible.",
            "The transfer is safe.",
            "100% secure",
            "Completely safe",
            "This message cannot be forged.",
        ):
            with self.subTest(text=text):
                self.assertEqual(len(check_claims.findings("x", text)), 1)

    def test_factual_text_passes(self) -> None:
        for text in (
            "A proof is not valid. Pact rejected the operation.",
            "Boris confirmed this request 3 minutes ago.",
            "Store the key in a safe place.",
            "Verify the proof and accept the new key",
        ):
            with self.subTest(text=text):
                self.assertEqual(check_claims.findings("x", text), [])

    def test_an_escape_does_not_hide_a_claim(self) -> None:
        path = "apps/android/app/src/main/res/values-ru/strings.xml"
        found = check_claims.findings(path, "<a>\n<b>Да\\nневзламываемый</b>")
        self.assertEqual([line.split(": ")[0] for line in found], [f"{path}:2"])

    def test_scope(self) -> None:
        self.assertTrue(check_claims.is_user_facing("apps/android/app/src/main/res/values/strings.xml"))
        self.assertTrue(check_claims.is_user_facing("apps/android/f/src/main/res/values-ru/practice.xml"))
        self.assertTrue(check_claims.is_user_facing("apps/ios/P/Localizable.xcstrings"))
        self.assertTrue(check_claims.is_user_facing("apps/ios/P/Labels.swift"))
        self.assertFalse(check_claims.is_user_facing("docs/ARCHITECTURE.md"))
        self.assertFalse(check_claims.is_user_facing("README.md"))
        self.assertFalse(check_claims.is_user_facing("apps/android/app/src/main/res/xml/rules.xml"))
        self.assertTrue(check_claims.is_user_facing("apps/ios/Exchange/App/StageView.swift"))
        self.assertFalse(check_claims.is_user_facing("apps/ios/Packages/PactVault/Tests/PactVaultTests/A.swift"))
        self.assertFalse(check_claims.is_user_facing("apps/ios/Packages/PactRequests/Tests/PactRequestsTests/A.swift"))
        self.assertFalse(check_claims.is_user_facing("apps/android/app/src/test/kotlin/A.kt"))
        self.assertFalse(check_claims.is_user_facing("crates/pact-ffi/src/lib.rs"))

    def test_source_checks_string_literals_only(self) -> None:
        path = "apps/ios/Exchange/App/StageView.swift"
        self.assertEqual(len(check_claims.findings(path, 'Text("The transfer is safe.")')), 1)
        self.assertEqual(check_claims.findings(path, "let unbreakable = true"), [])

    def test_multi_line_literals_are_checked(self) -> None:
        swift = 'let a = 1\nlet b = """\n    Your approval\n    is unbreakable.\n    """\n'
        self.assertEqual(
            check_claims.findings("apps/ios/P/A.swift", swift),
            ["apps/ios/P/A.swift:4: absolute claim `unbreakable`"],
        )
        kotlin = 'val a = """\n  The transfer\n  is safe.\n"""\nval unbreakable = "ok"\n'
        self.assertEqual(
            check_claims.findings("apps/android/app/src/main/kotlin/A.kt", kotlin),
            ["apps/android/app/src/main/kotlin/A.kt:2: absolute claim `The transfer is safe`"],
        )

    def test_swift_line_continuation_is_joined(self) -> None:
        swift = 'let b = """\n    The transfer \\\n    is safe.\n    """\n'
        self.assertEqual(
            check_claims.findings("apps/ios/P/A.swift", swift),
            ["apps/ios/P/A.swift:2: absolute claim `The transfer is safe`"],
        )

    def test_escaped_quotes_do_not_end_a_multi_line_literal(self) -> None:
        swift = 'let a = """\n x \\""" y\n """\nlet unbreakable = true\nlet b = """\n z\n """\n'
        self.assertEqual(check_claims.findings("apps/ios/P/A.swift", swift), [])

    def test_kotlin_raw_string_has_no_escapes(self) -> None:
        kotlin = 'val p = """C:\\"""\nval unbreakable = true\nval q = """x"""\n'
        self.assertEqual(check_claims.findings("apps/android/app/src/main/kotlin/A.kt", kotlin), [])

    def test_main_fails_on_a_claim(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            path = Path("app") / "res" / "values" / "strings.xml"
            (Path(folder) / path).parent.mkdir(parents=True)
            (Path(folder) / path).write_text("<string>Quantum-proof</string>", encoding="utf-8")
            with mock.patch.object(check_claims, "ROOT", Path(folder)):
                with contextlib.redirect_stdout(io.StringIO()) as output:
                    self.assertEqual(check_claims.main([path.as_posix()]), 1)
            self.assertIn("Quantum-proof", output.getvalue())

    def test_repository_passes(self) -> None:
        self.assertEqual(check_claims.main([]), 0)


if __name__ == "__main__":
    unittest.main()
