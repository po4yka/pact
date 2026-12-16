# SPDX-License-Identifier: MPL-2.0
"""Tests of the file length check. Run: python3 -m unittest discover -s tools -v"""

from __future__ import annotations

import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import check_size as cs

SCRIPT = Path(__file__).resolve().parent / "check_size.py"


def code(n: int) -> str:
    return "".join(f"let x{i} = {i};\n" for i in range(n))


class CountTest(unittest.TestCase):
    def test_blank_and_line_comments_are_not_counted(self) -> None:
        text = "\n   \n// a\n    /// doc\n//! inner\nfn f() {}\n\t\n"
        self.assertEqual(cs.count_code_lines(text), 1)

    def test_block_comment_at_line_start_is_not_counted(self) -> None:
        text = "/*\n * doc\n */\n  /** KDoc */\nfn f() {}\n"
        self.assertEqual(cs.count_code_lines(text), 1)

    def test_nested_block_comments(self) -> None:
        text = "/* outer\n/* inner */\nstill comment\n*/\nfn f() {}\n"
        self.assertEqual(cs.count_code_lines(text), 1)

    def test_code_after_block_comment_on_same_line_is_code(self) -> None:
        self.assertEqual(cs.count_code_lines("/* c */ let x = 1;\n"), 1)
        self.assertEqual(cs.count_code_lines("/* a\n*/ let x = 1;\n"), 1)

    def test_line_comment_after_block_comment_on_same_line_is_comment(self) -> None:
        self.assertEqual(cs.count_code_lines("/* a */ // b\n/* c\n*/ // d\n"), 0)

    def test_second_block_comment_on_a_line_is_not_followed(self) -> None:
        text = "/* a */ /* b\nlet x = 1;\n/* c\n*/ /* d\nlet y = 2;\n"
        self.assertEqual(cs.count_code_lines(text), 4)

    def test_lines_end_only_at_lf(self) -> None:
        text = 'let s = "a\u2028// b\u2028/* c";\r\nlet t = "\x0c\x85";\r\n'
        self.assertEqual(cs.count_code_lines(text), 2)
        self.assertEqual(cs.split_lines("a\r\nb\n\nc"), ["a", "b", "", "c"])

    def test_cr_only_line_endings(self) -> None:
        self.assertEqual(cs.split_lines("a\rb\r"), ["a", "b"])
        self.assertEqual(cs.count_code_lines("// c\rlet x = 1;\rlet y = 2;\r"), 2)

    def test_code_with_trailing_comment_is_code(self) -> None:
        self.assertEqual(
            cs.count_code_lines("let x = 1; // c\nlet y = 2; /* c */\n"), 2
        )

    def test_block_comment_after_code_is_not_followed(self) -> None:
        text = 'let s = "/*";\nlet t = 1;\nlet u = "*/";\n'
        self.assertEqual(cs.count_code_lines(text), 3)

    def test_open_block_comment_at_end_fails(self) -> None:
        with self.assertRaises(cs.CheckError):
            cs.count_code_lines("fn f() {}\n/* open\n/* nested */\n")

    def test_close_without_open_is_code(self) -> None:
        self.assertEqual(cs.count_code_lines("*/\n"), 1)


class TestFileTest(unittest.TestCase):
    def test_test_paths(self) -> None:
        for path in (
            "crates/pact-core/tests/a.rs",
            "ios/Tests/A.swift",
            "ios/PactCoreTests/A.swift",
            "android/app/src/test/kotlin/A.kt",
            "android/app/src/testFixtures/kotlin/A.kt",
            "android/app/src/androidTest/kotlin/A.kt",
            "crates/pact-core/src/codec/tests.rs",
        ):
            with self.subTest(path=path):
                self.assertTrue(cs.is_test_file(path))

    def test_non_test_paths(self) -> None:
        for path in (
            "crates/pact-core/src/lib.rs",
            "crates/pact-core/src/test_helpers.rs",
            "crates/TESTS/a.rs",
            "crates/Test/a.rs",
            "crates/mytests/a.rs",
            "android/app/src/main/kotlin/test/A.kt",
            "android/app/test/A.kt",
            "android/app/src/main/AndroidTest.kt",
            "crates/pact-core/src/Tests.rs",
            "crates/pact-core/src/tests.kt",
        ):
            with self.subTest(path=path):
                self.assertFalse(cs.is_test_file(path))


