# SPDX-License-Identifier: MPL-2.0
"""Tests for the Android SARIF report that goes to GitHub."""

import copy
import unittest

from android_sarif import deduplicate_detekt, rebase_report


class AndroidSarifTest(unittest.TestCase):
    def test_source_locations_in_table_results_and_fixes(self) -> None:
        source = {"uri": "feature/request/Review.kt", "uriBaseId": "%SRCROOT%", "index": 0}
        primary = {"artifactLocation": source.copy(), "region": {"startLine": 42}}
        related = {"artifactLocation": {"uri": "core/File%20Name.kt"}}
        change = {"artifactLocation": source.copy()}
        result = {
            "ruleId": "ComposeReadOnlyComposable",
            "locations": [{"physicalLocation": primary}],
            "relatedLocations": [{"physicalLocation": related}],
            "fixes": [{"artifactChanges": [change]}],
        }
        artifact = {"location": source.copy()}
        report = {"runs": [{"artifacts": [artifact], "results": [result]}]}
        rebase_report(report)
        expected = {"uri": "apps/android/feature/request/Review.kt", "index": 0}
        self.assertEqual(artifact["location"], expected)
        self.assertEqual(primary, {"artifactLocation": expected, "region": {"startLine": 42}})
        self.assertEqual(change["artifactLocation"], expected)
        self.assertEqual(related["artifactLocation"]["uri"], "apps/android/core/File%20Name.kt")
        self.assertEqual(report["runs"][0]["results"], [result])
        once = copy.deepcopy(report)
        rebase_report(report)
        self.assertEqual(report, once)

    def test_empty_report_and_unrelated_references_are_unchanged(self) -> None:
        locations = [
            {"uri": "file:///sdk/library.kt"},
            {"uri": "cache/File.kt", "uriBaseId": "USER_HOME"},
            {"index": 0},
        ]
        report = {"runs": [{"results": []}, {"artifacts": [{"location": loc} for loc in locations]}]}
        expected = copy.deepcopy(report)
        rebase_report(report)
        self.assertEqual(report, expected)

    def test_parent_path_fails(self) -> None:
        with self.assertRaises(ValueError):
            rebase_report({"runs": [{"artifacts": [{"location": {"uri": "%2e%2e/File.kt"}}]}]})

    def test_only_identical_variant_results_in_the_same_run_collapse(self) -> None:
        def finding(column: int, message: str) -> dict:
            region = {"startLine": 111, "startColumn": column}
            return {
                "ruleId": "detekt.style.MagicNumber",
                "locations": [{"physicalLocation": {"region": region}}],
                "message": {"text": message},
            }

        first = finding(48, "Magic number")
        second = finding(60, "Magic number")
        other = finding(48, "Other message")
        duplicate = dict(reversed(list(first.items())))
        report = {"runs": [{"results": [first, second, duplicate, other]}, {"results": [first]}]}
        deduplicate_detekt(report)
        self.assertEqual(report["runs"], [{"results": [first, second, other]}, {"results": [first]}])

    def test_empty_detekt_results_stay_empty(self) -> None:
        report = {"runs": [{"results": []}]}
        deduplicate_detekt(report)
        self.assertEqual(report, {"runs": [{"results": []}]})
