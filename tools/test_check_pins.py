# SPDX-License-Identifier: MPL-2.0
"""Unit tests of check_pins.py."""

from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path

import check_pins

SHA = "0d0b9462c8f51532253af6e20458d934b24c8bf7"


class CargoTest(unittest.TestCase):
    def test_exact_versions_pass(self) -> None:
        manifest = {
            "dependencies": {"a": "=1.0.0", "b": {"version": "=2.0.0"}, "c": {"path": "../c"}},
            "dev-dependencies": {"d": {"workspace": True}},
            "workspace": {"dependencies": {"e": {"version": "=0.1.0"}}},
        }
        self.assertEqual(check_pins.cargo_findings("Cargo.toml", manifest), [])

    def test_range_versions_fail(self) -> None:
        manifest = {
            "dependencies": {"a": "1.0.0", "b": {"version": "^2"}},
            "target": {"cfg(unix)": {"dependencies": {"c": "~3"}}},
        }
        self.assertEqual(len(check_pins.cargo_findings("Cargo.toml", manifest)), 3)

    def test_partial_exact_versions_fail(self) -> None:
        manifest = {"dependencies": {"a": "=1", "b": {"version": "=1.2"}, "c": "=1.2.3-rc.1"}}
        self.assertEqual(
            [finding.split(":")[1].strip() for finding in check_pins.cargo_findings("x", manifest)],
            ["a", "b"],
        )

    def test_patch_and_underscore_tables_are_scanned(self) -> None:
        manifest = {
            "patch": {"crates-io": {"a": {"version": "1.0"}}},
            "dev_dependencies": {"b": "2"},
            "build_dependencies": {"c": "=3.0.0"},
        }
        self.assertEqual(len(check_pins.cargo_findings("x", manifest)), 2)

    def test_git_dependency_needs_rev(self) -> None:
        self.assertEqual(
            len(check_pins.cargo_findings("x", {"dependencies": {"a": {"git": "u", "tag": "v1"}}})), 1
        )
        self.assertEqual(
            check_pins.cargo_findings("x", {"dependencies": {"a": {"git": "u", "rev": SHA}}}), []
        )


class MarketplaceTest(unittest.TestCase):
    def _settings(self, source: dict[str, object], auto: object = False) -> dict[str, object]:
        return {"extraKnownMarketplaces": {"m": {"source": source, "autoUpdate": auto}}}

    def test_github_sha_passes(self) -> None:
        settings = self._settings({"source": "github", "repo": "o/r", "ref": SHA})
        self.assertEqual(check_pins.marketplace_findings(settings, Path(".")), [])

    def test_github_tag_fails(self) -> None:
        settings = self._settings({"source": "github", "repo": "o/r", "ref": "v1.0.0"})
        self.assertEqual(len(check_pins.marketplace_findings(settings, Path("."))), 1)

    def test_auto_update_fails(self) -> None:
        settings = self._settings({"source": "github", "repo": "o/r", "ref": SHA}, auto=True)
        self.assertEqual(len(check_pins.marketplace_findings(settings, Path("."))), 1)

    def test_directory_catalog_needs_plugin_sha(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            catalog = root / "cat" / ".claude-plugin"
            catalog.mkdir(parents=True)
            settings = self._settings({"source": "directory", "path": "cat"})
            (catalog / "marketplace.json").write_text(
                json.dumps({"plugins": [{"name": "p", "source": {"repo": "o/r", "ref": "v1"}}]})
            )
            self.assertEqual(len(check_pins.marketplace_findings(settings, root)), 1)
            (catalog / "marketplace.json").write_text(
                json.dumps({"plugins": [{"name": "p", "source": {"repo": "o/r", "sha": SHA}}]})
            )
            self.assertEqual(check_pins.marketplace_findings(settings, root), [])

    def test_repository_passes(self) -> None:
        self.assertEqual(check_pins.main([]), 0)


if __name__ == "__main__":
    unittest.main()
