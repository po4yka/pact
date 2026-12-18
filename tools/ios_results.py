#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Check Xcode test bundles and compare test identities across sanitizer modes."""

import json
import os
from pathlib import Path
import subprocess
import sys

IOS = Path(__file__).resolve().parents[1] / "apps" / "ios"
RESULTS = IOS / "build" / "TestResults"
INVENTORY = RESULTS / "inventory"
MODES = {"default": "Default", "address": "Address Sanitizer", "thread": "Thread Sanitizer"}
PLANS = ("Pact", "PactPackages")


def inventory(nodes: list[dict], expected: set[str]) -> dict[str, list[list[str]]]:
    tests: dict[str, list[list[str]]] = {}

    def visit(node: dict, bundle: str) -> None:
        kind = node["nodeType"]
        if kind in {"Unit test bundle", "UI test bundle"}:
            bundle = node["name"]
            tests.setdefault(bundle, [])
        if kind == "Test Case":
            if not bundle or node["result"] not in {"Passed", "Skipped"}:
                raise ValueError(f"Unexpected test result for {node['name']}")
            tests[bundle].append([node["nodeIdentifier"], node["result"]])
        for child in node.get("children", []):
            visit(child, bundle)

    for node in nodes:
        visit(node, "")
    if tests.keys() != expected:
        raise ValueError(f"Unexpected or missing test bundles: {sorted(expected ^ tests.keys())}")
    for bundle, cases in tests.items():
        if not any(status == "Passed" for _, status in cases):
            raise ValueError(f"No test passed in {bundle}")
        cases.sort()
    return tests


def xcresult(bundle: Path, section: str, *options: str) -> dict:
    return json.loads(subprocess.check_output([
        "xcrun", "xcresulttool", "get", "test-results", section, "--path", str(bundle), "--compact", *options
    ]))


def report(line: str) -> None:
    print(line)
    if "GITHUB_STEP_SUMMARY" in os.environ:
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as stream:
            print(line, file=stream)


def ui_launch_times(bundle: Path, tests: list[list[str]]) -> list[float]:
    """Measure the interval from an XCUITest Open action to the next action."""
    times = []
    for identifier, result in tests:
        if result != "Passed":
            continue
        tree = xcresult(bundle, "activities", "--test-id", identifier)
        for run in tree["testRuns"]:
            actions = run["activities"]
            for action, following in zip(actions, actions[1:]):
                if any(child["title"].startswith("Launch ") for child in action.get("childActivities", [])):
                    times.append(following["startTime"] - action["startTime"])
    return times


def record(mode: str, plan: str) -> None:
    bundle = RESULTS / mode / f"{plan}.xcresult"
    summary = xcresult(bundle, "summary")
    configs = {item["testPlanConfiguration"]["configurationName"] for item in summary["devicesAndConfigurations"]}
    if summary["result"] != "Passed" or configs != {MODES[mode]}:
        raise ValueError(f"Invalid result or configuration for {plan} {mode}")
    spec = json.loads((IOS / f"{plan}.xctestplan").read_text(encoding="utf-8"))
    targets = {entry["target"]["name"] for entry in spec["testTargets"]}
    tests = inventory(xcresult(bundle, "tests")["testNodes"], targets)
    if sum(map(len, tests.values())) != summary["totalTestCount"]:
        raise ValueError(f"Incomplete inventory for {plan} {mode}")
    INVENTORY.mkdir(parents=True, exist_ok=True)
    output = INVENTORY / f"{mode}-{plan}.json"
    output.write_text(json.dumps(tests, sort_keys=True) + "\n", encoding="utf-8")
    elapsed = summary["finishTime"] - summary["startTime"]
    report(f"- {plan} ({MODES[mode]}) in {elapsed:.0f} s. "
           f"{summary['passedTests']} passed, {summary['skippedTests']} skipped.")
    if "PactUITests" in tests:
        times = ui_launch_times(bundle, tests["PactUITests"])
        if times:
            report(f"- XCUITest app launch to next action ({MODES[mode]}). "
                   f"{len(times)} launches, {sum(times):.1f} s total, {max(times):.1f} s longest.")
        else:
            report("- Xcode did not record the launch intervals.")


def sanitizer_skips() -> dict[str, set[str]]:
    """The tests that only the Default configuration runs, from apps/ios/sanitizer-skipped-tests.json."""
    data = json.loads((IOS / "sanitizer-skipped-tests.json").read_text(encoding="utf-8"))
    return {bundle: set(tests) for bundle, tests in data["targets"].items()}


def skipped(identifier: str, entries: set[str]) -> bool:
    """True if an entry names the test, or names its class (an entry without "/")."""
    return identifier in entries or identifier.split("/", 1)[0] in entries


def compare(directory: Path) -> None:
    skips = sanitizer_skips()
    bundles: set[str] = set()
    for plan in PLANS:
        inventories = {
            mode: json.loads((directory / f"{mode}-{plan}.json").read_text(encoding="utf-8"))
            for mode in MODES
        }
        reference = inventories["default"]
        bundles |= reference.keys()
        expected = {}
        for bundle, cases in reference.items():
            entries = skips.get(bundle, set())
            missing = sorted(entry for entry in entries if not any(skipped(name, {entry}) for name, _ in cases))
            if missing:
                raise ValueError(f"The Default configuration did not run the skipped tests {missing}")
            expected[bundle] = [case for case in cases if not skipped(case[0], entries)]
        for mode in ("address", "thread"):
            other = inventories[mode]
            different = sorted(k for k in expected.keys() | other.keys() if expected.get(k) != other.get(k))
            if not reference or different:
                raise ValueError(f"Test inventory differs for {plan} {mode} in {different}")
        only_default = sum(len(reference[bundle]) - len(expected[bundle]) for bundle in reference)
        report(f"- {plan} ran the same {sum(map(len, expected.values()))} tests in all three configurations, "
               f"and {only_default} more in the Default configuration only.")
    unknown = sorted(skips.keys() - bundles)
    if unknown:
        raise ValueError(f"No configuration has the test bundles {unknown} of sanitizer-skipped-tests.json")


if __name__ == "__main__":
    if sys.argv[1:] == ["compare"]:
        compare(INVENTORY)
    elif len(sys.argv) == 3 and sys.argv[1] in MODES and sys.argv[2] in PLANS:
        record(sys.argv[1], sys.argv[2])
    else:
        sys.exit("usage: ios_results.py compare | default|address|thread Pact|PactPackages")
