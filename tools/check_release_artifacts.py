#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Check the final release products for code and data from other builds.

This supplements the feature graph and symbol checks. Inspect the unpacked
contents of every Android entry and every file in the unsigned iOS app.
Reject missing products, unexpected layouts and absent core identifiers.
"""

from __future__ import annotations

import argparse
import plistlib
import re
import sys
import zipfile
from collections.abc import Iterator
from pathlib import Path

ANDROID_ABIS = {"arm64-v8a": 183, "x86_64": 62}
CORE = (
    b"uniffi_pact_ffi_fn_func_core_info",
    b"pact_slot_read_v1",
    b"pact_slot_write_v1",
)
FORBIDDEN = (
    b"uniffi_pact_trial_",
    b"uniffi_approval_exchange_",
    b"libapproval_exchange.so",
    b"Pact/test-only-vault/1",
    b"pact-trial/src/",
    b"dev/po4yka/pact/core/ffi/generated/trial/",
    b"dev.po4yka.pact.core.ffi.generated.trial.",
    b"trial_qr_offer_parts.json",
    b"payments.txt",
    b"deadlines.txt",
    b"lifecycle.txt",
    b"-PactUITest",
    b"TrialRequestSession",
    b"TrialExchange",
    b"TrialEngine",
    b"TrialKeys",
    b"DeviceTrialSigner",
)
MAX_FILE = 256 * 1024 * 1024


class InvalidArtifact(ValueError):
    """A release product failed a packaging rule."""


def inspect(name: str, data: bytes) -> None:
    path = name.encode()
    for marker in FORBIDDEN:
        if marker in data or marker in path:
            raise InvalidArtifact(f"{name}: contains {marker.decode()}")


def require_core(name: str, data: bytes) -> None:
    for marker in CORE:
        if marker not in data:
            raise InvalidArtifact(f"{name}: missing {marker.decode()}")


def check_android(package: Path) -> None:
    if package.suffix == ".apk":
        root, dex, manifest = "", "classes.dex", "AndroidManifest.xml"
    elif package.suffix == ".aab":
        root, dex, manifest = "base/", "base/dex/classes.dex", "base/manifest/AndroidManifest.xml"
    else:
        raise InvalidArtifact(f"{package}: expected an APK or AAB")
    libraries = {f"{root}lib/{abi}/libpact_ffi.so": machine for abi, machine in ANDROID_ABIS.items()}
    app_dex = re.compile(re.escape(dex.removesuffix(".dex")) + r"(?:[2-9]|[1-9][0-9]+)?\.dex")
    names: set[str] = set()
    core_call = False
    with zipfile.ZipFile(package) as archive:
        for entry in archive.infolist():
            name = entry.filename
            if name in names:
                raise InvalidArtifact(f"{package}: duplicate entry {name}")
            names.add(name)
            if entry.file_size > MAX_FILE:
                raise InvalidArtifact(f"{name}: file too large to check")
            data = archive.read(entry)
            inspect(name, data)
            if name.endswith(".dex"):
                if not data.startswith(b"dex\n"):
                    raise InvalidArtifact(f"{name}: invalid DEX header")
                if app_dex.fullmatch(name) and CORE[0] in data:
                    core_call = True
            if name.rsplit("/", 1)[-1] == "libpact_ffi.so":
                if (
                    name not in libraries or not data.startswith(b"\x7fELF\x02\x01")
                    or data[16:18] != b"\x03\x00"
                    or int.from_bytes(data[18:20], "little") != libraries[name]
                ):
                    raise InvalidArtifact(f"{name}: unexpected core library")
                require_core(name, data)
    missing = (set(libraries) | {dex, manifest}) - names
    if missing:
        raise InvalidArtifact(f"{package}: missing {sorted(missing)}")
    if not core_call:
        raise InvalidArtifact(f"{package}: no binding for the core in DEX")


def check_outputs(outputs: Path) -> None:
    for kind, extension in (("apk", "apk"), ("bundle", "aab")):
        directory = outputs / kind / "release"
        packages = sorted(item for item in directory.iterdir() if item.suffix == f".{extension}")
        if not packages:
            raise InvalidArtifact(f"{directory}: no release {extension}")
        for package in packages:
            check_android(package)


def app_files(directory: Path) -> Iterator[Path]:
    for path in directory.iterdir():
        if path.is_symlink():
            raise InvalidArtifact(f"{path}: unexpected link")
        if path.is_dir():
            yield from app_files(path)
        else:
            yield path


def check_ios(bundle: Path) -> None:
    executable = bundle / "Pact"
    if bundle.suffix != ".app" or bundle.is_symlink() or not executable.is_file():
        raise InvalidArtifact(f"{bundle}: missing Pact app executable")
    info = bundle / "Info.plist"
    if not info.is_file():
        raise InvalidArtifact(f"{bundle}: missing Info.plist")
    if (bundle / "PlugIns").exists():
        raise InvalidArtifact(f"{bundle}: the share extension is part of the trial only")
    for path in app_files(bundle):
        if not path.is_file() or path.stat().st_size > MAX_FILE:
            raise InvalidArtifact(f"{path}: cannot check app file")
        data = path.read_bytes()
        inspect(str(path.relative_to(bundle)), data)
        if path == info:
            metadata = plistlib.loads(data)
            if not isinstance(metadata, dict) or metadata.get("CFBundleExecutable") != executable.name:
                raise InvalidArtifact(f"{path}: unexpected bundle executable")
        if path == executable:
            if not data.startswith(b"\xcf\xfa\xed\xfe"):
                raise InvalidArtifact(f"{path}: expected a 64-bit Mach-O executable")
            require_core(str(path), data)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    target = parser.add_mutually_exclusive_group(required=True)
    target.add_argument("--android", type=Path, help="app/build/outputs directory")
    target.add_argument("--ios", type=Path, help="Pact.app directory")
    args = parser.parse_args()
    try:
        if args.android:
            check_outputs(args.android)
        else:
            check_ios(args.ios)
    except (OSError, InvalidArtifact, zipfile.BadZipFile, RuntimeError, plistlib.InvalidFileException) as error:
        print(f"check_release_artifacts: {error}", file=sys.stderr)
        return 1
    print(f"Checked release products in {args.android or args.ios}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
