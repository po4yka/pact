# SPDX-License-Identifier: MPL-2.0
"""Checks of the entitlements of the iOS application target.

docs/ARCHITECTURE.md §13.4 sets the default Data Protection class of the
application to Complete. On the iOS 27 simulator, a new file does not get the
default class, so these tests check the source of the setting: the entitlements file and the
build setting of the application target that uses it.
"""

from __future__ import annotations

import plistlib
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
IOS = ROOT / "apps" / "ios"
ENTITLEMENTS_SETTING = "Pact/Pact.entitlements"
APP_BUNDLE_ID = "dev.po4yka.pact"

CONFIGURATION = re.compile(
    r"/\* (?P<name>\w+) \*/ = \{\s*isa = XCBuildConfiguration;\s*"
    r"buildSettings = \{(?P<settings>.*?)\n\t\t\t\};",
    re.DOTALL,
)


def app_configurations(project: str) -> dict[str, str]:
    """Returns the build settings text of each configuration of the app target."""
    found: dict[str, str] = {}
    for match in CONFIGURATION.finditer(project):
        settings = match.group("settings")
        if re.search(rf"PRODUCT_BUNDLE_IDENTIFIER = {re.escape(APP_BUNDLE_ID)};", settings):
            found[match.group("name")] = settings
    return found


class EntitlementsFileTest(unittest.TestCase):
    def test_cloud_trial_adds_only_the_development_capabilities(self) -> None:
        base = plistlib.loads((IOS / ENTITLEMENTS_SETTING).read_bytes())
        trial = plistlib.loads((IOS / "Trial-Cloud.entitlements").read_bytes())
        additions = {
            "aps-environment": "development",
            "com.apple.developer.icloud-container-identifiers": ["iCloud.dev.po4yka.pact"],
            "com.apple.developer.icloud-services": ["CloudKit"],
        }
        self.assertTrue(base.keys().isdisjoint(additions))
        self.assertEqual(trial, {**base, **additions})
        info = plistlib.loads((IOS / "Trial-Info.plist").read_bytes())
        self.assertEqual(info["PactTrialEntitlements"], "$(CODE_SIGN_ENTITLEMENTS)")

    def test_insights_trial_adds_only_the_trust_insights_capability(self) -> None:
        base = plistlib.loads((IOS / ENTITLEMENTS_SETTING).read_bytes())
        trial = plistlib.loads((IOS / "Trial-Insights.entitlements").read_bytes())
        additions = {"com.apple.developer.trustinsights.base": ["InsightSuiteStandard"]}
        self.assertTrue(base.keys().isdisjoint(additions))
        self.assertEqual(trial, {**base, **additions})

    def test_default_data_protection_is_complete(self) -> None:
        with (IOS / ENTITLEMENTS_SETTING).open("rb") as handle:
            entitlements = plistlib.load(handle)
        self.assertEqual(
            entitlements.get("com.apple.developer.default-data-protection"),
            "NSFileProtectionComplete",
        )


class BuildSettingTest(unittest.TestCase):
    def test_each_app_configuration_signs_with_the_entitlements(self) -> None:
        project = (IOS / "Pact.xcodeproj" / "project.pbxproj").read_text(encoding="utf-8")
        configurations = app_configurations(project)
        self.assertEqual(sorted(configurations), ["Debug", "Release"])
        for name, settings in configurations.items():
            with self.subTest(configuration=name):
                self.assertRegex(
                    settings,
                    rf"\n\s*CODE_SIGN_ENTITLEMENTS = {re.escape(ENTITLEMENTS_SETTING)};",
                )
                self.assertNotIn("CODE_SIGN_ENTITLEMENTS[", settings)

    def test_parser_finds_only_the_app_target(self) -> None:
        project = (
            "\t\tA /* Debug */ = {\n\t\t\tisa = XCBuildConfiguration;\n"
            "\t\t\tbuildSettings = {\n\t\t\t\tPRODUCT_BUNDLE_IDENTIFIER = dev.po4yka.pact.tests;\n"
            "\t\t\t};\n"
            "\t\tB /* Release */ = {\n\t\t\tisa = XCBuildConfiguration;\n"
            "\t\t\tbuildSettings = {\n\t\t\t\tPRODUCT_BUNDLE_IDENTIFIER = dev.po4yka.pact;\n"
            "\t\t\t};\n"
        )
        self.assertEqual(sorted(app_configurations(project)), ["Release"])


if __name__ == "__main__":
    unittest.main()
