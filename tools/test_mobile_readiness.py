# SPDX-License-Identifier: MPL-2.0
"""Keep the release checklist and mobile guidance in sync with the Rust registry."""

from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
IOS = ROOT / "apps/ios/Packages"
ANDROID = ROOT / "apps/android"
KOTLIN = Path("kotlin/dev/po4yka/pact")


def variants(source, marker, pattern):
    body = source.read_text().split(marker, 1)[1].split("\n}", 1)[0]
    return [name.replace("_", "").upper() for name in re.findall(pattern, body, re.M)]


class MobileReadinessTest(unittest.TestCase):
    def test_every_operation_stage_has_a_shared_case_and_two_bindings(self):
        vectors = ROOT / "crates/pact-test-vectors/vectors/lifecycle.txt"
        rows = [line.split("|") for line in vectors.read_text().splitlines()
                if not line.startswith("#")]
        stages = [stage.replace("_", "") for stage, _ in rows]
        self.assertTrue(stages)
        self.assertEqual(len(stages), len(set(stages)))
        rust = ROOT / "crates/pact-ffi/src/lifecycle.rs"
        swift = IOS / "PactCoreFFI/Sources/PactCoreBindings/PactCoreBindings.swift"
        kotlin = ANDROID / "core/ffi/bindings/src/main" / KOTLIN / "core/ffi/generated/pact_ffi.kt"
        self.assertEqual(stages, variants(rust, "pub enum OperationStage", r"^    (\w+),"))
        self.assertEqual(stages, variants(swift, "public enum OperationStage", r"^    case (\w+)"))
        self.assertEqual(stages, variants(kotlin, "enum class OperationStage", r"^    (\w+)[,;]"))
        actions = variants(rust, "pub enum JournalNextAction", r"^    (\w+),")
        self.assertEqual(set(actions), {action.replace("_", "") for _, action in rows})
        roadmap = (ROOT / "docs/ROADMAP.md").read_text()
        self.assertIn(f"covers {len(rows)} stages", roadmap)

    def test_build_report_and_release_checklist_use_the_compiled_profiles(self):
        source = (ROOT / "crates/pact-types/src/profile.rs").read_text()
        names = dict(re.findall(r'Self::(\w+) => "(Pact-[^"]+)"', source))
        registry = {}
        for group, status in re.findall(r"^ +(.+?) => ProfileStatus::(\w+),", source, re.M):
            for key in re.findall(r"Self::(\w+)", group):
                registry[names[key]] = status
        self.assertTrue(registry)
        self.assertEqual(set(registry), set(names.values()))
        self.assertLessEqual(set(registry.values()), {"Candidate", "ImplementedCandidate"})
        checklist = (ROOT / "docs/RELEASE-READINESS.md").read_text()
        self.assertEqual(registry, dict(re.findall(r"\| `(Pact-[^`]+)` \| `(\w+)` \|", checklist)))
        self.assertIn("Production exchange is closed.", checklist)
        for report in (
            IOS / "PactVault/Sources/PactVault/VaultDiagnostics.swift",
            ANDROID / "feature/about/src/main" / KOTLIN / "feature/about/BuildDiagnostics.kt",
        ):
            with self.subTest(report=report.name):
                text = report.read_text()
                self.assertEqual(set(registry), set(re.findall(r'"(Pact-[\w-]+)"', text)))
                self.assertIn('"Public exchange: off"', text)
