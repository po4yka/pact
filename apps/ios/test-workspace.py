#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Build a workspace for one test configuration without changing the shared plans."""

import json
import os
from pathlib import Path
import shutil
import sys
from xml.etree import ElementTree

IOS = Path(__file__).resolve().parent
WARM_UP_TARGET = "PactUITests"
WARM_UP = "WarmUpUITests"


def ui_test_variants() -> dict[str, list[str]]:
    """Give the tests that only the variants mode runs. See README.md, section Scripts."""
    return json.loads((IOS / "ui-test-variants.json").read_text(encoding="utf-8"))["targets"]


def select(plan: dict, mode: str) -> None:
    """Keep only the variants in the variants mode. Skip them in each other mode.

    The variants mode also selects the warm-up launch, which test.sh runs alone before the variants.
    """
    variants = ui_test_variants()
    entries = {entry["target"]["name"]: entry for entry in plan["testTargets"]}
    if not variants.keys() <= entries.keys():
        raise ValueError(f"The plan has no targets {sorted(variants.keys() - entries.keys())}")
    if mode == "variants":
        plan["testTargets"] = [entries[name] for name in sorted(variants)]
        for name, tests in variants.items():
            entries[name].pop("skippedTests", None)
            entries[name]["selectedTests"] = sorted(tests)
        entries[WARM_UP_TARGET]["selectedTests"] = sorted({*entries[WARM_UP_TARGET]["selectedTests"], WARM_UP})
        return
    for name, tests in variants.items():
        if "selectedTests" in entries[name]:
            raise ValueError(f"{name} has selected tests, so it cannot also skip the variants")
        entries[name]["skippedTests"] = sorted(set(entries[name].get("skippedTests", [])) | set(tests))


def prepare(name: str, configuration: str, directory: Path, mode: str = "default") -> None:
    directory = directory.resolve()
    if name not in {"Pact", "PactPackages"} or directory == IOS:
        raise ValueError("Expected a test scheme and a separate output directory")
    plan = json.loads((IOS / f"{name}.xctestplan").read_text(encoding="utf-8"))
    plan["configurations"] = [item for item in plan["configurations"] if item["name"] == configuration]
    if len(plan["configurations"]) != 1:
        raise ValueError(f"Expected one configuration named {configuration}")
    if mode == "variants" and (name != "Pact" or configuration != "Default"):
        raise ValueError("Only the Pact plan in the Default configuration has the variants mode")
    if mode == "compatibility":
        directory.mkdir(parents=True, exist_ok=True)
        if configuration != "Default":
            raise ValueError("The compatibility tests use the Default configuration")
        selection = json.loads((IOS / "compatibility-tests.json").read_text(encoding="utf-8"))[name]
        entries = {entry["target"]["name"]: entry for entry in plan["testTargets"]}
        plan["testTargets"] = [entries[target] for target in selection]
        if name == "Pact":
            ui = entries[WARM_UP_TARGET]
            ui.pop("skippedTests", None)
            ui["selectedTests"] = selection[WARM_UP_TARGET] + [WARM_UP]
        else:
            filters = [
                f"-only-testing:{bundle}/{suite}" if suite else f"-only-testing:{bundle}"
                for bundle, suites in selection.items() for suite in (suites or [""])
            ]
            (directory / "package-tests.txt").write_text("\n".join(filters) + "\n", encoding="utf-8")
    elif name == "Pact":
        select(plan, mode)

    workspace = directory / f"{name}CI.xcworkspace"
    schemes = workspace / "xcshareddata/xcschemes"
    schemes.mkdir(parents=True, exist_ok=True)
    if name == "Pact":
        source = IOS / "Pact.xcodeproj"
        references = ElementTree.fromstring(
            '<Workspace version="1.0"><FileRef location="group:Pact.xcodeproj"/></Workspace>'
        )
    else:
        source = IOS / "PactPackages.xcworkspace"
        references = ElementTree.parse(source / "contents.xcworkspacedata").getroot()
        lock = Path("xcshareddata/swiftpm/Package.resolved")
        (workspace / lock).parent.mkdir(exist_ok=True)
        shutil.copyfile(source / lock, workspace / lock)

    def relocate(reference: str) -> str:
        kind, path = reference.split(":", 1)
        return f"{kind}:{os.path.relpath(IOS / path, directory)}"

    for entry in references.findall("FileRef"):
        entry.set("location", relocate(entry.attrib["location"]))
    ElementTree.ElementTree(references).write(workspace / "contents.xcworkspacedata")

    scheme = ElementTree.parse(source / f"xcshareddata/xcschemes/{name}.xcscheme")
    for target in scheme.iter("BuildableReference"):
        target.set("ReferencedContainer", relocate(target.attrib["ReferencedContainer"]))
    plans = scheme.find("TestAction/TestPlans")
    plans.clear()
    ElementTree.SubElement(plans, "TestPlanReference", reference=f"container:{name}.xctestplan", default="YES")
    scheme.write(schemes / f"{name}CI.xcscheme")

    for entry in plan["testTargets"]:
        target = entry["target"]
        target["containerPath"] = relocate(target["containerPath"])
    (directory / f"{name}.xctestplan").write_text(json.dumps(plan) + "\n", encoding="utf-8")


if __name__ == "__main__":
    prepare(sys.argv[1], sys.argv[2], Path(sys.argv[3]), *sys.argv[4:5])
