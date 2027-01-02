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
MODES = {"default": "Default", "variants": "Default", "compatibility": "Default",
         "address": "Address Sanitizer", "thread": "Thread Sanitizer"}
CONFIGURATIONS = ("default", "address", "thread")
PLANS = ("Pact", "PactPackages")


def ui_test_variants() -> dict[str, set[str]]:
    """Give the tests that only the variants mode runs, by test bundle."""
    targets = json.loads((IOS / "ui-test-variants.json").read_text(encoding="utf-8"))["targets"]
    return {bundle: set(tests) for bundle, tests in targets.items()}


def is_variant(identifier: str, entries: set[str]) -> bool:
    """True when an entry names the test, or its class."""
    return identifier in entries or identifier.split("/", 1)[0] in entries


def inventory(
    nodes: list[dict], expected: set[str], retried: list[str] | None = None
) -> dict[str, list[list[str]]]:
    """Give the result of each test. A UI test that passed in its last repetition passed."""
    tests: dict[str, list[list[str]]] = {}
    kind_of: dict[str, str] = {}

    def visit(node: dict, bundle: str) -> None:
        kind = node["nodeType"]
        if kind in {"Unit test bundle", "UI test bundle"}:
            bundle = node["name"]
            tests.setdefault(bundle, [])
            kind_of[bundle] = kind
        if kind == "Test Case":
            result = node["result"]
            runs = [child["result"] for child in node.get("children", []) if child["nodeType"] == "Repetition"]
            if runs and runs[-1] == "Passed" and result in {"Passed", "Failed"} and kind_of[bundle] == "UI test bundle":
                if any(run != "Passed" for run in runs) and retried is not None:
                    retried.append(f"{bundle}/{node['nodeIdentifier']}")
                result = "Passed"
            if not bundle or result not in {"Passed", "Skipped"}:
                raise ValueError(f"Unexpected test result for {node.get('nodeIdentifier', node.get('name'))}")
            tests[bundle].append([node["nodeIdentifier"], result])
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


def test_seconds(nodes: list[dict]) -> float:
    """Add the durations of the test cases. test.sh merges two result bundles into Pact.xcresult, and the
    start and finish times of a merged summary come from one of the two bundles only."""
    def visit(node: dict) -> float:
        if node["nodeType"] == "Test Case":
            return node.get("durationInSeconds", 0.0)
        return sum(visit(child) for child in node.get("children", []))

    return sum(visit(node) for node in nodes)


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


def require_selection(selection: dict[str, list[str]], tests: dict[str, list[list[str]]]) -> None:
    """Each selected test or suite must give a passing result. Empty lists select whole bundles."""
    for bundle, selected in selection.items():
        passed = {name for name, status in tests[bundle] if status == "Passed"}
        missing = set(selected) - passed - {name.split("/", 1)[0] for name in passed}
        if missing:
            raise ValueError(f"Missing passing compatibility tests in {bundle}: {sorted(missing)}")


def record(mode: str, plan: str) -> None:
    bundle = RESULTS / mode / f"{plan}.xcresult"
    summary = xcresult(bundle, "summary")
    configs = {item["testPlanConfiguration"]["configurationName"] for item in summary["devicesAndConfigurations"]}
    spec = json.loads((IOS / f"{plan}.xctestplan").read_text(encoding="utf-8"))
    targets = {entry["target"]["name"] for entry in spec["testTargets"]}
    if mode == "variants":
        targets = set(ui_test_variants())
    if mode == "compatibility":
        selection = json.loads((IOS / "compatibility-tests.json").read_text(encoding="utf-8"))[plan]
        targets = set(selection)
    part = os.environ.get("PACT_IOS_TEST_PART", "") if plan == "Pact" else ""
    if part == "2":
        targets -= {"PactTests"}
    suffix = f"-{part}" if part else ""
    retried: list[str] = []
    nodes = xcresult(bundle, "tests")["testNodes"]
    tests = inventory(nodes, targets, retried)
    if mode == "compatibility":
        require_selection(selection, tests)
    if summary["result"] not in ({"Passed", "Failed"} if retried else {"Passed"}) or configs != {MODES[mode]}:
        raise ValueError(f"Invalid result or configuration for {plan} {mode}")
    if sum(map(len, tests.values())) != summary["totalTestCount"]:
        raise ValueError(f"Incomplete inventory for {plan} {mode}")
    INVENTORY.mkdir(parents=True, exist_ok=True)
    output = INVENTORY / f"{mode}-{plan}{suffix}.json"
    output.write_text(json.dumps(tests, sort_keys=True) + "\n", encoding="utf-8")
    (INVENTORY / f"retried-{mode}-{plan}{suffix}.json").write_text(json.dumps(sorted(retried)) + "\n", encoding="utf-8")
    report(f"- {plan} ({MODES[mode]}): the tests took {test_seconds(nodes):.0f} s. "
           f"{summary['passedTests']} passed, {summary['skippedTests']} skipped.")
    if retried:
        report(f"- {plan} ({MODES[mode]}): {len(retried)} tests passed only on the retry: {', '.join(sorted(retried))}.")
    if "PactUITests" in tests:
        times = ui_launch_times(bundle, tests["PactUITests"])
        if times:
            report(f"- XCUITest app launch to next action ({MODES[mode]}). "
                   f"{len(times)} launches, {sum(times):.1f} s total, {max(times):.1f} s longest.")
        else:
            report("- Xcode did not record the launch intervals.")