class MarkerTest(unittest.TestCase):
    def test_no_marker(self) -> None:
        self.assertIsNone(cs.find_marker("fn f() {}\n"))

    def test_marker(self) -> None:
        marker = cs.find_marker("// SPDX\n// check-size: 450 -- state machine table\n")
        self.assertEqual(marker, cs.Marker(450, "state machine table"))

    def test_marker_after_line_ten_fails(self) -> None:
        with self.assertRaises(cs.CheckError):
            cs.find_marker("\n" * 10 + "// check-size: 450 -- reason\n")

    def test_form_feed_does_not_change_the_line_number(self) -> None:
        marker = cs.find_marker("\x0c\n" * 9 + "// check-size: 450 -- reason\n")
        self.assertEqual(marker, cs.Marker(450, "reason"))

    def test_marker_on_line_ten_is_accepted(self) -> None:
        marker = cs.find_marker("\n" * 9 + "// check-size: 450 -- reason\n")
        self.assertEqual(marker, cs.Marker(450, "reason"))

    def test_marker_without_reason_fails(self) -> None:
        for line in (
            "// check-size: 450",
            "// check-size: 450 --",
            "// check-size: x -- r",
        ):
            with self.subTest(line=line), self.assertRaises(cs.CheckError):
                cs.find_marker(line + "\n")

    def test_second_marker_fails(self) -> None:
        with self.assertRaises(cs.CheckError):
            cs.find_marker("// check-size: 450 -- a\n// check-size: 500 -- b\n")


class CheckTextTest(unittest.TestCase):
    def test_limit_is_the_largest_permitted_value(self) -> None:
        self.assertEqual(cs.check_text("src/a.rs", code(400)), [])
        self.assertEqual(len(cs.check_text("src/a.rs", code(401))), 1)

    def test_test_limit(self) -> None:
        self.assertEqual(cs.check_text("tests/a.rs", code(600)), [])
        self.assertEqual(len(cs.check_text("tests/a.rs", code(601))), 1)

    def test_comments_do_not_count_against_the_limit(self) -> None:
        text = "/*\n" + "doc\n" * 300 + "*/\n" + "// c\n" * 300 + code(400)
        self.assertEqual(cs.check_text("src/a.rs", text), [])

    def test_marker_permits_a_longer_file(self) -> None:
        text = "// check-size: 450 -- generated table\n" + code(450)
        self.assertEqual(cs.check_text("src/a.rs", text), [])
        self.assertEqual(len(cs.check_text("src/a.rs", text + code(1))), 1)

    def test_stale_marker_fails(self) -> None:
        text = "// check-size: 450 -- generated table\n" + code(400)
        failures = cs.check_text("src/a.rs", text)
        self.assertEqual(len(failures), 1)
        self.assertIn("remove the check-size marker", failures[0])

    def test_stale_marker_uses_the_test_limit(self) -> None:
        text = "// check-size: 700 -- generated table\n" + code(600)
        self.assertEqual(len(cs.check_text("tests/a.rs", text)), 1)

    def test_open_comment_fails(self) -> None:
        self.assertEqual(len(cs.check_text("src/a.rs", "/* open\n")), 1)


