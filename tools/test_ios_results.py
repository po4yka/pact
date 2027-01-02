# SPDX-License-Identifier: MPL-2.0
"""Tests for the iOS plans and the result checks."""

import json
from pathlib import Path
import re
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
        targets = [(p.parent.parent.name, p.name) for p in (results.IOS / "Packages").glob("*/Tests/*Tests")]
        references = ElementTree.parse(workspace / "contents.xcworkspacedata").findall("FileRef")
        self.assertEqual({r.attrib["location"] for r in references}, {f"group:Packages/{p}" for p, _ in targets})
        scheme = ElementTree.parse(workspace / "xcshareddata/xcschemes/PactPackages.xcscheme")
        ids = {r.attrib["BlueprintIdentifier"] for r in scheme.findall(".//BuildableReference")}
        self.assertEqual(ids, {target for _, target in targets})
        plan = json.loads((results.IOS / "PactPackages.xctestplan").read_text())
        expected = [
            {"parallelizable": False, "target": {
                "name": target, "identifier": target, "containerPath": f"container:Packages/{package}",
            }}
            for package, target in targets
        ]
        self.assertCountEqual(plan["testTargets"], expected)

    def test_generated_plans_keep_all_targets_and_only_the_requested_configuration(self) -> None:
        variants = json.loads((results.IOS / "ui-test-variants.json").read_text())["targets"]
        for plan in results.PLANS:
            original = json.loads((results.IOS / f"{plan}.xctestplan").read_text())
            for mode, configuration in results.MODES.items():
                with self.subTest(plan=plan, mode=mode), TemporaryDirectory() as folder:
                    root = Path(folder)
                    command = [sys.executable, results.IOS / "test-workspace.py", plan, configuration, root, mode]
                    if mode == "variants" and plan != "Pact":
                        self.assertNotEqual(subprocess.run(command, capture_output=True).returncode, 0)
                        continue
                    subprocess.run(command, check=True)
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
                    targets = json.loads(json.dumps(original["testTargets"]))
                    if mode == "compatibility":
                        selection = json.loads((results.IOS / "compatibility-tests.json").read_text())[plan]
                        expected_bundles = (
                            {"PactTests", "PactUITests"} if plan == "Pact" else
                            {"PactPlatformTests", "PactCoreFFITests", "PactHandoverTests", "PactRequestsTests"}
                        )
                        self.assertEqual(set(selection), expected_bundles)
                        targets = [item for item in targets if item["target"]["name"] in selection]
                        for item in targets:
                            bundle = item["target"]["name"]
                            if bundle == "PactUITests":
                                self.assertTrue(selection[bundle])
                                item.pop("skippedTests", None)
                                item["selectedTests"] = selection[bundle] + ["WarmUpUITests"]
                            elif bundle == "PactRequestsTests":
                                self.assertCountEqual((root / "package-tests.txt").read_text().splitlines(), [
                                    "-only-testing:PactCoreFFITests", "-only-testing:PactPlatformTests",
                                    "-only-testing:PactHandoverTests", "-only-testing:PactRequestsTests/DecisionFlowModelTests",
                                    "-only-testing:PactRequestsTests/RestoredReviewTests",
                                ])
                            else:
                                self.assertEqual(selection[bundle], [])
                    elif plan == "Pact":
                        entries = {entry["target"]["name"]: entry for entry in targets}
                        self.assertTrue(variants.keys() <= entries.keys())
                        for name, tests in variants.items():
                            if mode == "variants":
                                entries[name].pop("skippedTests", None)
                                entries[name]["selectedTests"] = sorted(tests)
                                if name == "PactUITests":
                                    entries[name]["selectedTests"] = sorted([*tests, "WarmUpUITests"])
                            else:
                                entries[name]["skippedTests"] = sorted(set(entries[name]["skippedTests"]) | set(tests))
                        if mode == "variants":
                            targets = [entries[name] for name in sorted(variants)]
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

    def test_ui_tests_have_no_async_test_or_set_up_or_tear_down(self) -> None:
        """Keep each failed UI test available for the retry of test.sh.

        From Xcode 26, XCTest stops the test runner after the first failure of a Swift test that sets
        continueAfterFailure to false and is async or overrides the async setUp or tearDown. Then
        xcodebuild does not retry the test and does not run the tests after it (CI run 50465674761).
        """
        pattern = re.compile(r"func (?:setUp|tearDown|test\w*)\([^)]*\)\s*async")
        found = [
            f"{path.name}: {match.group(0)}"
            for path in sorted((results.IOS / "PactUITests").glob("*.swift"))
            for match in pattern.finditer(path.read_text(encoding="utf-8"))
        ]
        self.assertEqual(found, [])


