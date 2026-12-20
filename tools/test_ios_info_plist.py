# SPDX-License-Identifier: MPL-2.0
"""Checks that the Info.plist of each configuration matches the code it builds.

App Store Connect rejects an upload whose binary uses a protected API without
the purpose string of that API in the Info.plist (error 90683). Most features of
the trial path compile only in Debug (`#if DEBUG`), so the Debug and the Release
Info.plist of the application target differ (docs/PLATFORM-STACK.md §4.10).

The test reads the Swift sources of the application target and of the local
packages that it links. For each configuration it finds the uses of the APIs in
`RULES` that the configuration compiles, and requires the matching Info.plist
keys. It also requires that each exported type of the code is declared, and it
rejects a purpose string that no code of that configuration needs. The
Info.plist of a configuration is the file of `INFOPLIST_FILE` with the
`INFOPLIST_KEY_` build settings of the configuration on top.

The preprocessor model knows `DEBUG` only. A branch of any other condition is
counted in each configuration where its parent branch compiles.
"""

from __future__ import annotations

import json
import plistlib
import re
import unittest
from collections.abc import Iterable, Iterator
from dataclasses import dataclass
from pathlib import Path

from test_ios_entitlements import app_configurations

ROOT = Path(__file__).resolve().parent.parent
IOS = ROOT / "apps" / "ios"
CONFIGURATIONS = frozenset({"Debug", "Release"})
DEBUG_ONLY = frozenset({"Debug"})
RELEASE_ONLY = frozenset({"Release"})
SOURCE_ROOTS = (IOS / "Pact", *sorted((IOS / "Packages").glob("*/Sources")))


@dataclass(frozen=True)
class Rule:
    """An API whose use needs a purpose string in the Info.plist."""

    key: str
    pattern: re.Pattern[str]


RULES: tuple[Rule, ...] = (
    Rule(
        "NSCameraUsageDescription",
        re.compile(r"\b(?:AVCaptureDevice|AVCaptureSession|DataScannerViewController)\b"),
    ),
    Rule("NSBluetoothAlwaysUsageDescription", re.compile(r"\b(?:CBCentralManager|CBPeripheralManager)\b")),
    Rule(
        "NSFaceIDUsageDescription",
        re.compile(r"\bLAContext\b|\.deviceOwnerAuthentication\w*|\.userPresence\b|\.biometry\w+\b"),
    ),
    Rule("NSContactsUsageDescription", re.compile(r"\bCNContactStore\b")),
    Rule("NSLocationWhenInUseUsageDescription", re.compile(r"\bCLLocationManager\b")),
    Rule("NSMicrophoneUsageDescription", re.compile(r"\bAVAudioRecorder\b|\brequestRecordPermission\b")),
    Rule("NSPhotoLibraryUsageDescription", re.compile(r"\bPHPhotoLibrary\b")),
    Rule("NFCReaderUsageDescription", re.compile(r"\bNFC\w*ReaderSession\b")),
    Rule("NSUserTrackingUsageDescription", re.compile(r"\bATTrackingManager\b")),
    Rule("NSLocalNetworkUsageDescription", re.compile(r"\bNWBrowser\b|\bNetServiceBrowser\b")),
)
PURPOSE_KEYS = frozenset(rule.key for rule in RULES)
EXPORTED_TYPE = re.compile(r'UTType\(\s*exportedAs:\s*"([^"]+)"')
OPEN_URL = re.compile(r"\.onOpenURL\b")
INFOPLIST_KEY = re.compile(r'\n\s*INFOPLIST_KEY_(\w+) = ("(?:[^"\\]|\\.)*"|[^;]*);')
INFOPLIST_FILE = re.compile(r'\n\s*INFOPLIST_FILE = "?([^";]+)"?;')
DIRECTIVE = re.compile(r"^\s*#(if|elseif|else|endif)\b(.*)$")


