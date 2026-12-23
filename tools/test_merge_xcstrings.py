# SPDX-License-Identifier: MPL-2.0
"""Tests of tools/merge_xcstrings.py on a real rebase, in which main is "ours"."""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

TOOL = Path(__file__).resolve().parent / "merge_xcstrings.py"


def catalog(separator: str, **languages: str) -> str:
    units = {tag: {"stringUnit": {"state": "translated", "value": value}} for tag, value in sorted(languages.items())}
    data = {"sourceLanguage": "en", "strings": {"Yes": {"localizations": units}}}
    return json.dumps(data, indent=2, ensure_ascii=False, separators=(",", separator)) + "\n"


class MergeXcstringsTest(unittest.TestCase):
    def conflict(self, ours: str, theirs: str, separator: str = " : ") -> tuple[int, str]:
        with tempfile.TemporaryDirectory() as folder:
            file = Path(folder) / "Localizable.xcstrings"

            def git(*arguments: str) -> None:
                identity = ["-c", "user.name=t", "-c", "user.email=t@t.invalid", "-c", "commit.gpgsign=false"]
                subprocess.run(["git", *identity, *arguments], cwd=folder, capture_output=True, check=arguments[0] != "rebase")

            def commit(text: str) -> None:
                file.write_text(text, encoding="utf-8")
                git("add", ".")
                git("commit", "-m", "m")

            git("init", "-b", "main")
            (Path(folder) / ".gitattributes").write_text((TOOL.parents[1] / ".gitattributes").read_text())
            commit(catalog(separator, ru="Да"))
            git("checkout", "-b", "other")
            commit(theirs)
            git("checkout", "main")
            commit(ours)
            git("rebase", "main", "other")
            status = subprocess.run([sys.executable, str(TOOL)], cwd=folder, capture_output=True, check=False)
            return status.returncode, file.read_text(encoding="utf-8")

    def test_two_languages_join_in_the_style_of_the_file(self) -> None:
        for separator in (" : ", ": "):
            code, text = self.conflict(
                catalog(separator, ja="はい", ru="Да"), catalog(separator, ko="네", ru="Да"), separator
            )
            self.assertEqual((code, text), (0, catalog(separator, ja="はい", ko="네", ru="Да")))

    def test_a_removed_text_stays_removed_when_the_other_side_only_translated_it(self) -> None:
        removed = json.dumps({"sourceLanguage": "en", "strings": {}}, indent=2, separators=(",", " : ")) + "\n"
        for ours, theirs in ((removed, catalog(" : ", fr="Oui", ru="Да")), (catalog(" : ", fr="Oui", ru="Да"), removed)):
            code, text = self.conflict(ours, theirs)
            self.assertEqual((code, json.loads(text)["strings"]), (0, {}))

    def test_two_texts_of_one_language_stay_in_conflict(self) -> None:
        code, text = self.conflict(catalog(" : ", fr="Oui", ru="Да"), catalog(" : ", fr="Si", ru="Да"))
        self.assertEqual(code, 1)
        self.assertEqual(text, catalog(" : ", fr="Oui", ru="Да"))

    def test_a_conflict_keeps_the_other_translations(self) -> None:
        code, text = self.conflict(catalog(" : ", fr="Oui", ru="Да"), catalog(" : ", fr="Si", ko="네", ru="Да"))
        self.assertEqual((code, text), (1, catalog(" : ", fr="Oui", ko="네", ru="Да")))

    def test_a_translation_of_a_changed_english_text_needs_a_decision(self) -> None:
        for ours, theirs in (({"en": "Yes!"}, {"fr": "Oui"}), ({"fr": "Oui"}, {"en": "Yes!"})):
            code, text = self.conflict(catalog(" : ", ru="Да", **ours), catalog(" : ", ru="Да", **theirs))
            self.assertEqual((code, text), (1, catalog(" : ", ru="Да", en="Yes!", fr="Oui")))

    def test_a_duplicate_key_is_an_error(self) -> None:
        duplicate = catalog(" : ", fr="Oui", ru="Да").replace('"Yes" :', '"Yes" : {}, "Yes" :')
        code, _ = self.conflict(duplicate, catalog(" : ", ko="네", ru="Да"))
        self.assertEqual(code, 1)


if __name__ == "__main__":
    unittest.main()