WARM_UP = "WarmUpUITests/testTheApplicationLaunches()"

def warm_up_line(mode: str, seconds: int, code: int, nodes: list[dict] | None) -> str:
    """Give the job-summary line of the warm-up launch. A failed warm-up does not fail the job."""
    case: dict | None = None

    def visit(node: dict) -> None:
        nonlocal case
        if node.get("nodeIdentifier") == WARM_UP:
            case = node
        for child in node.get("children", []):
            visit(child)

    for node in nodes or []:
        visit(node)
    result = case["result"] if case else "not run"
    launch = f", the launch took {case['durationInSeconds']:.1f} s" if case and "durationInSeconds" in case else ""
    line = f"- Warm-up launch ({MODES[mode]}): {result} in {seconds} s{launch}."
    if code != 0 or result != "Passed":
        line += " The UI tests run after it. Read WarmUp.xcresult if the first UI test also fails."
    return line

def warm_up(mode: str, seconds: int, code: int) -> None:
    bundle = RESULTS / mode / "WarmUp.xcresult"
    try:
        nodes = xcresult(bundle, "tests")["testNodes"]
    except (OSError, subprocess.CalledProcessError, ValueError, KeyError):
        nodes = None
    report(warm_up_line(mode, seconds, code, nodes))

def load(directory: Path, mode: str, plan: str) -> dict[str, list[list[str]]]:
    """Read the inventory of a mode: one file, or both files of an application plan that ran in two parts."""
    whole = directory / f"{mode}-{plan}.json"
    if whole.exists() or plan != "Pact":
        return json.loads(whole.read_text(encoding="utf-8"))
    merged: dict[str, list[list[str]]] = {}
    for part in ("1", "2"):
        half = json.loads((directory / f"{mode}-{plan}-{part}.json").read_text(encoding="utf-8"))
        for bundle, cases in half.items():
            merged.setdefault(bundle, []).extend(cases)
    for bundle, cases in merged.items():
        if len({identifier for identifier, _ in cases}) != len(cases):
            raise ValueError(f"Both parts of {plan} {mode} ran the same test of {bundle}")
        cases.sort()
    return merged


def compare(directory: Path) -> None:
    for plan in PLANS:
        inventories = {mode: load(directory, mode, plan) for mode in CONFIGURATIONS}
        reference = inventories["default"]
        for mode in ("address", "thread"):
            other = inventories[mode]
            different = sorted(k for k in reference.keys() | other.keys() if reference.get(k) != other.get(k))
            if not reference or different:
                raise ValueError(f"Test inventory differs for {plan} {mode} in {different}")
        line = f"- {plan} ran the same {sum(map(len, reference.values()))} tests in all three configurations."
        if plan == "Pact":
            extra = load(directory, "variants", plan)
            line += f" The variants mode ran {compare_variants(reference, extra)} more in the Default configuration."
        report(line)


def compare_variants(reference: dict[str, list[list[str]]], extra: dict[str, list[list[str]]]) -> int:
    """Require that the variants mode ran each variant and only the variants."""
    variants = ui_test_variants()
    if extra.keys() != variants.keys():
        raise ValueError(f"Unexpected or missing variant bundles: {sorted(extra.keys() ^ variants.keys())}")
    for bundle, entries in variants.items():
        ran = [identifier for identifier, _ in extra[bundle]]
        passed = [identifier for identifier, status in extra[bundle] if status == "Passed"]
        outside = [identifier for identifier in ran if not is_variant(identifier, entries)]
        unused = sorted(entry for entry in entries if not any(is_variant(identifier, {entry}) for identifier in passed))
        repeated = [identifier for identifier, _ in reference.get(bundle, []) if is_variant(identifier, entries)]
        if outside or unused or repeated:
            raise ValueError(
                f"Variants of {bundle}: ran outside the list {outside}, did not pass {unused}, "
                f"ran also in the configurations {repeated}"
            )
    return sum(map(len, extra.values()))


if __name__ == "__main__":
    if sys.argv[1:] == ["compare"]:
        compare(INVENTORY)
    elif len(sys.argv) == 5 and sys.argv[1] == "warm-up" and sys.argv[2] in MODES:
        warm_up(sys.argv[2], int(sys.argv[3]), int(sys.argv[4]))
    elif len(sys.argv) == 3 and sys.argv[1] in MODES and sys.argv[2] in PLANS:
        record(sys.argv[1], sys.argv[2])
    else:
        sys.exit("usage: ios_results.py compare | warm-up MODE SECONDS CODE | MODE Pact|PactPackages (MODE: default|variants|compatibility|address|thread)")
