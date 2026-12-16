# SPDX-License-Identifier: MPL-2.0
"""Tests for the iOS plans and the result checks."""

import json
from pathlib import Path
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

    @patch("ios_results.report")
    def test_missing_inventory_or_a_different_test_or_skip_fails(self, report) -> None:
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
