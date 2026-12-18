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


def sanitizer_skips() -> dict[str, list[str]]:
    """The tests of each target that only the Default configuration runs (README.md, "Scripts")."""
    data = json.loads((IOS / "sanitizer-skipped-tests.json").read_text(encoding="utf-8"))
    return {target: list(tests) for target, tests in data["targets"].items()}


def prepare(name: str, configuration: str, directory: Path) -> None:
    directory = directory.resolve()
    if name not in {"Pact", "PactPackages"} or directory == IOS:
        raise ValueError("Expected a test scheme and a separate output directory")
    plan = json.loads((IOS / f"{name}.xctestplan").read_text(encoding="utf-8"))
    plan["configurations"] = [item for item in plan["configurations"] if item["name"] == configuration]
    if len(plan["configurations"]) != 1:
        raise ValueError(f"Expected one configuration named {configuration}")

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

    skipped = sanitizer_skips() if configuration != "Default" else {}
    for entry in plan["testTargets"]:
        target = entry["target"]
        target["containerPath"] = relocate(target["containerPath"])
        if target["name"] in skipped:
            if "selectedTests" in entry:
                raise ValueError(f"{target['name']} selects tests, so it cannot skip more")
            entry["skippedTests"] = sorted(set(entry.get("skippedTests", [])) | set(skipped[target["name"]]))
    (directory / f"{name}.xctestplan").write_text(json.dumps(plan) + "\n", encoding="utf-8")


if __name__ == "__main__":
    prepare(sys.argv[1], sys.argv[2], Path(sys.argv[3]))
