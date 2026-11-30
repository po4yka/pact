# SPDX-License-Identifier: MPL-2.0
"""Unit tests of check_size.py. Run: python3 -m unittest discover -s tools"""

import unittest

import check_size


class CountCodeLinesTest(unittest.TestCase):
    def test_blank_lines_and_line_comments_are_not_counted(self):
        text = "\n// a comment\n    // an indented comment\nlet a = 1;\n\n"
        self.assertEqual(check_size.count_code_lines(text), 1)

    def test_a_line_with_code_and_a_comment_is_a_code_line(self):
        self.assertEqual(check_size.count_code_lines("let a = 1; // one\n"), 1)

    def test_a_block_comment_that_starts_a_line_is_not_counted(self):
        text = "/* one\n   two\n*/\nfn f() {}\n"
        self.assertEqual(check_size.count_code_lines(text), 1)

    def test_nested_block_comments_are_followed_to_the_matching_end(self):
        text = "/* outer\n/* inner */\nstill a comment\n*/\nfn f() {}\n"
        self.assertEqual(check_size.count_code_lines(text), 1)

    def test_code_after_a_closed_block_comment_is_a_code_line(self):
        self.assertEqual(check_size.count_code_lines("/* a */ let a = 1;\n"), 1)

    def test_a_block_comment_marker_inside_a_string_does_not_start_a_comment(self):
        text = 'let a = "/* not a comment";\nlet b = 2;\n'
        self.assertEqual(check_size.count_code_lines(text), 2)

    def test_an_open_block_comment_at_the_end_is_an_error(self):
        with self.assertRaises(check_size.CountError):
            check_size.count_code_lines("fn f() {}\n/* never closed\n")


class TestFileTest(unittest.TestCase):
    def test_paths_of_test_files(self):
        for path in (
            "crates/pact-types/src/id/tests.rs",
            "crates/pact-codec/tests/round_trip.rs",
            "apps/ios/Packages/PactAbout/Tests/PactAboutTests/PactAboutTests.swift",
            "apps/ios/PactTests/AppCompositionTests.swift",
            "apps/android/core/ffi/src/test/kotlin/A.kt",
            "apps/android/core/ffi/src/testFixtures/kotlin/A.kt",
            "apps/android/app/src/androidTest/kotlin/A.kt",
        ):
            with self.subTest(path=path):
                self.assertTrue(check_size.is_test_file(path))

    def test_paths_of_other_files(self):
        for path in (
            "crates/pact-types/src/id.rs",
            "apps/android/core/ffi/src/main/kotlin/Test.kt",
            "apps/ios/Packages/PactAbout/Sources/PactAbout/tests.swift",
            "apps/android/testing/src/main/kotlin/A.kt",
        ):
            with self.subTest(path=path):
                self.assertFalse(check_size.is_test_file(path))


class CheckTextTest(unittest.TestCase):
    def code(self, lines):
        return "".join(f"let a{index} = {index};\n" for index in range(lines))

    def test_a_file_at_the_limit_passes(self):
        self.assertEqual(check_size.check_text("src/a.rs", self.code(400)), [])

    def test_a_file_over_the_limit_fails(self):
        findings = check_size.check_text("src/a.rs", self.code(401))
        self.assertEqual(len(findings), 1)
        self.assertIn("401 code lines; the limit is 400", str(findings[0]))

    def test_a_test_file_has_the_larger_limit(self):
        self.assertEqual(check_size.check_text("src/a/tests.rs", self.code(600)), [])
        self.assertEqual(len(check_size.check_text("src/a/tests.rs", self.code(601))), 1)

    def test_a_marker_permits_a_larger_limit(self):
        text = "// check-size: 450 -- a generated table\n" + self.code(450)
        self.assertEqual(check_size.check_text("src/a.rs", text), [])
        self.assertEqual(len(check_size.check_text("src/a.rs", text + self.code(1))), 1)

    def test_a_marker_on_a_short_file_fails(self):
        text = "// check-size: 450 -- no longer necessary\n" + self.code(10)
        findings = check_size.check_text("src/a.rs", text)
        self.assertEqual(len(findings), 1)
        self.assertIn("remove the marker", str(findings[0]))

    def test_a_marker_after_the_first_ten_lines_has_no_effect(self):
        text = self.code(10) + "// check-size: 450 -- too late\n" + self.code(400)
        self.assertEqual(len(check_size.check_text("src/a.rs", text)), 1)


class ExclusionTest(unittest.TestCase):
    def test_generated_bindings_and_build_directories_are_excluded(self):
        for path in (
            "apps/android/core/ffi/src/main/kotlin/dev/po4yka/pact/core/ffi/generated/pact_ffi.kt",
            "apps/ios/Packages/PactCoreFFI/Sources/PactCoreBindings/PactCoreBindings.swift",
            "apps/android/app/build/generated/A.kt",
            "target/debug/build/a.rs",
        ):
            with self.subTest(path=path):
                self.assertTrue(check_size.is_excluded(path))

    def test_a_source_directory_named_build_or_target_is_not_excluded(self):
        for path in (
            "crates/pact-codec/src/build/mod.rs",
            "apps/android/core/ffi/src/main/kotlin/dev/po4yka/target/A.kt",
        ):
            with self.subTest(path=path):
                self.assertFalse(check_size.is_excluded(path))

    def test_hand_written_sources_are_not_excluded(self):
        self.assertFalse(
            check_size.is_excluded(
                "apps/android/core/ffi/src/main/kotlin/dev/po4yka/pact/core/ffi/UniffiPactCore.kt"
            )
        )


if __name__ == "__main__":
    unittest.main()
