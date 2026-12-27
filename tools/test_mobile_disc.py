# SPDX-License-Identifier: MPL-2.0
"""Check the split agreement in the app icons, system surfaces and native views."""

from __future__ import annotations

import json
import math
import re
import struct
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

APPS = Path(__file__).resolve().parents[1] / "apps"
ANDROID = APPS / "android"
IOS = APPS / "ios"
ATTR = "{http://schemas.android.com/apk/res/android}"
APP = ANDROID / "app/src/main/res/drawable"
DESIGN = ANDROID / "core/designsystem/src/main/res/drawable"


def layers(path: Path) -> list[tuple[str, str]]:
    return [
        (p.attrib[ATTR + "fillColor"], p.attrib[ATTR + "pathData"])
        for p in ET.parse(path).iter("path")
    ]


class MobileDiscTest(unittest.TestCase):
    def test_ios_artwork_has_two_complete_halves(self) -> None:
        icon = IOS / "Pact/AppIcon.icon"
        groups = json.loads((icon / "icon.json").read_text())["groups"]
        names = [layer["image-name"] for group in groups for layer in group["layers"]]
        self.assertCountEqual(names, ["North.png", "South.png", "NorthInk.png", "SouthInk.png"])
        catalog = IOS / "Packages/PactDesign/Sources/PactDesign/Mark.xcassets"
        for name in names:
            self.check_rgba(icon / "Assets" / name, 1024)
        for side in ("North", "South"):
            images = catalog / f"Pact{side}.imageset"
            light, dark = json.loads((images / "Contents.json").read_text())["images"]
            self.assertNotIn("appearances", light)
            self.assertEqual(dark["appearances"], [{"appearance": "luminosity", "value": "dark"}])
            for variant in (light, dark):
                self.check_rgba(images / variant["filename"], 640)
            self.assertNotEqual((images / light["filename"]).read_bytes(), (images / dark["filename"]).read_bytes())

    def test_tinted_icon_uses_the_full_range_before_system_tint(self) -> None:
        icon = json.loads((IOS / "Pact/AppIcon.icon/icon.json").read_text())

        def tint(element):
            return next(
                item["value"]["solid"]
                for item in element["fill-specializations"]
                if item["appearance"] == "tinted"
            )

        black = "srgb:0.000000,0.000000,0.000000,1.000000"
        white = "srgb:1.000000,1.000000,1.000000,1.000000"
        self.assertEqual(tint(icon), black)
        for group in icon["groups"]:
            for layer in group["layers"]:
                self.assertEqual(tint(layer), black if layer["image-name"].endswith("Ink.png") else white)

    def test_each_build_icon_shows_the_same_outlines(self) -> None:
        project = (IOS / "Pact.xcodeproj/project.pbxproj").read_text()
        self.assertEqual(
            re.findall("ASSETCATALOG_COMPILER_APPICON_NAME = (.+);", project),
            ["AppIconDebug", '"AppIcon$(PACT_ICON_VARIANT)"'],
        )
        marks = set()
        for variant in ("Debug", "Beta", "RC"):
            icon = IOS / f"Pact/AppIcon{variant}.icon"
            groups = json.loads((icon / "icon.json").read_text())["groups"]
            self.assertLessEqual(len(groups), 4, "Xcode accepts at most four groups")
            for layer in (layer for group in groups for layer in group["layers"]):
                self.assertTrue((icon / "Assets" / layer["image-name"]).is_file())
            marks.add(
                tuple(
                    (icon / "Assets" / f"{name}.svg").read_bytes()
                    for name in ("North", "South", "North Ink", "South Ink")
                )
            )
        self.assertEqual(len(marks), 1)

    def check_rgba(self, path: Path, size: int) -> None:
        header = path.read_bytes()[:26]
        self.assertEqual(header[:8], b"\x89PNG\r\n\x1a\n")
        self.assertEqual(struct.unpack(">IIBB", header[16:]), (size, size, 8, 6))

    def test_android_uses_matching_paper_seal_and_monogram(self) -> None:
        for mode, suffix in (("drawable", ""), ("drawable-night", "_dark")):
            parts = []
            for side in ("north", "south"):
                half = layers(DESIGN / f"pact_{side}{suffix}.xml")
                self.assertEqual(len(half), 3)
                self.assertEqual(half[2][1].count("M"), 1)
                parts.extend(half)
            self.assertEqual(layers(APP.parent / mode / "ic_splash.xml"), parts)
            if not suffix:
                self.assertEqual(layers(APP / "ic_launcher_foreground.xml"), parts)

    def test_the_lower_stroke_is_a_half_turn_of_the_upper_stroke(self) -> None:
        for suffix in ("", "_dark"):
            upper, lower = [
                layers(DESIGN / f"pact_{side}{suffix}.xml")[2][1]
                for side in ("north", "south")
            ]
            for stroke in (upper, lower):
                self.assertRegex(stroke, r"^M[LQC0-9. ]+Z$")
            self.assertEqual(re.findall("[A-Z]", upper), re.findall("[A-Z]", lower))
            points = [re.findall(r"[0-9.]+", stroke) for stroke in (upper, lower)]
            for x, y in zip(*points, strict=True):
                self.assertAlmostEqual(float(x) + float(y), 100, places=2)

    def test_themed_icon_shortcut_and_notification_share_the_cut(self) -> None:
        notification = ANDROID / "feature/request/src/debug/res/drawable/request_notification.xml"
        mask = [path for _, path in layers(APP / "ic_launcher_monochrome.xml")]
        self.assertEqual([path.count("M") for path in mask], [3, 3])
        for file in (APP / "shortcut_open.xml", notification):
            self.assertEqual([path for _, path in layers(file)], mask)

    def test_launcher_art_is_centered_inside_the_adaptive_safe_zone(self) -> None:
        for mode in ("foreground", "monochrome"):
            image = ET.parse(APP / f"ic_launcher_{mode}.xml").getroot()
            group = image.find("group")
            self.assertIsNotNone(group)
            for axis in ("X", "Y"):
                self.assertEqual(group.attrib[ATTR + "pivot" + axis], "50")
                self.assertEqual(group.attrib[ATTR + "scale" + axis], "0.621")
            for path in group.findall("path"):
                self.assertEqual(path.attrib[ATTR + "fillType"], "evenOdd")
                data = path.attrib[ATTR + "pathData"]
                self.assertRegex(data, r"^[MLQCZ0-9. ]+$")
                points = list(map(float, re.findall(r"[0-9.]+", data)))
                for x, y in zip(points[::2], points[1::2], strict=True):
                    self.assertLessEqual(math.hypot(x - 50, y - 50) * 1.08 * 0.621, 33)