class SelectTest(unittest.TestCase):
    def test_suffixes_and_build_directories(self) -> None:
        paths = [
            "a.rs",
            "b.kt",
            "c.swift",
            "d.py",
            "e.md",
            "target/debug/f.rs",
            "android/app/build/generated/g.kt",
            "ios/.build/h.swift",
            "ios/DerivedData/i.swift",
            "crates/build.rs",
            "android/app/src/main/kotlin/org/pact/build/j.kt",
            "crates/x/src/target/mod.rs",
        ]
        self.assertEqual(
            cs.select(paths),
            [
                "a.rs",
                "b.kt",
                "c.swift",
                "crates/build.rs",
                "android/app/src/main/kotlin/org/pact/build/j.kt",
                "crates/x/src/target/mod.rs",
            ],
        )

    def test_generated_prefixes(self) -> None:
        original = cs.GENERATED_PREFIXES
        cs.GENERATED_PREFIXES = ("android/core/ffi/src/main/generated/",)
        try:
            self.assertTrue(
                cs.is_excluded("android/core/ffi/src/main/generated/pact.kt")
            )
            self.assertFalse(cs.is_excluded("android/core/ffi/src/main/kotlin/Pact.kt"))
        finally:
            cs.GENERATED_PREFIXES = original

    def test_uniffi_bindings_are_excluded(self) -> None:
        self.assertTrue(
            cs.is_excluded(
                "apps/android/core/ffi/bindings/src/main/kotlin/dev/po4yka/pact/core/ffi/"
                "generated/pact_ffi.kt"
            )
        )
        self.assertTrue(
            cs.is_excluded(
                "apps/ios/Packages/PactCoreFFI/Sources/PactCoreBindings/pact_ffi.swift"
            )
        )
        self.assertTrue(
            cs.is_excluded(
                "apps/android/core/ffi/bindings/src/debug/kotlin/dev/po4yka/pact/core/ffi/"
                "generated/trial/pact_trial.kt"
            )
        )
        self.assertTrue(
            cs.is_excluded(
                "apps/ios/Packages/PactCoreFFI/Sources/PactTrialBindings/PactTrialBindings.swift"
            )
        )
        self.assertFalse(
            cs.is_excluded(
                "apps/android/core/ffi/src/main/kotlin/dev/po4yka/pact/core/ffi/Core.kt"
            )
        )
        self.assertTrue(cs.is_excluded("apps/android/.gradle/x/y.kt"))


class CommandTest(unittest.TestCase):
    def run_script(self, cwd: str, *args: str) -> subprocess.CompletedProcess:
        return subprocess.run(
            [sys.executable, str(SCRIPT), *args],
            cwd=cwd,
            capture_output=True,
            text=True,
            check=False,
        )

    def test_files_from_arguments(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            Path(tmp, "ok.rs").write_text(code(10), encoding="utf-8")
            Path(tmp, "long.kt").write_text(code(401), encoding="utf-8")
            Path(tmp, "notes.md").write_text(code(1000), encoding="utf-8")
            self.assertEqual(self.run_script(tmp, "ok.rs", "notes.md").returncode, 0)
            result = self.run_script(tmp, "ok.rs", "long.kt")
            self.assertEqual(result.returncode, 1)
            self.assertIn("long.kt: 401 code lines; the limit is 400", result.stderr)

    def test_missing_file_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual(self.run_script(tmp, "missing.rs").returncode, 1)

    def test_tracked_files_without_arguments(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            env = dict(
                os.environ, GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1"
            )
            subprocess.run(["git", "init", "-q"], cwd=tmp, check=True, env=env)
            Path(tmp, "tracked.swift").write_text(code(401), encoding="utf-8")
            Path(tmp, "untracked.rs").write_text(code(401), encoding="utf-8")
            self.assertEqual(self.run_script(tmp).returncode, 0)
            subprocess.run(
                ["git", "add", "tracked.swift"], cwd=tmp, check=True, env=env
            )
            result = self.run_script(tmp)
            self.assertEqual(result.returncode, 1)
            self.assertIn("tracked.swift", result.stderr)
            self.assertNotIn("untracked.rs", result.stderr)

    def test_outside_git_is_a_usage_error(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            env = dict(os.environ, GIT_CEILING_DIRECTORIES=str(Path(tmp).parent))
            result = subprocess.run(
                [sys.executable, str(SCRIPT)],
                cwd=tmp,
                capture_output=True,
                text=True,
                check=False,
                env=env,
            )
            self.assertEqual(result.returncode, 2)


if __name__ == "__main__":
    unittest.main()
