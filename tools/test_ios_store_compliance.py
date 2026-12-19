# SPDX-License-Identifier: MPL-2.0
"""Checks of the App Store declarations of the iOS application.

- The privacy manifest of each iOS application declares the disk space
  category. The SQLite library that rusqlite bundles into the Rust core calls
  `statfs` and `fstatfs` on Apple platforms (docs/PLATFORM-STACK.md §4.10).
- Each configuration of the application target declares
  `ITSAppUsesNonExemptEncryption` (docs/ARCHITECTURE.md §16.8). Without the key,
  App Store Connect holds each build until the export questions are answered.
"""

from __future__ import annotations

import plistlib
import re
import unittest
from pathlib import Path

from test_ios_entitlements import app_configurations

ROOT = Path(__file__).resolve().parent.parent
IOS = ROOT / "apps" / "ios"
MANIFESTS = (
    IOS / "Pact" / "PrivacyInfo.xcprivacy",
    IOS / "Exchange" / "App" / "PrivacyInfo.xcprivacy",
)
VAULT_MANIFEST = ROOT / "crates" / "pact-vault" / "Cargo.toml"


def accessed_reasons(manifest: Path) -> dict[str, list[str]]:
    """Returns the reasons of each required-reason API category of a manifest."""
    with manifest.open("rb") as handle:
        entries = plistlib.load(handle).get("NSPrivacyAccessedAPITypes", [])
    return {
        entry["NSPrivacyAccessedAPIType"]: entry["NSPrivacyAccessedAPITypeReasons"]
        for entry in entries
    }


class PrivacyManifestTest(unittest.TestCase):
    def test_the_vault_bundles_sqlite(self) -> None:
        """The disk space declaration is needed while the vault bundles SQLite.

        If the vault stops bundling it, review the declaration.
        """
        self.assertRegex(
            VAULT_MANIFEST.read_text(encoding="utf-8"),
            r'rusqlite = \{[^}]*features = \[[^\]]*"bundled"',
        )

    def test_each_manifest_declares_the_disk_space_reason(self) -> None:
        for manifest in MANIFESTS:
            with self.subTest(manifest=str(manifest.relative_to(ROOT))):
                reasons = accessed_reasons(manifest)
                self.assertEqual(
                    reasons.get("NSPrivacyAccessedAPICategoryDiskSpace"), ["E174.1"]
                )

    def test_the_manifests_declare_the_same_categories(self) -> None:
        self.assertEqual(*(accessed_reasons(manifest) for manifest in MANIFESTS))


class ExportComplianceTest(unittest.TestCase):
    def test_each_app_configuration_declares_non_exempt_encryption(self) -> None:
        project = (IOS / "Pact.xcodeproj" / "project.pbxproj").read_text(encoding="utf-8")
        configurations = app_configurations(project)
        self.assertEqual(sorted(configurations), ["Debug", "Release"])
        for name, settings in configurations.items():
            with self.subTest(configuration=name):
                self.assertRegex(
                    settings,
                    r"\n\s*INFOPLIST_KEY_ITSAppUsesNonExemptEncryption = YES;",
                )


if __name__ == "__main__":
    unittest.main()
