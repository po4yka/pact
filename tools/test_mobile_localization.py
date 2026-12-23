# SPDX-License-Identifier: MPL-2.0
"""Check that each language of tools/languages.json is complete in both mobile clients."""

from __future__ import annotations

import json
import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APPS = ROOT / "apps"
# The keys are the one list of the application languages (docs/DESIGN.md §6.1).
LANGUAGES = json.loads((ROOT / "tools/languages.json").read_text(encoding="utf-8"))
TRANSLATIONS = [tag for tag in LANGUAGES if tag != "en"]
# CLDR cardinal plural categories of each language.
PLURALS = {
    "en": {"one", "other"},
    "de": {"one", "other"},
    "tr": {"one", "other"},
    "es": {"one", "many", "other"},
    "fr": {"one", "many", "other"},
    "it": {"one", "many", "other"},
    "pt": {"one", "many", "other"},
    "ru": {"one", "few", "many", "other"},
    "ja": {"other"},
    "ko": {"other"},
    "zh": {"other"},
}
TEXT_ELEMENTS = ("string", "plurals", "string-array")


def arguments(text: str) -> list[tuple[int, str]]:
    """Compare types by argument position, including reordered translations."""
    slots = re.findall(r"%(?:(\d+)\$)?(lld|llu|@|d|s)", text.replace("%%", ""))
    placeholders = [(0, name) for name in re.findall(r"\$\{\w+\}", text)]
    return sorted([(int(slot) if slot else i, kind) for i, (slot, kind) in enumerate(slots, 1)] + placeholders)


def categories(tag: str) -> set[str]:
    return PLURALS[tag.split("-")[0]]


def qualifier(tag: str) -> str:
    """The Android resource qualifier of a language tag."""
    language, _, rest = tag.partition("-")
    if not rest:
        return language
    return f"{language}-r{rest}" if len(rest) == 2 else f"b+{language}+{rest}"


def built(path: Path) -> bool:
    return bool({"build", ".build"} & set(path.relative_to(APPS).parts))


def android_texts(folder: Path) -> dict[tuple[str, str], ET.Element]:
    return {
        (entry.tag, entry.attrib["name"]): entry
        for file in sorted(folder.glob("*.xml"))
        for entry in ET.parse(file).getroot()
        if entry.tag in TEXT_ELEMENTS and entry.get("translatable") != "false"
    }


class MobileLocalizationTest(unittest.TestCase):
    def check_text(self, source: str, target: str | None) -> None:
        self.assertTrue((target or "").strip())
        self.assertEqual(arguments(source), arguments(target))

    def check_plural(self, tag: str, source: str, items: dict[str, str]) -> None:
        self.assertLessEqual(categories(tag), items.keys(), "a plural category is missing")
        for quantity, text in items.items():
            self.assertTrue(text.strip(), quantity)
            # A category such as "one" can leave the number out.
            self.assertLessEqual(set(arguments(text)), set(arguments(source)), quantity)
        self.assertEqual(arguments(source), arguments(items["other"]))

    def test_android_resources_have_each_language(self) -> None:
        folders = [
            folder
            for folder in (APPS / "android").rglob("res/values")
            if not built(folder) and android_texts(folder)
        ]
        self.assertTrue(folders)
        expected = {f"values-{qualifier(tag)}" for tag in TRANSLATIONS}
        for folder in folders:
            english = android_texts(folder)
            present = {other.name for other in folder.parent.glob("values-*") if android_texts(other)}
            self.assertEqual(present, expected, folder.parent)
            for tag in LANGUAGES:
                translated = folder if tag == "en" else folder.parent / f"values-{qualifier(tag)}"
                texts = android_texts(translated)
                self.assertEqual(english.keys(), texts.keys(), translated)
                for (kind, name), source in english.items():
                    with self.subTest(folder=str(translated.relative_to(APPS)), name=name):
                        self.check_android(tag, kind, source, texts[kind, name])

    def check_android(self, tag: str, kind: str, source: ET.Element, target: ET.Element) -> None:
        def text(entry: ET.Element) -> str:
            return "".join(entry.itertext())

        if kind == "plurals":
            other = next(item for item in source if item.get("quantity") == "other")
            self.check_plural(tag, text(other), {item.get("quantity", ""): text(item) for item in target})
        elif kind == "string-array":
            self.assertEqual(len(source), len(target))
            for english, translated in zip(source, target):
                self.check_text(text(english), text(translated))
        else:
            self.check_text(text(source), text(target))
            if source.get("name") == "text_locale":
                self.assertEqual(text(target), tag)

    def test_ios_catalogs_have_each_language(self) -> None:
        catalogs = [file for file in (APPS / "ios").rglob("*.xcstrings") if not built(file)]
        names = {file.name for file in catalogs}
        self.assertEqual(names, {"Localizable.xcstrings", "InfoPlist.xcstrings", "AppShortcuts.xcstrings"})
        for file in catalogs:
            messages = json.loads(file.read_text(encoding="utf-8"))["strings"]
            self.assertTrue(messages, file)
            for key, message in messages.items():
                locales = message["localizations"]
                english = locales.get("en", {})
                if "variations" in english:
                    source = english["variations"]["plural"]["other"]["stringUnit"]["value"]
                else:
                    source = english.get("stringUnit", {}).get("value", key)
                with self.subTest(file=str(file.relative_to(APPS)), key=key):
                    self.assertLessEqual(locales.keys(), LANGUAGES.keys())
                    if len(arguments(key)) == 1:
                        self.assertNotRegex(key, r"%\d\$", "iOS looks up one argument as %@")
                for tag in TRANSLATIONS:
                    with self.subTest(file=str(file.relative_to(APPS)), key=key, language=tag):
                        entry = locales[tag]
                        if "variations" in entry:
                            units = {name: case["stringUnit"] for name, case in entry["variations"]["plural"].items()}
                            self.check_plural(tag, source, {name: unit["value"] for name, unit in units.items()})
                        else:
                            units = {"": entry["stringUnit"]}
                            self.check_text(source, units[""]["value"])
                        for unit in units.values():
                            self.assertEqual(unit["state"], "translated")

    def test_declared_languages_agree_with_the_resources(self) -> None:
        for module in ("app", "exchange"):
            build = (APPS / f"android/{module}/build.gradle.kts").read_text(encoding="utf-8")
            declared = re.search(r"localeFilters \+=\s*listOf\(([^)]*)\)", build)
            self.assertEqual(
                set(re.findall(r'"([^"]+)"', declared[1])), {qualifier(tag) for tag in LANGUAGES}, module
            )
        for project in ("Pact.xcodeproj", "Exchange/Exchange.xcodeproj"):
            text = (APPS / "ios" / project / "project.pbxproj").read_text(encoding="utf-8")
            regions = re.search(r"knownRegions = \(([^)]*)\)", text)[1]
            declared = {entry.strip().strip('"') for entry in regions.split(",") if entry.strip()}
            self.assertEqual(declared, {*LANGUAGES, "Base"}, project)

    def test_each_language_names_its_banned_claims(self) -> None:
        for tag, patterns in LANGUAGES.items():
            self.assertTrue(patterns, tag)
            self.assertIn(tag.split("-")[0], PLURALS)


if __name__ == "__main__":
    unittest.main()
