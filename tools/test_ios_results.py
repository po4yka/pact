# SPDX-License-Identifier: MPL-2.0
"""Tests for the iOS plans and the result checks."""

import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from xml.etree import ElementTree

import ios_results as results


class PlanTest(unittest.TestCase):
    def test_workspace_includes_each_local_test_target(self) -> None:
        workspace = results.IOS / "PactPackages.xcworkspace"
        packages = {p.parent.parent.name: p.name for p in (results.IOS / "Packages").glob("*/Tests/*Tests")}
        references = ElementTree.parse(workspace / "contents.xcworkspacedata").findall("FileRef")
        self.assertEqual({r.attrib["location"] for r in references}, {f"group:Packages/{p}" for p in packages})
        scheme = ElementTree.parse(workspace / "xcshareddata/xcschemes/PactPackages.xcscheme")
        ids = {r.attrib["BlueprintIdentifier"] for r in scheme.findall(".//BuildableReference")}
        self.assertEqual(ids, set(packages.values()))
        plan = json.loads((results.IOS / "PactPackages.xctestplan").read_text())
        expected = [
            {"parallelizable": False, "target": {
                "name": target, "identifier": target, "containerPath": f"container:Packages/{package}",
            }}
            for package, target in packages.items()
        ]
        self.assertCountEqual(plan["testTargets"], expected)

    def test_generated_plans_keep_all_targets_and_only_the_requested_configuration(self) -> None:
        skips = {bundle: sorted(tests) for bundle, tests in results.sanitizer_skips().items()}
        self.assertTrue(skips)
        for plan in results.PLANS:
            original = json.loads((results.IOS / f"{plan}.xctestplan").read_text())
            for configuration in results.MODES.values():
                with self.subTest(plan=plan, configuration=configuration), TemporaryDirectory() as folder:
                    root = Path(folder)
                    subprocess.run([
                        sys.executable, results.IOS / "test-workspace.py", plan, configuration, root
                    ], check=True)
                    workspace = root / f"{plan}CI.xcworkspace"
                    scheme = ElementTree.parse(workspace / f"xcshareddata/xcschemes/{plan}CI.xcscheme")
                    references = scheme.findall(".//TestPlanReference")
                    self.assertEqual([r.attrib["reference"] for r in references], [f"container:{plan}.xctestplan"])
                    generated = json.loads((root / f"{plan}.xctestplan").read_text())
                    expected = [c for c in original["configurations"] if c["name"] == configuration]
                    self.assertEqual(len(expected), 1)
                    self.assertEqual(generated["configurations"], expected)
                    for item in generated["testTargets"]:
                        target = item["target"]
                        prefix, path = target["containerPath"].split(":", 1)
                        self.assertEqual(prefix, "container")
                        target["containerPath"] = "container:" + str(
                            (root / path).resolve().relative_to(results.IOS.resolve())
                        )
                    targets = original["testTargets"]
                    if configuration != "Default":
                        targets = [
                            {**item, "skippedTests": sorted(set(item.get("skippedTests", []))
                                                            | set(skips.get(item["target"]["name"], [])))}
                            if item["target"]["name"] in skips else item
                            for item in targets
                        ]
                    self.assertEqual(generated, {**original, "configurations": expected, "testTargets": targets})
                    if plan == "PactPackages":
                        lock = Path("xcshareddata/swiftpm/Package.resolved")
                        source = results.IOS / "PactPackages.xcworkspace" / lock
                        self.assertEqual((workspace / lock).read_bytes(), source.read_bytes())

    def test_sanitizers_are_enabled_in_both_plans(self) -> None:
        for plan in results.PLANS:
            data = json.loads((results.IOS / f"{plan}.xctestplan").read_text())
            options = {c["name"]: c["options"] for c in data["configurations"]}
            self.assertEqual(set(options), set(results.MODES.values()))
            self.assertIs(options["Address Sanitizer"]["addressSanitizer"]["enabled"], True)
            self.assertIs(options["Thread Sanitizer"]["threadSanitizerEnabled"], True)


