# SPDX-License-Identifier: MPL-2.0
"""Keep the motion of the two applications on the shared tokens (docs/DESIGN.md §2.5).

- Codes and amounts change in one frame. Only the count helper `countTransition` of
  `PactMotion.swift` can use `numericText` or another content transition, and only the reviewed
  files below call the helper. Each one shows a count, not a code or an amount.
- Each Swift animation comes from `PactMotion`. Each Compose animation takes its spec from
  `MaterialTheme.motionScheme`, so no source file builds a curve or a spring of its own.
- An animated replacement of content in Compose (`AnimatedContent`, `Crossfade`) is permitted only
  in the reviewed files below. Each one changes a screen or a pane, not a code or an amount.
"""

from __future__ import annotations

import re
import unittest
from pathlib import Path

APPS = Path(__file__).resolve().parents[1] / "apps"
IOS = APPS / "ios"
ANDROID = APPS / "android"

TOKENS = IOS / "Packages/PactDesign/Sources/PactDesign/PactMotion.swift"

SWIFT_TRANSITION = re.compile(r"\bnumericText\b|\bcontentTransition\(")
SWIFT_COUNT = re.compile(r"\.countTransition\(")
SWIFT_CURVE = re.compile(
    r"\.(smooth|snappy|bouncy|spring|interactiveSpring|interpolatingSpring|easeIn|easeOut|easeInOut"
    r"|timingCurve)\b|\b(withAnimation|animation)\(\s*\.(linear|default)\b|\bSpring\(|\bwithAnimation\s*\{|\bphaseAnimator\b|\bkeyframeAnimator\b"
)
KOTLIN_CURVE = re.compile(
    r"\b(tween|spring|keyframes|keyframesWithSpline|snap|repeatable|infiniteRepeatable|SpringSpec|TweenSpec)"
    r"\s*(<[^>]*>)?\s*\("
)
KOTLIN_REPLACEMENT = re.compile(r"\b(AnimatedContent|Crossfade)\s*\(")

REVIEWED_COUNTS = {
    "Pact/RequestPractice.swift",
    "Packages/PactVault/Sources/PactVault/VaultDetail.swift",
    "Packages/PactVault/Sources/PactVault/VaultOverview.swift",
}

REVIEWED_REPLACEMENTS = {
    "feature/about/src/main/kotlin/dev/po4yka/pact/feature/about/AboutNavigation.kt",
    "feature/vault/src/main/kotlin/dev/po4yka/pact/feature/vault/VaultOverview.kt",
}


def swift_sources() -> list[Path]:
    roots = [IOS / "Pact", IOS / "Exchange/App", *sorted((IOS / "Packages").glob("*/Sources"))]
    return sorted(
        path
        for root in roots
        for path in root.rglob("*.swift")
        if not {"PactCoreBindings", "PactTrialBindings"} & set(path.parts)
    )


def kotlin_sources() -> list[Path]:
    modules = [
        ANDROID / "app",
        ANDROID / "exchange",
        *sorted((ANDROID / "core").iterdir()),
        *sorted((ANDROID / "feature").iterdir()),
    ]
    return sorted(
        path
        for module in modules
        for path in (module / "src/main").rglob("*.kt")
        if "generated" not in path.parts
    )


def code_lines(path: Path) -> list[tuple[int, str]]:
    """The lines of a source file without line comments and documentation comments."""
    result = []
    for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), start=1):
        stripped = line.strip()
        if stripped.startswith(("//", "*", "/*")):
            continue
        result.append((number, line))
    return result


def findings(paths: list[Path], pattern: re.Pattern[str], base: Path) -> list[str]:
    return [
        f"{path.relative_to(base)}:{number}: {line.strip()}"
        for path in paths
        for number, line in code_lines(path)
        if pattern.search(line)
    ]


class MotionTokenTest(unittest.TestCase):
    def test_sources_exist(self) -> None:
        self.assertTrue(TOKENS.is_file())
        self.assertGreater(len(swift_sources()), 20)
        self.assertGreater(len(kotlin_sources()), 20)

    def test_only_the_count_helper_animates_text_on_ios(self) -> None:
        others = [path for path in swift_sources() if path != TOKENS]
        self.assertEqual([], findings(others, SWIFT_TRANSITION, IOS))
        self.assertEqual(1, len(findings([TOKENS], re.compile(r"\bnumericText\b"), IOS)))

    def test_only_reviewed_files_animate_a_count(self) -> None:
        users = {line.split(":", 1)[0] for line in findings(swift_sources(), SWIFT_COUNT, IOS)}
        self.assertLessEqual(users, REVIEWED_COUNTS)

    def test_each_swift_animation_comes_from_the_tokens(self) -> None:
        others = [path for path in swift_sources() if path != TOKENS]
        self.assertEqual([], findings(others, SWIFT_CURVE, IOS))

    def test_each_compose_animation_uses_the_motion_scheme(self) -> None:
        self.assertEqual([], findings(kotlin_sources(), KOTLIN_CURVE, ANDROID))

    def test_compose_replaces_content_only_in_reviewed_files(self) -> None:
        users = {line.split(":", 1)[0] for line in findings(kotlin_sources(), KOTLIN_REPLACEMENT, ANDROID)}
        self.assertLessEqual(users, REVIEWED_REPLACEMENTS)

    def test_the_patterns_find_what_they_must_find(self) -> None:
        self.assertTrue(SWIFT_TRANSITION.search('.contentTransition(.numericText())'))
        self.assertTrue(SWIFT_CURVE.search(".animation(.smooth(duration: 0.2), value: x)"))
        self.assertTrue(SWIFT_CURVE.search("withAnimation(.spring) {"))
        self.assertTrue(SWIFT_CURVE.search("withAnimation { open = true }"))
        self.assertTrue(SWIFT_CURVE.search(".animation(.default, value: x)"))
        self.assertTrue(SWIFT_CURVE.search(".animation(.linear, value: x)"))
        self.assertTrue(SWIFT_CURVE.search("Text(code).phaseAnimator([0, 1]) { view, phase in"))
        self.assertTrue(SWIFT_TRANSITION.search("contentTransition(.interpolate)"))
        self.assertTrue(SWIFT_COUNT.search("Text(code).countTransition(code, reduceMotion: false)"))
        self.assertFalse(SWIFT_CURVE.search("PactMotion.spatial.animation(reduceMotion: reduceMotion)"))
        self.assertTrue(KOTLIN_CURVE.search("animateTo(0f, tween(260))"))
        self.assertTrue(KOTLIN_CURVE.search("animationSpec = spring(stiffness = 200f)"))
        self.assertTrue(KOTLIN_CURVE.search("spring<Float>(stiffness = 200f)"))
        self.assertTrue(KOTLIN_CURVE.search("infiniteRepeatable(tween())"))
        self.assertTrue(KOTLIN_CURVE.search("SpringSpec(dampingRatio = 1f)"))
        self.assertFalse(KOTLIN_CURVE.search("MaterialTheme.motionScheme.defaultSpatialSpec()"))
        self.assertTrue(KOTLIN_REPLACEMENT.search("AnimatedContent(targetState = code)"))


if __name__ == "__main__":
    unittest.main()
