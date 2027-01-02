# SPDX-License-Identifier: MPL-2.0
"""Tests of the emulator result checks and Android workflow selection."""

from __future__ import annotations

import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest import mock

import android_foldables as fold
import check


def case(method: str, status: int = 0) -> str:
    return "".join(
        f"INSTRUMENTATION_STATUS: class=Suite\nINSTRUMENTATION_STATUS: test={method}\n"
        f"INSTRUMENTATION_STATUS_CODE: {code}\n" for code in (1, status)
    )


class ResultsTest(unittest.TestCase):
    def test_exact_suite(self) -> None:
        with mock.patch("builtins.print"):
            fold.verify_tests(case("one") + case("two") + "INSTRUMENTATION_CODE: -1", "Suite", 2)

    def test_partial_duplicate_skipped_failed_or_wrong_suite(self) -> None:
        for result in ("", case("one"), case("one") * 2, case("one") + case("two").replace("Suite", "Other"),
                       *(case("one") + case("two", code) for code in (-4, -3, -2, -1))):
            with self.subTest(result=result), self.assertRaises(RuntimeError):
                fold.verify_tests(result + "INSTRUMENTATION_CODE: -1", "Suite", 2)

    def test_runner_must_finish(self) -> None:
        for end in ("", "INSTRUMENTATION_CODE: 0", "INSTRUMENTATION_FAILED\nINSTRUMENTATION_CODE: -1",
                    "INSTRUMENTATION_RESULT: shortMsg=Process crashed.\nINSTRUMENTATION_CODE: -1"):
            with self.subTest(end=end), self.assertRaises(RuntimeError):
                fold.verify_tests(case("one") + end, "Suite", 1)

    def test_mark_and_code_must_both_survive(self) -> None:
        device = fold.Device("adb", "emulator-5582")
        for items in ({"Row 1, B": "", "Rows marked: 1 of 4": ""},
                      {"Row 1, A": "[10,10][30,40]", "Rows marked: 0 of 4": ""}):
            with mock.patch.object(device, "view", return_value=items), mock.patch.object(device, "shell"):
                with self.assertRaises(RuntimeError):
                    device.check_mark("Row 1, A")


class SelectionTest(unittest.TestCase):
    def setUp(self) -> None:
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        patch = mock.patch.object(check, "ROOT", self.root)
        patch.start()
        self.addCleanup(patch.stop)
        self.git("init", "-q")
        self.change("README.md")

    def git(self, *args: str) -> str:
        return subprocess.check_output(
            ["git", "-c", "user.name=Test", "-c", "user.email=test@example.org", "-c", "commit.gpgsign=false",
             *args], cwd=self.root, text=True,
        ).strip()

    def change(self, path: str) -> None:
        file = self.root / path
        file.parent.mkdir(exist_ok=True, parents=True)
        file.write_text(path)
        self.git("add", "--", path)
        self.git("commit", "-qm", "Change an input")

    def test_pr_inputs_and_deletions(self) -> None:
        with mock.patch.dict(os.environ, GITHUB_EVENT_NAME="pull_request"):
            for path in ("apps/android/app/src/main/AndroidManifest.xml", "apps/android/gradle/libs.versions.toml",
                         "crates/pact-trial/vectors/codes.json", "Cargo.lock", "rust-toolchain.toml",
                         "tools/android_foldables.py", ".github/workflows/android.yml"):
                self.change(path)
                self.assertTrue(check.foldables_changed(), path)
            self.change("apps/ios/Pact/App.swift")
            self.assertFalse(check.foldables_changed())
            self.git("rm", "-q", "Cargo.lock")
            self.git("commit", "-qm", "Remove an input")
            self.assertTrue(check.foldables_changed())

    def test_push_covers_all_commits(self) -> None:
        before = self.git("rev-parse", "HEAD")
        self.change("apps/android/app/build.gradle.kts")
        self.change("docs/PLAN.md")
        with mock.patch.dict(os.environ, GITHUB_EVENT_NAME="push", PUSH_BEFORE=before):
            self.assertTrue(check.foldables_changed())
        with mock.patch.dict(os.environ, GITHUB_EVENT_NAME="push", PUSH_BEFORE=self.git("rev-parse", "HEAD^")):
            self.assertFalse(check.foldables_changed())
        with mock.patch.dict(os.environ, GITHUB_EVENT_NAME="push", PUSH_BEFORE="0" * 40):
            self.assertTrue(check.foldables_changed())
