# SPDX-License-Identifier: MPL-2.0
"""An Arabic or Hebrew text keeps its direction and the order of the values in it.

Android and iOS take the direction of a paragraph from its first letter with a direction. A text
that starts with "Pact" or with a value thus starts with a right-to-left mark. Each inserted string
is in a first-strong isolate (docs/DESIGN.md §6.1).
"""

import json
import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

APPS = Path(__file__).resolve().parents[1] / "apps"
LANGUAGES = (
    ("ar", "ar", re.compile(r"[\u0621-\u064a]")),
    ("he", "iw", re.compile(r"[\u05d0-\u05ea]")),
)
BEFORE_LETTER = re.compile(r"[A-Za-z]|%")
STRING_ARGUMENT = re.compile(r"%(?:\d\$)?[s@]")
MARK, ISOLATE, END = "\u200f", "\u2068", "\u2069"


def texts_of(language: str, qualifier: str):
    for file in APPS.rglob(f"res/values-{qualifier}/*.xml"):
        if "build" not in file.parts:
            for text in ET.parse(file).getroot().itertext():
                escaped = re.sub(r"\\u([0-9A-F]{4})", lambda m: chr(int(m[1], 16)), text)
                yield file.name, escaped
    for file in APPS.rglob("*.xcstrings"):
        if not {"build", ".build"} & set(file.parts):
            for message in json.loads(file.read_text(encoding="utf-8"))["strings"].values():
                entry = message["localizations"][language]
                if "stringSet" in entry:
                    for value in entry["stringSet"]["values"]:
                        yield file.name, value
                    continue
                cases = entry.get("variations", {}).get("plural", {}).values() or [entry]
                for case in cases:
                    yield file.name, case["stringUnit"]["value"]


class RightToLeftDirectionTest(unittest.TestCase):
    def test_right_to_left_texts_keep_their_direction(self) -> None:
        for language, qualifier, letter in LANGUAGES:
            texts = [t for t in texts_of(language, qualifier) if letter.search(t[1])]
            self.assertTrue(texts, language)
            for name, text in texts:
                with self.subTest(language=language, file=name, text=text):
                    start = text[: letter.search(text).start()].replace("${applicationName}", "")
                    if BEFORE_LETTER.search(start):
                        self.assertTrue(text.startswith(MARK), "starts with a left-to-right part")
                    for match in STRING_ARGUMENT.finditer(text):
                        self.assertEqual(text[match.start() - 1 : match.start()], ISOLATE)
                        self.assertEqual(text[match.end() : match.end() + 1], END)


if __name__ == "__main__":
    unittest.main()