class ResultsTest(unittest.TestCase):
    def test_missing_bundle_and_empty_bundle_fail(self) -> None:
        for nodes in ([], [{"nodeType": "Unit test bundle", "name": "Tests", "children": []}]):
            with self.assertRaises(ValueError):
                results.inventory(nodes, {"Tests"})

    def test_counts_each_test_once_and_keeps_skips(self) -> None:
        nodes = [{"nodeType": "UI test bundle", "name": "Tests", "children": [
            {"nodeType": "Test Case", "nodeIdentifier": "B", "result": "Skipped"},
            {"nodeType": "Test Case", "nodeIdentifier": "A", "result": "Passed",
             "children": [{"nodeType": "Arguments", "name": "dark"}]},
        ]}]
        self.assertEqual(results.inventory(nodes, {"Tests"}), {"Tests": [["A", "Passed"], ["B", "Skipped"]]})

    @patch("ios_results.xcresult")
    def test_ui_launch_time_excludes_setup_and_the_next_action(self, read) -> None:
        read.return_value = {"testRuns": [{"activities": [
            {"startTime": 1, "title": "Set Up"},
            {"startTime": 2, "childActivities": [{"title": "Launch Pact"}]},
            {"startTime": 5.5, "title": "Tap"},
            {"startTime": 10, "title": "Tear Down"},
        ]}]}
        bundle = Path("Pact.xcresult")
        times = results.ui_launch_times(bundle, [["A", "Passed"], ["B", "Skipped"]])
        self.assertEqual(times, [3.5])
        read.assert_called_once_with(bundle, "activities", "--test-id", "A")

    @patch("ios_results.sanitizer_skips", return_value={})
    @patch("ios_results.report")
    def test_missing_inventory_or_a_different_test_or_skip_fails(self, report, _) -> None:
        with TemporaryDirectory() as folder:
            path = Path(folder)
            with self.assertRaises(FileNotFoundError):
                results.compare(path)
            for plan in results.PLANS:
                for mode in results.MODES:
                    (path / f"{mode}-{plan}.json").write_text('{"Tests":[["A","Passed"]]}')
            results.compare(path)
            self.assertEqual(report.call_count, 2)
            for change in ('["B","Passed"]', '["A","Skipped"]'):
                (path / "thread-PactPackages.json").write_text('{"Tests":[' + change + ']}')
                with self.assertRaises(ValueError):
                    results.compare(path)

    @patch("ios_results.report")
    def test_only_the_default_configuration_runs_the_listed_tests(self, report) -> None:
        listed = {"Tests": {"Only/testDefault()", "Class"}}
        default = '{"Tests":[["A","Passed"],["Class/testOne()","Passed"],["Only/testDefault()","Passed"]]}'
        with TemporaryDirectory() as folder, patch("ios_results.sanitizer_skips", return_value=listed):
            path = Path(folder)
            for plan in results.PLANS:
                for mode in results.MODES:
                    text = default if mode == "default" else '{"Tests":[["A","Passed"]]}'
                    (path / f"{mode}-{plan}.json").write_text(text)
            results.compare(path)
            (path / "thread-Pact.json").write_text('{"Tests":[["A","Passed"],["Only/testDefault()","Passed"]]}')
            with self.assertRaises(ValueError):
                results.compare(path)
            (path / "thread-Pact.json").write_text('{"Tests":[["A","Passed"]]}')
            (path / "default-Pact.json").write_text('{"Tests":[["A","Passed"],["Class/testOne()","Passed"]]}')
            with self.assertRaisesRegex(ValueError, "did not run"):
                results.compare(path)
            for plan in results.PLANS:
                (path / f"default-{plan}.json").write_text('{"Tests":[["A","Passed"]]}')
            with patch("ios_results.sanitizer_skips", return_value={"Missing": {"Class"}}):
                with self.assertRaisesRegex(ValueError, "No configuration has the test bundles"):
                    results.compare(path)
