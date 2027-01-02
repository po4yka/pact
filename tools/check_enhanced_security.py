#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Enhanced Security check of the iOS application (docs/STATIC-ANALYSIS.md §5.6).

docs/ARCHITECTURE.md §13.5 requires Enhanced Security with enforced hardware
memory tagging. Soft mode MUST NOT stay in the release configuration by
accident. The script checks three inputs:

1. The entitlements files of the application target `Pact` and of the share
   extension `PactShare`: each required key has its exact value. A different
   `com.apple.security.hardened-process` key is a defect, so a key that
   weakens the protection cannot pass.
2. The project file: the checked build settings have no conditional value,
   for example `CODE_SIGN_ENTITLEMENTS[sdk=iphonesimulator*]` or
   `[arch=arm64]`. A conditional value can change the real build without a
   change of the values that `xcodebuild -showBuildSettings` gives.
3. The build settings of both targets in each configuration of the project,
   for the device SDK and for the simulator SDK, from
   `xcodebuild -showBuildSettings -json`: Enhanced Security is on, and each
   target signs with its checked entitlements file.

`apps/ios/check-enhanced-security.sh` runs this script, then builds the
Release configuration for a device to show that the application links with
the prebuilt Rust XCFramework.

Exit status: 0 when no defect is found, 1 when a defect is found, 2 when an
input cannot be read. Standard library only (Python 3.9 or later).
"""

from __future__ import annotations

import json
import plistlib
import re
import subprocess
import sys
import xml.parsers.expat
from collections.abc import Mapping, Sequence
from pathlib import Path

REPOSITORY: Path = Path(__file__).resolve().parent.parent
PROJECT: Path = REPOSITORY / "apps/ios/Pact.xcodeproj"
PROJECT_FILE: Path = PROJECT / "project.pbxproj"
TARGETS: tuple[str, ...] = ("Pact", "PactShare")
REQUIRED_CONFIGURATIONS: tuple[str, ...] = ("Debug", "Release")
SDKS: tuple[str, ...] = ("iphoneos", "iphonesimulator")

PREFIX: str = "com.apple.security.hardened-process"

REQUIRED_ENTITLEMENTS: Mapping[str, object] = {
    PREFIX: True,
    f"{PREFIX}.enhanced-security-version-string": "2",
    f"{PREFIX}.platform-restrictions-string": "2",
    f"{PREFIX}.dyld-ro": True,
    f"{PREFIX}.hardened-heap": True,
    f"{PREFIX}.checked-allocations": True,
    f"{PREFIX}.checked-allocations.enable-pure-data": True,
}

FORBIDDEN_REASONS: Mapping[str, str] = {
    f"{PREFIX}.checked-allocations.soft-mode": (
        "soft mode logs a tag mismatch in place of a stop of the process"
    ),
    f"{PREFIX}.no-guard-objects": "it turns off guard objects",
}

REQUIRED_SETTINGS: Mapping[str, str] = {
    "ENABLE_ENHANCED_SECURITY": "YES",
    "IPHONEOS_DEPLOYMENT_TARGET": "26.0",
}

FORBIDDEN_SETTINGS: Mapping[str, str] = {
    "CODE_SIGN_ALLOW_ENTITLEMENTS_MODIFICATION": "YES",
}

CONDITIONAL_SETTING: re.Pattern[str] = re.compile(
    r"\b(" + "|".join(["CODE_SIGN_ENTITLEMENTS", *REQUIRED_SETTINGS, *FORBIDDEN_SETTINGS]) + r")\["
)


class CheckError(Exception):
    """An input of the check cannot be read."""


def entitlement_defects(entitlements: Mapping[str, object]) -> list[str]:
    """Returns one line for each defect of the entitlements."""
    defects = []
    for key, expected in REQUIRED_ENTITLEMENTS.items():
        if key not in entitlements:
            defects.append(f"entitlement `{key}` is missing")
            continue
        actual = entitlements[key]
        if type(actual) is not type(expected) or actual != expected:
            defects.append(f"entitlement `{key}` is {actual!r}, not {expected!r}")
    for key in sorted(entitlements):
        if key in REQUIRED_ENTITLEMENTS:
            continue
        if key == PREFIX or key.startswith(f"{PREFIX}."):
            reason = FORBIDDEN_REASONS.get(key, "it is not in the table of ARCHITECTURE.md §13.5")
            defects.append(f"entitlement `{key}` is present: {reason}")
    return defects


def conditional_setting_defects(project_text: str) -> list[str]:
    """Returns one line for each conditional value of a checked build setting."""
    names = sorted({match.group(1) for match in CONDITIONAL_SETTING.finditer(project_text)})
    return [f"project file: build setting {name} has a conditional value" for name in names]


def entitlements_setting(target: str) -> str:
    """Returns the required CODE_SIGN_ENTITLEMENTS of a target."""
    return f"{target}/{target}.entitlements"


def setting_defects(label: str, settings: Mapping[str, str], target: str) -> list[str]:
    """Returns one line for each defect of the build settings of a configuration."""
    defects = []
    required = {**REQUIRED_SETTINGS, "CODE_SIGN_ENTITLEMENTS": entitlements_setting(target)}
    for name, expected in required.items():
        actual = settings.get(name)
        if actual != expected:
            defects.append(f"{label}: build setting {name} is {actual!r}, not {expected!r}")
    for name, refused in FORBIDDEN_SETTINGS.items():
        if settings.get(name) == refused:
            defects.append(f"{label}: build setting {name} is {refused!r}")
    return defects


def configuration_defects(configurations: Sequence[str]) -> list[str]:
    """Returns one line for each required configuration that the project does not have."""
    return [
        f"project: configuration {name} is missing"
        for name in REQUIRED_CONFIGURATIONS
        if name not in configurations
    ]


def parse_configurations(text: str) -> list[str]:
    """Returns the configurations of the project from `xcodebuild -list -json`."""
    try:
        configurations = json.loads(text)["project"]["configurations"]
    except (json.JSONDecodeError, KeyError, TypeError) as error:
        raise CheckError(f"the output of `xcodebuild -list` is not usable: {error}") from error
    if not isinstance(configurations, list) or not all(
        isinstance(name, str) for name in configurations
    ):
        raise CheckError("the configurations of the project are not a list of names")
    return configurations


def parse_build_settings(text: str, target: str) -> Mapping[str, str]:
    """Returns the build settings of the target from `xcodebuild -showBuildSettings -json`."""
    try:
        entries = json.loads(text)
    except json.JSONDecodeError as error:
        raise CheckError(f"the output of xcodebuild is not JSON: {error}") from error
    if not isinstance(entries, list):
        raise CheckError("the output of xcodebuild is not a list")
    matches = [
        entry
        for entry in entries
        if isinstance(entry, dict) and entry.get("target") == target
    ]
    if len(matches) != 1:
        raise CheckError(f"xcodebuild gave {len(matches)} entries for the target {target}, not 1")
    settings = matches[0].get("buildSettings")
    if not isinstance(settings, dict):
        raise CheckError("the entry of the target has no build settings")
    return settings


def read_entitlements(path: Path) -> Mapping[str, object]:
    try:
        with path.open("rb") as file:
            value = plistlib.load(file)
    except (OSError, plistlib.InvalidFileException, ValueError, xml.parsers.expat.ExpatError) as error:
        raise CheckError(f"cannot read {path}: {error}") from error
    if not isinstance(value, dict):
        raise CheckError(f"{path} is not a dictionary")
    return value


def read_text(path: Path) -> str:
    try:
        return path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as error:
        raise CheckError(f"cannot read {path}: {error}") from error


def run_xcodebuild(arguments: Sequence[str]) -> str:
    command = ["xcodebuild", *arguments, "-project", str(PROJECT)]
    try:
        result = subprocess.run(command, capture_output=True, text=True, check=False)
    except OSError as error:
        raise CheckError(f"cannot run xcodebuild: {error}") from error
    if result.returncode != 0:
        raise CheckError(f"xcodebuild exited with {result.returncode}:\n{result.stderr.strip()}")
    return result.stdout


def list_configurations() -> list[str]:
    return parse_configurations(run_xcodebuild(["-list", "-json"]))


def show_build_settings(target: str, configuration: str, sdk: str) -> Mapping[str, str]:
    arguments = ["-showBuildSettings", "-json", "-target", target]
    arguments += ["-configuration", configuration, "-sdk", sdk]
    return parse_build_settings(run_xcodebuild(arguments), target)


def main(argv: Sequence[str]) -> int:
    if len(argv) > 1:
        print(f"usage: {argv[0]}", file=sys.stderr)
        return 2
    checked = 0
    try:
        defects = []
        for target in TARGETS:
            path = REPOSITORY / "apps/ios" / entitlements_setting(target)
            defects += [f"{target}: {line}" for line in entitlement_defects(read_entitlements(path))]
        defects += conditional_setting_defects(read_text(PROJECT_FILE))
        configurations = list_configurations()
        defects += configuration_defects(configurations)
        for target in TARGETS:
            for configuration in configurations:
                for sdk in SDKS:
                    settings = show_build_settings(target, configuration, sdk)
                    label = f"{target}, {configuration} ({sdk})"
                    defects += setting_defects(label, settings, target)
                    checked += 1
    except CheckError as error:
        print(f"error: {error}", file=sys.stderr)
        return 2
    if defects:
        for defect in defects:
            print(f"error: {defect}", file=sys.stderr)
        return 1
    print(
        f"Enhanced Security: {len(REQUIRED_ENTITLEMENTS)} entitlements and "
        f"{checked} sets of target, configuration and SDK checked."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
