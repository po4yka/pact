# SPDX-License-Identifier: MPL-2.0
"""Check that each language of tools/languages.json is complete in both mobile clients.

The keys of that file are the one list of the languages (docs/DESIGN.md §6.1).
PLURALS has the CLDR cardinal categories. In the languages of ONE_IS_1, the
category "one" is only the number 1, so a text can leave the number out.
QUALIFIERS has the Android folders that differ from the tag: the Compose
libraries have Chinese texts only with a region, and the resource filter drops
them when it names a script. Android knows Hebrew and Indonesian by their old codes.
"""

from __future__ import annotations

import json
import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APPS = ROOT / "apps"
LANGUAGES = json.loads((ROOT / "tools/languages.json").read_text(encoding="utf-8"))
TRANSLATIONS = [tag for tag in LANGUAGES if tag != "en"]
PLURALS = {
    "en": {"one", "other"},
    "de": {"one", "other"},
    "tr": {"one", "other"},
    "es": {"one", "many", "other"},
    "fr": {"one", "many", "other"},
    "it": {"one", "many", "other"},
    "pt": {"one", "many", "other"},
    "ar": {"zero", "one", "two", "few", "many", "other"},
    "cs": {"one", "few", "many", "other"},
    "da": {"one", "other"},
    "el": {"one", "other"},
    "fi": {"one", "other"},
    "he": {"one", "two", "other"},
    "hi": {"one", "other"},
    "hu": {"one", "other"},
    "ka": {"one", "other"},
    "nb": {"one", "other"},
    "nl": {"one", "other"},
    "pl": {"one", "few", "many", "other"},
    "ro": {"one", "few", "other"},
    "ru": {"one", "few", "many", "other"},
    "sv": {"one", "other"},
    "uk": {"one", "few", "many", "other"},
    "id": {"other"},
    "ms": {"other"},
    "th": {"other"},
    "vi": {"other"},
    "ja": {"other"},
    "ko": {"other"},
    "zh": {"other"},
}
ONE_IS_1 = {
    *("en", "ar", "cs", "da", "de", "el", "es", "fi", "he", "hu"),
    *("it", "ka", "nb", "nl", "pl", "ro", "sv", "tr"),
}
QUALIFIERS = {"he": "iw", "id": "in", "zh-Hans": "zh-rCN", "zh-Hant": "zh-rTW"}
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
    if tag in QUALIFIERS:
        return QUALIFIERS[tag]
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
            if quantity == "one" and tag.split("-")[0] in ONE_IS_1:
                self.assertLessEqual(set(arguments(text)), set(arguments(source)), quantity)
            else:
                self.assertEqual(arguments(text), arguments(source), quantity)

    def test_android_resources_have_each_language(self) -> None:
        folders = sorted(
            {
                folder.parent / "values"
                for folder in (APPS / "android").rglob("res/values*")
                if not built(folder) and android_texts(folder)
            }
        )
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
        self.assertFalse([folder for folder in (APPS / "ios").rglob("*.lproj") if not built(folder)])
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
                        if "variations" in english and len(categories(tag)) > 1:
                            self.assertIn("variations", entry, "the text needs plural forms")
                        if "variations" in entry:
                            units = {name: case["stringUnit"] for name, case in entry["variations"]["plural"].items()}
                            self.check_plural(tag, source, {name: unit["value"] for name, unit in units.items()})
                        else:
                            units = {"": entry["stringUnit"]}
                            self.check_text(source, units[""]["value"])
                        for unit in units.values():
                            self.assertEqual(unit["state"], "translated")

    def test_exchange_reviews_deny_a_payment(self) -> None:
        """Rust gives no words for a review, so only the client texts carry this limit."""
        denials = {"en": "No payment is authorized.", "ru": "Этот тест не разрешает никаких платежей."}
        for tag, denial in denials.items():
            folder = "values" if tag == "en" else f"values-{qualifier(tag)}"
            texts = android_texts(APPS / "android/exchange/src/main/res" / folder)
            for name in ("request_review", "quorum_review_identity", "quorum_review_relationship"):
                self.assertTrue("".join(texts["string", name].itertext()).endswith(denial), (tag, name))
        catalog = APPS / "ios/Exchange/App/Localizable.xcstrings"
        messages = json.loads(catalog.read_text(encoding="utf-8"))["strings"]
        for start in ("Test contact check\n", "Version 1 to 2 for the test", "Version 1 to 2 for only"):
            (key,) = [key for key in messages if key.startswith(start)]
            self.assertTrue(key.endswith(denials["en"]), key)
            russian = messages[key]["localizations"]["ru"]["stringUnit"]["value"]
            self.assertTrue(russian.endswith(denials["ru"]), key)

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
