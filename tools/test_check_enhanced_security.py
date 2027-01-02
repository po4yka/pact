# SPDX-License-Identifier: MPL-2.0
"""Tests of tools/check_enhanced_security.py."""

from __future__ import annotations

import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import check_enhanced_security as ces

SOFT_MODE = "com.apple.security.hardened-process.checked-allocations.soft-mode"
CHECKED = "com.apple.security.hardened-process.checked-allocations"
VERSION = "com.apple.security.hardened-process.enhanced-security-version-string"


def good_entitlements() -> dict[str, object]:
    return dict(ces.REQUIRED_ENTITLEMENTS)


def good_settings() -> dict[str, str]:
    return {
        "ENABLE_ENHANCED_SECURITY": "YES",
        "IPHONEOS_DEPLOYMENT_TARGET": "26.0",
        "CODE_SIGN_ENTITLEMENTS": "Pact/Pact.entitlements",
        "CODE_SIGN_ALLOW_ENTITLEMENTS_MODIFICATION": "NO",
    }


class EntitlementDefectsTest(unittest.TestCase):
    def test_the_required_entitlements_have_no_defect(self) -> None:
        self.assertEqual(ces.entitlement_defects(good_entitlements()), [])

    def test_soft_mode_is_a_defect_with_each_value(self) -> None:
        for value in (True, False):
            entitlements = good_entitlements()
            entitlements[SOFT_MODE] = value
            defects = ces.entitlement_defects(entitlements)
            self.assertEqual(len(defects), 1)
            self.assertIn("soft-mode", defects[0])

    def test_no_guard_objects_is_a_defect(self) -> None:
        entitlements = good_entitlements()
        entitlements["com.apple.security.hardened-process.no-guard-objects"] = True
        self.assertEqual(len(ces.entitlement_defects(entitlements)), 1)

    def test_a_missing_key_is_a_defect(self) -> None:
        entitlements = good_entitlements()
        del entitlements[CHECKED]
        self.assertEqual(ces.entitlement_defects(entitlements), [f"entitlement `{CHECKED}` is missing"])

    def test_a_false_value_is_a_defect(self) -> None:
        entitlements = good_entitlements()
        entitlements[CHECKED] = False
        self.assertEqual(len(ces.entitlement_defects(entitlements)), 1)

    def test_an_integer_in_place_of_a_boolean_is_a_defect(self) -> None:
        entitlements = good_entitlements()
        entitlements[CHECKED] = 1
        self.assertEqual(len(ces.entitlement_defects(entitlements)), 1)

    def test_another_key_with_the_prefix_is_a_defect(self) -> None:
        entitlements = good_entitlements()
        entitlements["com.apple.security.hardened-process.checked-allocations.no-tagged-receive"] = True
        defects = ces.entitlement_defects(entitlements)
        self.assertEqual(len(defects), 1)
        self.assertIn("not in the table", defects[0])

    def test_a_key_of_another_area_is_permitted(self) -> None:
        entitlements = good_entitlements()
        entitlements["com.apple.developer.default-data-protection"] = "NSFileProtectionComplete"
        entitlements["com.apple.security.hardened-processing"] = True
        self.assertEqual(ces.entitlement_defects(entitlements), [])

    def test_a_different_version_is_a_defect(self) -> None:
        entitlements = good_entitlements()
        entitlements[VERSION] = "*"
        self.assertEqual(len(ces.entitlement_defects(entitlements)), 1)


class SettingDefectsTest(unittest.TestCase):
    def test_the_required_settings_have_no_defect(self) -> None:
        self.assertEqual(ces.setting_defects("Release", good_settings(), "Pact"), [])

    def test_each_target_requires_the_same_minimum_system(self) -> None:
        for target in ces.TARGETS:
            settings = good_settings()
            settings["CODE_SIGN_ENTITLEMENTS"] = ces.entitlements_setting(target)
            for version in ("18.0", "27.0"):
                with self.subTest(target=target, version=version):
                    settings["IPHONEOS_DEPLOYMENT_TARGET"] = version
                    defects = ces.setting_defects("Release", settings, target)
                    self.assertEqual(len(defects), 1)
                    self.assertIn("IPHONEOS_DEPLOYMENT_TARGET", defects[0])

    def test_enhanced_security_off_is_a_defect(self) -> None:
        settings = good_settings()
        settings["ENABLE_ENHANCED_SECURITY"] = "NO"
        defects = ces.setting_defects("Release", settings, "Pact")
        self.assertEqual(len(defects), 1)
        self.assertTrue(defects[0].startswith("Release: build setting ENABLE_ENHANCED_SECURITY"))

    def test_a_different_entitlements_file_is_a_defect(self) -> None:
        settings = good_settings()
        settings["CODE_SIGN_ENTITLEMENTS"] = "Pact/Debug.entitlements"
        self.assertEqual(len(ces.setting_defects("Release", settings, "Pact")), 1)

    def test_a_missing_setting_is_a_defect(self) -> None:
        settings = good_settings()
        del settings["CODE_SIGN_ENTITLEMENTS"]
        self.assertEqual(len(ces.setting_defects("Debug", settings, "Pact")), 1)

    def test_entitlements_modification_is_a_defect(self) -> None:
        settings = good_settings()
        settings["CODE_SIGN_ALLOW_ENTITLEMENTS_MODIFICATION"] = "YES"
        self.assertEqual(len(ces.setting_defects("Release", settings, "Pact")), 1)