def condition_configurations(condition: str) -> tuple[frozenset[str], frozenset[str]]:
    """Returns the configurations where `condition` can be true, and where it is surely true."""
    text = condition.strip()
    if "||" in text or not re.search(r"\bDEBUG\b", text):
        return CONFIGURATIONS, frozenset()
    negated = re.search(r"!\s*DEBUG\b", text) is not None
    possible = RELEASE_ONLY if negated else DEBUG_ONLY
    exact = re.fullmatch(r"!?\s*DEBUG", text) is not None
    return possible, possible if exact else frozenset()


def line_configurations(text: str) -> Iterator[tuple[str, frozenset[str]]]:
    """Yields each code line of a Swift file with the configurations that compile it."""
    stack: list[tuple[frozenset[str], frozenset[str], frozenset[str]]] = []
    active = CONFIGURATIONS
    for number, line in enumerate(text.splitlines(), start=1):
        directive = DIRECTIVE.match(line)
        if directive is None:
            yield line.split("//", 1)[0], active
            continue
        kind, condition = directive.groups()
        if kind == "if":
            possible, certain = condition_configurations(condition)
            stack.append((active, certain, possible))
            active = active & possible
        elif not stack:
            raise ValueError(f"line {number}: #{kind} without #if")
        elif kind == "elseif":
            parent, taken, _ = stack[-1]
            possible, certain = condition_configurations(condition)
            stack[-1] = (parent, taken | certain, possible)
            active = (parent - taken) & possible
        elif kind == "else":
            parent, taken, _ = stack[-1]
            active = parent - taken
        else:
            active = stack.pop()[0]
    if stack:
        raise ValueError("#if without #endif")


def swift_files(roots: Iterable[Path]) -> Iterator[Path]:
    for root in roots:
        yield from sorted(root.rglob("*.swift"))


@dataclass
class Needs:
    """What the code of one configuration needs from its Info.plist."""

    keys: dict[str, str]
    exported_types: dict[str, str]
    opens_urls: str | None = None


def code_needs(files: Iterable[Path]) -> dict[str, Needs]:
    needs = {name: Needs({}, {}) for name in CONFIGURATIONS}
    for path in files:
        where = str(path.relative_to(ROOT))
        text = path.read_text(encoding="utf-8")
        for line, configurations in line_configurations(text):
            for name in configurations:
                found = needs[name]
                for rule in RULES:
                    if rule.pattern.search(line):
                        found.keys.setdefault(rule.key, where)
                for identifier in EXPORTED_TYPE.findall(line):
                    found.exported_types.setdefault(identifier, where)
                if OPEN_URL.search(line) and found.opens_urls is None:
                    found.opens_urls = where
    return needs


def info_plist(settings: str) -> dict[str, object]:
    """Returns the Info.plist content of one configuration of the application target."""
    content: dict[str, object] = {}
    path = INFOPLIST_FILE.search(settings)
    if path is not None:
        content.update(plistlib.loads((IOS / path.group(1)).read_bytes()))
    for key, value in INFOPLIST_KEY.findall(settings):
        content[key] = value.strip('"')
    return content


def exported_types(content: dict[str, object]) -> set[str]:
    declarations = content.get("UTExportedTypeDeclarations", [])
    assert isinstance(declarations, list)
    return {item["UTTypeIdentifier"] for item in declarations}


