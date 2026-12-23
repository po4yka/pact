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
test combines the Info.plist file and generated build settings. Conflicting
values and conditional overrides require a review.

The model evaluates boolean expressions with DEBUG. Other flags can have
either value. This source check covers the patterns below. It cannot inspect
a compiled binary, resolve Swift aliases or evaluate string interpolation.
"""

from __future__ import annotations

import json
import plistlib
import re
import unittest
from collections.abc import Iterable, Iterator
from dataclasses import dataclass
from pathlib import Path

from check_claims import SWIFT_LITERAL
from test_ios_entitlements import CONFIGURATION, app_configurations
from test_mobile_localization import LANGUAGES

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


AUDIO_ACCESS = (
    r"\s*\.\s*(?:requestAccess|authorizationStatus|default)\s*"
    r"\(\s*for\s*:\s*(?:AVMediaType\s*\.\s*|\.)audio\b"
)
RULES: tuple[Rule, ...] = (
    Rule(
        "NSCameraUsageDescription",
        re.compile(r"\b(?:AVCaptureDevice(?!" + AUDIO_ACCESS + r")|AVCaptureSession|DataScannerViewController)\b"),
    ),
    Rule("NSBluetoothAlwaysUsageDescription", re.compile(r"\b(?:CBCentralManager|CBPeripheralManager)\b")),
    Rule(
        "NSFaceIDUsageDescription",
        re.compile(r"\bLAContext\b|\.deviceOwnerAuthentication\w*|\.userPresence\b|\.biometry\w+\b"),
    ),
    Rule("NSContactsUsageDescription", re.compile(r"\bCNContactStore\b")),
    Rule("NSLocationWhenInUseUsageDescription", re.compile(r"\bCLLocationManager\b")),
    Rule(
        "NSMicrophoneUsageDescription",
        re.compile(r"\b(?:AVAudioRecorder|requestRecordPermission)\b|\bAVCaptureDevice" + AUDIO_ACCESS),
    ),
    Rule("NSPhotoLibraryUsageDescription", re.compile(r"\bPHPhotoLibrary\b")),
    Rule("NFCReaderUsageDescription", re.compile(r"\bNFC\w*ReaderSession\b")),
    Rule("NSUserTrackingUsageDescription", re.compile(r"\bATTrackingManager\b")),
    Rule("NSLocalNetworkUsageDescription", re.compile(r"\bNWBrowser\b|\bNetServiceBrowser\b")),
)
PURPOSE_KEYS = frozenset(rule.key for rule in RULES)
SWIFT_TOKEN = re.compile(r"//[^\n]*|/\*|" + SWIFT_LITERAL.pattern, re.DOTALL)
BLOCK_MARKER = re.compile(r"/\*|\*/")
EXPORTED_TYPE = re.compile(r'\bUTType\s*\(\s*exportedAs\s*:\s*(?:"(\d+)"\s*(?=[,)]))?')
INCOMING_TYPES = {"dev.po4yka.pact.capsule": "pact", "dev.po4yka.pact.invite": "pactinvite"}
OPEN_URL = re.compile(r"\.onOpenURL\b")
INFOPLIST_KEY = re.compile(r'(?m)^\s*"?INFOPLIST_KEY_(\w+)"?\s*=\s*("(?:[^"\\]|\\.)*"|[^;]*);')
INFOPLIST_FILE = re.compile(r'(?m)^\s*"?INFOPLIST_FILE"?\s*=\s*"?([^";]+)"?;')
DIRECTIVE = re.compile(r"^\s*#(if|elseif|else|endif)\b(.*)$")


def condition_configurations(condition: str) -> tuple[frozenset[str], frozenset[str]]:
    """Returns the configurations where `condition` can be true, and where it is surely true."""
    text = condition.strip()
    if text == "DEBUG":
        return DEBUG_ONLY, DEBUG_ONLY
    depth = 0
    operator = None
    for token in re.finditer(r"\(|\)|&&|\|\|", text):
        if token[0] == "(":
            depth += 1
        elif token[0] == ")":
            depth -= 1
        elif depth == 0:
            operator = token
            if token[0] == "||":
                break
    if operator:
        left, left_certain = condition_configurations(text[:operator.start()])
        right, right_certain = condition_configurations(text[operator.end():])
        if operator[0] == "||":
            return left | right, left_certain | right_certain
        return left & right, left_certain & right_certain
    if text.startswith("!"):
        possible, certain = condition_configurations(text[1:])
        return CONFIGURATIONS - certain, CONFIGURATIONS - possible
    if text.startswith("(") and text.endswith(")"):
        return condition_configurations(text[1:-1])
    return CONFIGURATIONS, frozenset()


def swift_code(text: str) -> tuple[str, list[str]]:
    """Remove comments and replace strings with indices for the exported types."""
    parts = []
    literals = []
    offset = 0
    while match := SWIFT_TOKEN.search(text, offset):
        parts.append(text[offset:match.start()])
        offset = match.end()
        if match[0] == "/*":
            depth = 1
            for marker in BLOCK_MARKER.finditer(text, offset):
                depth += 1 if marker[0] == "/*" else -1
                if not depth:
                    offset = marker.end()
                    break
            else:
                raise ValueError("Unclosed block comment")
            parts.append(" ")
        elif not match[0].startswith("//"):
            parts.append(f'"{len(literals)}"')
            literals.append(match[2] if match[2] is not None else match[1])
        parts.append("\n" * text.count("\n", match.start(), offset))
    return "".join(parts) + text[offset:], literals


def line_configurations(text: str) -> Iterator[tuple[str, frozenset[str]]]:
    """Yield each code line with the configurations that can compile it."""
    stack: list[tuple[frozenset[str], frozenset[str]]] = []
    active = CONFIGURATIONS
    for number, line in enumerate(text.split("\n"), start=1):
        directive = DIRECTIVE.match(line)
        if directive is None:
            yield line, active
            continue
        kind, condition = directive.groups()
        if kind == "if":
            possible, certain = condition_configurations(condition)
            stack.append((active, certain))
            active = active & possible
        elif not stack:
            raise ValueError(f"line {number}: #{kind} without #if")
        elif kind == "elseif":
            parent, taken = stack[-1]
            possible, certain = condition_configurations(condition)
            stack[-1] = (parent, taken | certain)
            active = (parent - taken) & possible
        elif kind == "else":
            parent, taken = stack[-1]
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


def code_needs(sources: Iterable[tuple[str, str]]) -> dict[str, Needs]:
    needs = {name: Needs({}, {}) for name in CONFIGURATIONS}
    for where, text in sources:
        source, literals = swift_code(text)
        lines = list(line_configurations(source))
        for name, found in needs.items():
            code = "\n".join(line for line, active in lines if name in active)
            for rule in RULES:
                if rule.pattern.search(code):
                    found.keys.setdefault(rule.key, where)
            for index in EXPORTED_TYPE.findall(code):
                if not index:
                    raise ValueError(f"{where}: expected a literal exported type identifier")
                found.exported_types.setdefault(literals[int(index)], where)
            if OPEN_URL.search(code) and found.opens_urls is None:
                found.opens_urls = where
    return needs


def info_plist(settings: str) -> dict[str, object]:
    """Returns the Info.plist content of one configuration of the application target."""
    if re.search(r"\b(?:GENERATE_INFOPLIST_FILE|INFOPLIST_FILE|INFOPLIST_KEY_\w+)\[", settings):
        raise ValueError("Conditional Info.plist settings need a separate check for each SDK")
    content: dict[str, object] = {}
    path = INFOPLIST_FILE.search(settings)
    if path is not None:
        content.update(plistlib.loads((IOS / path.group(1)).read_bytes()))
    for key, value in INFOPLIST_KEY.findall(settings):
        value = json.loads(value) if value.startswith('"') else value.strip()
        if key in content and content[key] != value:
            raise ValueError(f"Conflicting Info.plist values for {key}")
        content[key] = value
    return content


def exported_types(content: dict[str, object]) -> dict[str, dict]:
    declarations = content.get("UTExportedTypeDeclarations", [])
    assert isinstance(declarations, list)
    return {item["UTTypeIdentifier"]: item for item in declarations}


class InfoPlistTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        project = (IOS / "Pact.xcodeproj" / "project.pbxproj").read_text(encoding="utf-8")
        cls.settings = app_configurations(project)
        cls.plists = {name: info_plist(s) for name, s in cls.settings.items()}
        cls.needs = code_needs(
            (str(path.relative_to(ROOT)), path.read_text(encoding="utf-8")) for path in swift_files(SOURCE_ROOTS)
        )
        cls.project = project

    def test_the_target_has_the_two_configurations(self) -> None:
        self.assertEqual(set(self.plists), set(CONFIGURATIONS))
        for settings in self.settings.values():
            self.assertIn("GENERATE_INFOPLIST_FILE = YES;", settings)

    def test_only_debug_defines_debug(self) -> None:
        self.assertNotRegex(self.project, r'OTHER_SWIFT_FLAGS[^;]*-D\s*DEBUG\b')
        self.assertNotIn("SWIFT_ACTIVE_COMPILATION_CONDITIONS[", self.project)
        debug = set()
        for config in CONFIGURATION.finditer(self.project):
            settings = config["settings"]
            if "PRODUCT_BUNDLE_IDENTIFIER" in settings:
                continue
            if re.search(r"SWIFT_ACTIVE_COMPILATION_CONDITIONS = [^;]*\bDEBUG\b", settings):
                debug.add(config["name"])
        self.assertEqual(debug, DEBUG_ONLY)
        for settings in self.settings.values():
            self.assertNotIn("SWIFT_ACTIVE_COMPILATION_CONDITIONS", settings)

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
            for key in sorted(k for k in content if k.endswith("UsageDescription")):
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
                self.assertIsInstance(document_types, list)
                handled = set()
                for entry in document_types:
                    self.assertIn(entry.get("CFBundleTypeRole"), {"Viewer", "Editor"})
                    types = entry.get("LSItemContentTypes")
                    self.assertIsInstance(types, list)
                    handled.update(types)
                declared = exported_types(content)
                for identifier, extension in INCOMING_TYPES.items():
                    self.assertIn(identifier, handled)
                    self.assertIn(identifier, declared)
                    tags = declared[identifier].get("UTTypeTagSpecification", {})
                    extensions = tags.get("public.filename-extension", [])
                    self.assertIsInstance(extensions, list)
                    self.assertIn(extension, extensions)

    def test_each_purpose_string_has_each_localization(self) -> None:
        catalog = json.loads((IOS / "Pact" / "InfoPlist.xcstrings").read_text(encoding="utf-8"))
        strings = catalog["strings"]
        for name, content in self.plists.items():
            for key in sorted(PURPOSE_KEYS & content.keys()):
                with self.subTest(configuration=name, key=key):
                    self.assertIn(key, strings)
                    localizations = strings[key].get("localizations", {})
                    self.assertEqual(sorted(localizations), sorted(LANGUAGES))
                    for language in LANGUAGES:
                        unit = localizations.get(language, {}).get("stringUnit", {})
                        self.assertEqual(unit.get("state"), "translated", language)
                        self.assertIsInstance(unit.get("value"), str, language)
                        self.assertTrue(unit["value"].strip(), language)
                    self.assertEqual(localizations["en"]["stringUnit"]["value"], content[key])


class PreprocessorTest(unittest.TestCase):
    def lines(self, text: str) -> dict[str, frozenset[str]]:
        return {line.strip(): active for line, active in line_configurations(swift_code(text)[0]) if line.strip()}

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

    def test_conditions_ignore_comments_and_keep_unknown_paths(self) -> None:
        lines = self.lines(
            "#if DEBUG // trial\na\n#else\nb\n#endif\n"
            "#if os(iOS) // DEBUG\nc\n#elseif !(DEBUG)\nd\n#else\ne\n#endif\n"
            "#if !(DEBUG && canImport(X))\nf\n#else\ng\n#endif"
        )
        self.assertEqual(lines["a"], DEBUG_ONLY)
        self.assertEqual(lines["b"], RELEASE_ONLY)
        self.assertEqual(lines["c"], CONFIGURATIONS)
        self.assertEqual(lines["d"], RELEASE_ONLY)
        self.assertEqual(lines["e"], DEBUG_ONLY)
        self.assertEqual(lines["f"], CONFIGURATIONS)
        self.assertEqual(lines["g"], DEBUG_ONLY)

    def test_disjunction_and_mixed_capture(self) -> None:
        lines = self.lines("#if DEBUG || os(iOS)\na\n#else\nb\n#endif")
        self.assertEqual(lines, {"a": CONFIGURATIONS, "b": RELEASE_ONLY})
        source = "AVCaptureDevice.default(for: .audio)\nAVCaptureDevice.requestAccess(for: .video)"
        needs = code_needs([("Camera.swift", source)])
        for found in needs.values():
            self.assertEqual(set(found.keys), {"NSCameraUsageDescription", "NSMicrophoneUsageDescription"})

    def test_only_code_and_active_exports_count(self) -> None:
        source = (
            '/* /* inner */ CNContactStore()\n#if DEBUG\n*/\n'
            'let label = "CBCentralManager"\n'
            'let url = "https://example.org"; let context = LAContext()\n'
            '#if DEBUG\nlet type = UTType(\n exportedAs: "dev.example.test")\n'
            '#else\nAVCaptureDevice.requestAccess(\n for: .audio)\n#endif'
        )
        found = code_needs([("Example.swift", source)])
        self.assertEqual(set(found["Debug"].keys), {"NSFaceIDUsageDescription"})
        self.assertEqual(set(found["Release"].keys), {"NSFaceIDUsageDescription", "NSMicrophoneUsageDescription"})
        self.assertEqual(set(found["Debug"].exported_types), {"dev.example.test"})
        self.assertFalse(found["Release"].exported_types)

    def test_unresolved_type_identifiers_do_not_pass_silently(self) -> None:
        with self.assertRaisesRegex(ValueError, "Types.swift"):
            code_needs([("Types.swift", "let type = UTType(exportedAs: identifier)")])

    def test_conditional_plist_overrides_are_not_ignored(self) -> None:
        with self.assertRaises(ValueError):
            info_plist('\n"INFOPLIST_KEY_NSCameraUsageDescription[sdk=iphoneos*]" = "";')

    def test_conflicting_plist_sources_fail(self) -> None:
        with self.assertRaisesRegex(ValueError, "PactTrialEntitlements"):
            info_plist('INFOPLIST_FILE = "Trial-Info.plist";\nINFOPLIST_KEY_PactTrialEntitlements = other;')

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
