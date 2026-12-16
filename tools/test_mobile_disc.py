# SPDX-License-Identifier: MPL-2.0
"""Keep the two launcher icons, the launch drawable and the in-app disc in sync."""

from __future__ import annotations

import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

APPS = Path(__file__).resolve().parents[1] / "apps"
ANDROID = APPS / "android"
IOS = APPS / "ios"
ATTR = "{http://schemas.android.com/apk/res/android}"


def svg_paths(layer: str) -> list[str]:
    image = ET.parse(IOS / "Pact/AppIcon.icon/Assets" / f"{layer}.svg")
    return [path.attrib["d"] for path in image.iter("{http://www.w3.org/2000/svg}path")]


def drawable(name: str) -> ET.Element:
    return ET.parse(ANDROID / "app/src/main/res/drawable" / f"ic_{name}.xml").getroot()


def swift_outline() -> str:
    source = IOS / "Packages/PactDesign/Sources/PactDesign/DiscGeometry.swift"
    body = source.read_text().split("func leftHalf()", 1)[1].split("path.closeSubpath()", 1)[0]
    commands = {"move": "M", "addLine": "L", "addQuadCurve": "Q", "addCurve": "C"}
    result = []
    for operation in body.split("path.")[1:]:
        command = commands[operation.split("(", 1)[0]]
        points = re.findall(r"CGPoint\(x: ([\d.]+),\s*y: ([\d.]+)\)", operation)
        result.append(command)
        for x, y in points[1:] + points[:1]:
            result.extend([x, y])
    return " ".join(result + ["Z"])


class MobileDiscTest(unittest.TestCase):
    def test_icons_and_native_views_use_the_same_cut(self) -> None:
        left, right = svg_paths("face")
        self.assertEqual(swift_outline(), left)
        package = ANDROID / "core/designsystem/src/main/kotlin/dev/po4yka/pact/core/designsystem"
        source = (package / "SplitDisc.kt").read_text()
        self.assertRegex(source, r'DISC_HALF_PATH\s*=\s*"' + re.escape(left) + '"')
        rotated = " ".join(t if t.isalpha() else f"{100 - float(t):g}" for t in left.split())
        self.assertEqual(rotated, right)
        self.assertEqual(svg_paths("edge"), [left, right])
        lines = svg_paths("engraving")
        self.assertEqual(len(lines), 8)
        for name, expected in [
            ("launcher_foreground", [left, right, left, right] + lines),
            ("launcher_monochrome", [left, right]),
            ("splash", [left, right] + lines),
        ]:
            with self.subTest(name=name):
                paths = [p.attrib[ATTR + "pathData"] for p in drawable(name).iter("path")]
                self.assertEqual(paths, expected)

    def test_launcher_art_is_centered_inside_the_adaptive_safe_zone(self) -> None:
        for mode in ("foreground", "monochrome"):
            with self.subTest(mode=mode):
                image = drawable(f"launcher_{mode}")
                group = image.find("group")
                self.assertIsNotNone(group)
                for axis in ("X", "Y"):
                    self.assertEqual(group.attrib[ATTR + "pivot" + axis], "50")
                    scale = float(group.attrib[ATTR + "scale" + axis])
                    diameter = 108 * 0.90 * scale
                    self.assertGreaterEqual(diameter, 48)
                    for layer in group.findall("group"):
                        shift = abs(float(layer.get(ATTR + "translate" + axis, "0")))
                        self.assertLessEqual(diameter / 2 + shift * 1.08 * scale, 33)