class ConditionalSettingDefectsTest(unittest.TestCase):
    def test_plain_settings_have_no_defect(self) -> None:
        text = "CODE_SIGN_ENTITLEMENTS = Pact/Pact.entitlements;\nENABLE_ENHANCED_SECURITY = YES;\n"
        self.assertEqual(ces.conditional_setting_defects(text), [])

    def test_a_conditional_value_is_a_defect(self) -> None:
        text = (
            '"CODE_SIGN_ENTITLEMENTS[sdk=iphonesimulator*]" = Other.entitlements;\n'
            '"ENABLE_ENHANCED_SECURITY[arch=arm64]" = NO;\n'
        )
        self.assertEqual(
            ces.conditional_setting_defects(text),
            [
                "project file: build setting CODE_SIGN_ENTITLEMENTS has a conditional value",
                "project file: build setting ENABLE_ENHANCED_SECURITY has a conditional value",
            ],
        )

    def test_the_committed_project_file_has_no_defect(self) -> None:
        self.assertEqual(ces.conditional_setting_defects(ces.read_text(ces.PROJECT_FILE)), [])


class ParseConfigurationsTest(unittest.TestCase):
    def test_the_configurations_of_the_project(self) -> None:
        text = json.dumps({"project": {"configurations": ["Debug", "Release"], "name": "Pact"}})
        self.assertEqual(ces.parse_configurations(text), ["Debug", "Release"])

    def test_output_without_configurations_is_an_error(self) -> None:
        with self.assertRaises(ces.CheckError):
            ces.parse_configurations(json.dumps({"workspace": {}}))


class ParseBuildSettingsTest(unittest.TestCase):
    def test_the_settings_of_the_target(self) -> None:
        text = json.dumps(
            [
                {"target": "PactTests", "buildSettings": {"A": "1"}},
                {"target": "Pact", "buildSettings": {"A": "2"}},
            ]
        )
        self.assertEqual(ces.parse_build_settings(text, "Pact"), {"A": "2"})

    def test_output_that_is_not_json_is_an_error(self) -> None:
        with self.assertRaises(ces.CheckError):
            ces.parse_build_settings("Build settings for action build", "Pact")

    def test_a_missing_target_is_an_error(self) -> None:
        with self.assertRaises(ces.CheckError):
            ces.parse_build_settings(json.dumps([{"target": "Other", "buildSettings": {}}]), "Pact")


class ReadEntitlementsTest(unittest.TestCase):
    def test_the_committed_files_have_no_defect(self) -> None:
        for target in ces.TARGETS:
            path = ces.REPOSITORY / "apps/ios" / ces.entitlements_setting(target)
            self.assertEqual(ces.entitlement_defects(ces.read_entitlements(path)), [])

    def test_a_file_that_is_not_a_property_list_is_an_error(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "x.entitlements"
            path.write_text("not a property list")
            with self.assertRaises(ces.CheckError):
                ces.read_entitlements(path)

    def test_malformed_xml_is_an_error(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "x.entitlements"
            path.write_text('<?xml version="1.0"?><plist>')
            with self.assertRaises(ces.CheckError):
                ces.read_entitlements(path)


class MainTest(unittest.TestCase):
    def setUp(self) -> None:
        stack = contextlib.ExitStack()
        stack.enter_context(contextlib.redirect_stdout(io.StringIO()))
        stack.enter_context(contextlib.redirect_stderr(io.StringIO()))
        self.addCleanup(stack.close)

    def run_main(self, settings: dict[str, str], configurations: list[str] | None = None) -> int:
        names = ["Debug", "Release"] if configurations is None else configurations
        with mock.patch.object(ces, "list_configurations", return_value=names), mock.patch.object(
            ces,
            "show_build_settings",
            side_effect=lambda target, *_: {
                **settings, "CODE_SIGN_ENTITLEMENTS": ces.entitlements_setting(target)
            },
        ) as show:
            status = ces.main(["check"])
        self.calls = [call.args for call in show.call_args_list]
        return status

    def test_exit_status_0_without_a_defect(self) -> None:
        self.assertEqual(self.run_main(good_settings()), 0)

    def test_each_configuration_is_checked_for_both_sdks(self) -> None:
        self.run_main(good_settings(), ["Debug", "Release", "Distribution"])
        self.assertEqual(
            self.calls,
            [
                (target, name, sdk)
                for target in ("Pact", "PactShare")
                for name in ("Debug", "Release", "Distribution")
                for sdk in ("iphoneos", "iphonesimulator")
            ],
        )

    def test_exit_status_1_with_a_defect(self) -> None:
        settings = good_settings()
        settings["ENABLE_ENHANCED_SECURITY"] = "NO"
        self.assertEqual(self.run_main(settings), 1)

    def test_exit_status_1_without_the_release_configuration(self) -> None:
        self.assertEqual(self.run_main(good_settings(), ["Debug"]), 1)

    def test_exit_status_2_when_xcodebuild_fails(self) -> None:
        with mock.patch.object(ces, "list_configurations", side_effect=ces.CheckError("no Xcode")):
            self.assertEqual(ces.main(["check"]), 2)


if __name__ == "__main__":
    unittest.main()