class ResultsTest(unittest.TestCase):
    def test_compatibility_requires_each_selected_suite_and_case_to_pass(self) -> None:
        selection = {"Requests": ["Review", "Decision"], "UI": ["Vault/open()"]}
        tests = {"Requests": [["Review/refuse()", "Passed"], ["Decision/cancel()", "Passed"]],
                 "UI": [["Vault/open()", "Passed"]]}
        results.require_selection(selection, tests)
        tests["Requests"].pop()
        with self.assertRaisesRegex(ValueError, "Decision"):
            results.require_selection(selection, tests)
        tests["Requests"].append(["Decision/cancel()", "Passed"])
        tests["UI"] = [["Vault/open()", "Skipped"], ["Vault/close()", "Passed"]]
        with self.assertRaisesRegex(ValueError, "Vault/open"):
            results.require_selection(selection, tests)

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

    def test_a_test_that_passes_on_the_retry_passes_and_is_listed(self) -> None:
        """The nodes have the structure of a retried test in the xcresult of CI run 50448354979."""
        def case(name: str, result: str, *runs: str) -> dict:
            children = [
                {
                    "nodeType": "Repetition",
                    "name": "First Run" if index == 0 else f"Retry {index}",
                    "nodeIdentifier": str(index + 1),
                    "result": run,
                    "children": [{"nodeType": "Failure Message", "name": "Failed"}] if run == "Failed" else [],
                }
                for index, run in enumerate(runs)
            ]
            return {"nodeType": "Test Case", "nodeIdentifier": name, "result": result, "children": children}
        nodes = [{"nodeType": "UI test bundle", "name": "Tests", "children": [
            case("A", "Failed", "Failed", "Passed"), case("B", "Passed", "Passed"),
        ]}]
        retried: list[str] = []
        self.assertEqual(results.inventory(nodes, {"Tests"}, retried), {"Tests": [["A", "Passed"], ["B", "Passed"]]})
        self.assertEqual(retried, ["Tests/A"])
        nodes[0]["children"].append(case("C", "Failed", "Failed", "Failed"))
        with self.assertRaises(ValueError):
            results.inventory(nodes, {"Tests"}, [])
        unit = [{"nodeType": "Unit test bundle", "name": "Unit", "children": [case("D", "Failed", "Failed", "Passed")]}]
        with self.assertRaises(ValueError):
            results.inventory(unit, {"Unit"}, [])

    def test_the_test_time_adds_the_test_cases_of_all_bundles(self) -> None:
        nodes = [
            {"nodeType": "Unit test bundle", "name": "PactTests", "children": [
                {"nodeType": "Test Case", "durationInSeconds": 1.5, "children": [
                    {"nodeType": "Repetition", "durationInSeconds": 1.0},
                ]},
            ]},
            {"nodeType": "UI test bundle", "name": "PactUITests", "children": [
                {"nodeType": "Test Suite", "children": [{"nodeType": "Test Case", "durationInSeconds": 20.0}]},
                {"nodeType": "Test Case"},
            ]},
        ]
        self.assertEqual(results.test_seconds(nodes), 21.5)

    def test_the_warm_up_line_gives_the_result_and_the_launch_time(self) -> None:
        def nodes(result: str) -> list[dict]:
            return [{"nodeType": "UI test bundle", "name": "PactUITests", "children": [{
                "nodeType": "Test Case", "nodeIdentifier": results.WARM_UP, "result": result,
                "durationInSeconds": 61.25,
            }]}]
        passed = results.warm_up_line("thread", 75, 0, nodes("Passed"))
        self.assertEqual(passed, "- Warm-up launch (Thread Sanitizer): Passed in 75 s, the launch took 61.2 s.")
        failed = results.warm_up_line("default", 70, 65, nodes("Failed"))
        self.assertTrue(failed.startswith("- Warm-up launch (Default): Failed in 70 s"))
        self.assertIn("The UI tests run after it.", failed)
        missing = results.warm_up_line("variants", 3, 70, None)
        self.assertTrue(missing.startswith("- Warm-up launch (Default): not run in 3 s."))
        self.assertIn("The UI tests run after it.", missing)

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

    @patch("ios_results.ui_test_variants", return_value={"Tests": {"V", "C"}})
    @patch("ios_results.report")
    def test_missing_inventory_or_a_different_test_or_skip_fails(self, report, _) -> None:
        with TemporaryDirectory() as folder:
            path = Path(folder)
            with self.assertRaises(FileNotFoundError):
                results.compare(path)
            for plan in results.PLANS:
                for mode in results.CONFIGURATIONS:
                    (path / f"{mode}-{plan}.json").write_text('{"Tests":[["A","Passed"]]}')
            variants = path / "variants-Pact.json"
            with self.assertRaises(FileNotFoundError):
                results.compare(path)
            variants.write_text('{"Tests":[["C/a()","Passed"],["V","Passed"]]}')
            results.compare(path)
            self.assertEqual(report.call_count, 2)
            self.assertIn("ran 2 more", report.call_args_list[0].args[0])
            for change in ('["B","Passed"]', '["A","Skipped"]'):
                (path / "thread-PactPackages.json").write_text('{"Tests":[' + change + ']}')
                with self.assertRaises(ValueError):
                    results.compare(path)
            (path / "thread-PactPackages.json").write_text('{"Tests":[["A","Passed"]]}')
            wrong = (
                '{"Tests":[["V","Passed"]]}',
                '{"Tests":[["C/a()","Skipped"],["V","Passed"]]}',
                '{"Tests":[["A","Passed"],["C/a()","Passed"],["V","Passed"]]}',
                '{"Tests":[["C/a()","Passed"],["V","Passed"]],"Other":[["X","Passed"]]}',
            )
            for content in wrong:
                variants.write_text(content)
                with self.assertRaises(ValueError):
                    results.compare(path)
            variants.write_text('{"Tests":[["C/a()","Passed"],["V","Passed"]]}')
            for mode in results.CONFIGURATIONS:
                (path / f"{mode}-Pact.json").write_text('{"Tests":[["A","Passed"],["V","Passed"]]}')
            with self.assertRaises(ValueError):
                results.compare(path)

    @patch("ios_results.ui_test_variants", return_value={"UI": {"V", "W"}})
    @patch("ios_results.report")
    def test_two_parts_give_one_inventory(self, report, _) -> None:
        with TemporaryDirectory() as folder:
            path = Path(folder)
            for mode in results.CONFIGURATIONS:
                (path / f"{mode}-PactPackages.json").write_text('{"Tests":[["A","Passed"]]}')
                (path / f"{mode}-Pact-1.json").write_text('{"Unit":[["A","Passed"]],"UI":[["B","Passed"]]}')
                (path / f"{mode}-Pact-2.json").write_text('{"UI":[["C","Passed"]]}')
            (path / "variants-Pact-1.json").write_text('{"UI":[["V","Passed"]]}')
            with self.assertRaises(FileNotFoundError):
                results.compare(path)
            (path / "variants-Pact-2.json").write_text('{"UI":[["W","Passed"]]}')
            results.compare(path)
            self.assertIn("ran the same 3 tests", report.call_args_list[0].args[0])
            self.assertIn("ran 2 more", report.call_args_list[0].args[0])
            (path / "thread-Pact-2.json").write_text('{"UI":[["B","Passed"],["C","Passed"]]}')
            with self.assertRaises(ValueError):
                results.compare(path)
            (path / "thread-Pact-2.json").unlink()
            with self.assertRaises(FileNotFoundError):
                results.compare(path)

    def test_each_matrix_of_ios_yml_has_both_parts_of_each_ui_test_check(self) -> None:
        """A pull request does not join the parts, so a part that the matrix does not list is not noticed there."""
        def legs(*split: str) -> list[dict]:
            parts = [{"check": check, "part": part} for check in split for part in ("1", "2")]
            return [*parts, {"check": "compatibility"}, {"check": "stage"}, {"check": "lint"}]
        text = (results.IOS.parents[1] / ".github/workflows/ios.yml").read_text(encoding="utf-8")
        matrices = [json.loads(found) for found in re.findall(r"'(\[\{[^']*\}\])'", text)]
        self.assertEqual(matrices, [legs("default", "tsan", "asan", "variants"), legs("default")])

    def test_the_ui_test_split_finds_each_ui_test_class(self) -> None:
        """test.sh finds the classes by their XCTestCase superclass. A class that it misses runs in both parts."""
        script = (results.IOS / "test.sh").read_text(encoding="utf-8")
        listed = re.search(r"^first_part=\(([^)]*)\)$", script, re.MULTILINE)
        classes = listed.group(1).split() if listed else []
        sources = "".join(p.read_text(encoding="utf-8") for p in (results.IOS / "PactUITests").glob("*.swift"))
        declared = dict(re.findall(r"\bclass (\w+)\s*:\s*(\w+)", sources))
        self.assertEqual(set(declared.values()), {"XCTestCase"})
        self.assertTrue(classes)
        self.assertEqual(len(classes), len(set(classes)))
        self.assertLessEqual(set(classes), declared.keys())