class InfoPlistTest(unittest.TestCase):
    def setUp(self) -> None:
        project = (IOS / "Pact.xcodeproj" / "project.pbxproj").read_text(encoding="utf-8")
        self.plists = {name: info_plist(s) for name, s in app_configurations(project).items()}
        self.needs = code_needs(swift_files(SOURCE_ROOTS))

    def test_the_target_has_the_two_configurations(self) -> None:
        self.assertEqual(set(self.plists), set(CONFIGURATIONS))

    def test_each_used_api_has_a_purpose_string(self) -> None:
        for name, content in self.plists.items():
            for key, where in self.needs[name].keys.items():
                with self.subTest(configuration=name, key=key, source=where):
                    value = content.get(key)
                    self.assertIsInstance(value, str)
                    assert isinstance(value, str)
                    self.assertTrue(value.strip())

    def test_each_purpose_string_has_a_use(self) -> None:
        for name, content in self.plists.items():
            for key in PURPOSE_KEYS & content.keys():
                with self.subTest(configuration=name, key=key):
                    self.assertIn(key, self.needs[name].keys)

    def test_each_exported_type_is_declared(self) -> None:
        for name, content in self.plists.items():
            declared = exported_types(content)
            for identifier, where in self.needs[name].exported_types.items():
                with self.subTest(configuration=name, type=identifier, source=where):
                    self.assertIn(identifier, declared)

    def test_an_app_that_opens_files_declares_document_types(self) -> None:
        for name, content in self.plists.items():
            where = self.needs[name].opens_urls
            if where is None:
                continue
            with self.subTest(configuration=name, source=where):
                document_types = content.get("CFBundleDocumentTypes")
                self.assertTrue(document_types or content.get("CFBundleURLTypes"))

    def test_each_purpose_string_has_each_localization(self) -> None:
        catalog = json.loads((IOS / "Pact" / "InfoPlist.xcstrings").read_text(encoding="utf-8"))
        strings = catalog["strings"]
        for name, content in self.plists.items():
            for key in sorted(PURPOSE_KEYS & content.keys()):
                with self.subTest(configuration=name, key=key):
                    self.assertIn(key, strings)
                    localizations = strings[key].get("localizations", {})
                    self.assertEqual(sorted(localizations), ["en", "ru"])
                    self.assertEqual(localizations["en"]["stringUnit"]["value"], content[key])


class PreprocessorTest(unittest.TestCase):
    def lines(self, text: str) -> dict[str, frozenset[str]]:
        return {line.strip(): active for line, active in line_configurations(text) if line.strip()}

    def test_debug_branches(self) -> None:
        lines = self.lines(
            "a\n#if DEBUG\n  b\n#else\n  c\n#endif\n"
            "#if !DEBUG\n  d\n#endif\n#if DEBUG && canImport(X)\n  e\n#else\n  f\n#endif\n"
        )
        self.assertEqual(lines["a"], CONFIGURATIONS)
        self.assertEqual(lines["b"], DEBUG_ONLY)
        self.assertEqual(lines["c"], RELEASE_ONLY)
        self.assertEqual(lines["d"], RELEASE_ONLY)
        self.assertEqual(lines["e"], DEBUG_ONLY)
        self.assertEqual(lines["f"], CONFIGURATIONS)

    def test_other_conditions_follow_the_parent(self) -> None:
        lines = self.lines(
            "#if DEBUG\n#if targetEnvironment(simulator)\n  a\n#elseif os(iOS)\n  b\n"
            "#else\n  c\n#endif\n#endif\n#if canImport(Y)\n  d\n#endif\n"
        )
        self.assertEqual(lines["a"], DEBUG_ONLY)
        self.assertEqual(lines["b"], DEBUG_ONLY)
        self.assertEqual(lines["c"], DEBUG_ONLY)
        self.assertEqual(lines["d"], CONFIGURATIONS)

    def test_a_comment_is_not_code(self) -> None:
        needs = self.lines("/// Uses CBCentralManager.\nlet a = 1 // CBCentralManager\n")
        self.assertNotIn("CBCentralManager", "".join(needs))

    def test_unbalanced_directives_fail(self) -> None:
        with self.assertRaises(ValueError):
            list(line_configurations("#if DEBUG\n"))
        with self.assertRaises(ValueError):
            list(line_configurations("#endif\n"))

    def test_info_plist_reads_the_file_and_the_build_settings(self) -> None:
        settings = (
            '\n\t\t\t\tINFOPLIST_FILE = "Trial-Info.plist";'
            '\n\t\t\t\tINFOPLIST_KEY_NSCameraUsageDescription = "Scans codes; fast.";'
            "\n\t\t\t\tINFOPLIST_KEY_ITSAppUsesNonExemptEncryption = YES;"
        )
        content = info_plist(settings)
        self.assertEqual(content["NSCameraUsageDescription"], "Scans codes; fast.")
        self.assertEqual(content["ITSAppUsesNonExemptEncryption"], "YES")
        self.assertIn("UTExportedTypeDeclarations", content)


if __name__ == "__main__":
    unittest.main()
