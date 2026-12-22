# SPDX-License-Identifier: MPL-2.0
"""Check Russian UI resources against the English text in both mobile clients."""

from __future__ import annotations

import json
import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

APPS = Path(__file__).resolve().parents[1] / "apps"


def arguments(text: str) -> list[tuple[int, str]]:
    """Compare types by argument position, including reordered translations."""
    slots = re.findall(r"%(?:(\d+)\$)?(lld|llu|@|d|s)", text.replace("%%", ""))
    return sorted((int(slot) if slot else i, kind) for i, (slot, kind) in enumerate(slots, 1))


class MobileLocalizationTest(unittest.TestCase):
    def test_ios_catalogs_have_russian_text_with_the_same_arguments(self) -> None:
        ios = APPS / "ios"
        catalogs = [
            ios / folder / name
            for folder in ("Pact", "Exchange/App")
            for name in ("InfoPlist.xcstrings", "Localizable.xcstrings")
        ]
        for package in ("PactAbout", "PactDesign", "PactRequests", "PactVault"):
            catalogs.append(ios / f"Packages/{package}/Sources/{package}/Localizable.xcstrings")
        for file in catalogs:
            messages = json.loads(file.read_text(encoding="utf-8"))["strings"]
            self.assertTrue(messages, file)
            for key, message in messages.items():
                with self.subTest(bundle=file.parent.name, key=key):
                    locales = message["localizations"]
                    source = locales.get("en", {}).get("stringUnit", {}).get("value", key)
                    target = locales["ru"]["stringUnit"]
                    self.assertEqual(target["state"], "translated")
                    self.assertTrue(target["value"].strip())
                    self.assertEqual(arguments(source), arguments(target["value"]))
                    if len(arguments(key)) == 1:
                        self.assertNotRegex(key, r"%\d\$", "iOS looks up one argument as %@")

    def test_android_labels_and_arguments_match(self) -> None:
        modules = (
            "app",
            "exchange",
            "feature/about",
            "feature/request",
            "feature/vault",
            "core/designsystem",
        )
        for module in modules:
            resources = APPS / "android" / module / "src/main/res"
            english = self.strings(resources / "values")
            russian = self.strings(resources / "values-ru")
            self.assertTrue(english, module)
            self.assertEqual(english.keys(), russian.keys(), module)
            for key, text in english.items():
                with self.subTest(module=module, key=key):
                    self.assertTrue(russian[key].strip())
                    self.assertEqual(arguments(text), arguments(russian[key]))

    @staticmethod
    def strings(folder: Path) -> dict[str, str]:
        return {
            entry.attrib["name"]: "".join(entry.itertext())
            for file in folder.glob("*.xml")
            for entry in ET.parse(file).getroot().findall("string")
            if entry.get("translatable") != "false"
        }
