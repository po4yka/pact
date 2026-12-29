# SPDX-License-Identifier: MPL-2.0
"""Negative cases for the final release check, independent of the host SDKs."""

from __future__ import annotations

import plistlib
import tempfile
import unittest
import warnings
import zipfile
from pathlib import Path
from unittest import mock

import check_release_artifacts as check


class ReleaseProductsTest(unittest.TestCase):
    def setUp(self) -> None:
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.outputs = Path(directory.name)
        self.app = self.outputs / "Pact.app"
        self.app.mkdir()
        (self.app / "Info.plist").write_bytes(plistlib.dumps({"CFBundleExecutable": "Pact"}))
        self.executable = self.app / "Pact"
        self.executable.write_bytes(b"\xcf\xfa\xed\xfe" + b"\0".join(check.CORE))
        self.apk = self.outputs / "apk/release/app-release.apk"
        self.aab = self.outputs / "bundle/release/app-release.aab"
        for package in (self.apk, self.aab):
            package.parent.mkdir(parents=True)
            self.package(package)

    @staticmethod
    def package(package: Path, omit: str = "", extra: bytes = b"") -> None:
        bundle = package.suffix == ".aab"
        root = "base/" if bundle else ""
        with zipfile.ZipFile(package, "w", zipfile.ZIP_DEFLATED) as archive:
            archive.writestr("base/manifest/AndroidManifest.xml" if bundle else "AndroidManifest.xml", b"manifest")
            if omit != "dex":
                body = b"" if omit == "binding" else check.CORE[0]
                archive.writestr("base/dex/classes.dex" if bundle else "classes.dex", b"dex\n039\0" + body)
            for abi, machine in check.ANDROID_ABIS.items():
                if omit != abi:
                    header = b"\x7fELF\x02\x01".ljust(16, b"\0") + b"\x03\x00"
                    data = header + machine.to_bytes(2, "little") + b"\0".join(check.CORE)
                    if abi == "x86_64":
                        data += extra
                    archive.writestr(f"{root}lib/{abi}/libpact_ffi.so", data)

    def test_requires_both_packages(self) -> None:
        check.check_outputs(self.outputs)
        self.aab.unlink()
        with self.assertRaisesRegex(check.InvalidArtifact, "no release aab"):
            check.check_outputs(self.outputs)

    def test_missing_abi_dex_or_binding(self) -> None:
        for omit in (*check.ANDROID_ABIS, "dex", "binding"):
            with self.subTest(omit=omit):
                self.package(self.apk, omit=omit)
                with self.assertRaises(check.InvalidArtifact):
                    check.check_android(self.apk)

    def test_binding_must_be_in_an_app_dex(self) -> None:
        for package, root in ((self.apk, ""), (self.aab, "base/dex/")):
            with self.subTest(package=package):
                self.package(package, omit="binding")
                body = b"dex\n039\0" + check.CORE[0]
                with zipfile.ZipFile(package, "a") as archive:
                    archive.writestr(root + "classes-backup.dex", body)
                with self.assertRaisesRegex(check.InvalidArtifact, "no binding"):
                    check.check_android(package)
                with zipfile.ZipFile(package, "a") as archive:
                    archive.writestr(root + "classes2.dex", body)
                check.check_android(package)

    def test_second_abi_in_a_bundle(self) -> None:
        for marker in (b"uniffi_pact_trial_fn_constructor", b"Pact/test-only-vault/1"):
            with self.subTest(marker=marker):
                self.package(self.aab, extra=marker)
                with self.assertRaisesRegex(check.InvalidArtifact, "x86_64"):
                    check.check_android(self.aab)

    def test_wrong_machine_in_expected_directory(self) -> None:
        with mock.patch.dict(check.ANDROID_ABIS, {"arm64-v8a": 62}):
            self.package(self.aab)
        with self.assertRaisesRegex(check.InvalidArtifact, "unexpected core"):
            check.check_android(self.aab)

    def test_secondary_dex_and_test_asset(self) -> None:
        for name, body in (
            ("classes2.dex", b"dex\n039\0Ldev/po4yka/pact/core/ffi/generated/trial/X;"),
            ("assets/trial_qr_offer_parts.json", b"[]"),
            ("assets/payments.txt", b""),
            ("lib/arm64-v8a/libapproval_exchange.so", b""),
        ):
            with self.subTest(name=name):
                self.package(self.apk)
                with zipfile.ZipFile(self.apk, "a", zipfile.ZIP_DEFLATED) as archive:
                    archive.writestr(name, body)
                with self.assertRaisesRegex(check.InvalidArtifact, "contains"):
                    check.check_android(self.apk)

    def test_duplicate_entries_are_ambiguous(self) -> None:
        with warnings.catch_warnings(), zipfile.ZipFile(self.apk, "a") as archive:
            warnings.simplefilter("ignore", UserWarning)
            archive.writestr("classes.dex", b"dex\n")
        with self.assertRaisesRegex(check.InvalidArtifact, "duplicate"):
            check.check_android(self.apk)

    def test_missing_or_wrong_ios_core(self) -> None:
        check.check_ios(self.app)
        for body in (b"", b"\xcf\xfa\xed\xfe", b"\xcf\xfa\xed\xfe-PactUITestFakeCore"):
            with self.subTest(body=body):
                self.executable.write_bytes(body)
                with self.assertRaises(check.InvalidArtifact):
                    check.check_ios(self.app)
        self.executable.unlink()
        with self.assertRaises(check.InvalidArtifact):
            check.check_ios(self.app)

    def test_wrong_ios_executable(self) -> None:
        (self.app / "Info.plist").write_bytes(plistlib.dumps({"CFBundleExecutable": "Other"}))
        with self.assertRaisesRegex(check.InvalidArtifact, "unexpected bundle executable"):
            check.check_ios(self.app)

    def test_ios_test_vectors_in_bundle_resources(self) -> None:
        for name in ("payments.txt", "lifecycle.txt", "Resources/vectors/deadlines.txt"):
            with self.subTest(name=name):
                asset = self.app / name
                asset.parent.mkdir(parents=True, exist_ok=True)
                asset.write_bytes(b"")
                with self.assertRaisesRegex(check.InvalidArtifact, "contains"):
                    check.check_ios(self.app)
                asset.unlink()

    def test_ios_share_extension(self) -> None:
        (self.app / "PlugIns/PactShare.appex").mkdir(parents=True)
        with self.assertRaisesRegex(check.InvalidArtifact, "share extension"):
            check.check_ios(self.app)

    def test_nested_ios_libraries(self) -> None:
        library = self.app / "Frameworks/Unexpected.framework/Unexpected"
        library.parent.mkdir(parents=True)
        library.write_bytes(b"uniffi_approval_exchange_fn_method_exchange_reply")
        with self.assertRaisesRegex(check.InvalidArtifact, "uniffi_approval_exchange"):
            check.check_ios(self.app)
        library.unlink()
        library.symlink_to(self.executable)
        with self.assertRaisesRegex(check.InvalidArtifact, "unexpected link"):
            check.check_ios(self.app)


if __name__ == "__main__":
    unittest.main()
