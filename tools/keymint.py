#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Run the Android enrollment probe on one physical test device. See ARCHITECTURE §17.4.1."""

import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import subprocess
import sys
import uuid

ROOT = Path(__file__).resolve().parents[1]
ANDROID = ROOT / "apps/android"
PLATFORM = "dev.po4yka.pact.core.platform"
RUNNER = f"{PLATFORM}.test/androidx.test.runner.AndroidJUnitRunner"
INFO = f"{PLATFORM}.WrappingKeyInfoDeviceTest"
PROBE = f"{PLATFORM}.BiometricEnrollmentDeviceTest#theProbeOpensWithTheOriginalKey"
LEVELS = {"TRUSTED_ENVIRONMENT": "TEE", "STRONG_BOX": "StrongBox"}


class Failure(Exception):
    """A fixed diagnostic safe to include in a report."""


def run(*args: str, timeout: int = 30, cwd: Path = ROOT) -> str:
    try:
        result = subprocess.run(args, cwd=cwd, capture_output=True, timeout=timeout, check=True)
        return result.stdout.decode("utf-8", errors="replace").strip()
    except subprocess.TimeoutExpired:
        raise Failure("Command timed out") from None
    except (OSError, subprocess.CalledProcessError):
        raise Failure("Command failed or tool unavailable") from None


def target(listing: str, serial: str | None) -> str:
    devices = [line.split() for line in listing.splitlines() if len(line.split()) >= 2]
    online = [d for d in devices if d[1] == "device" and (not serial or d[0] == serial)]
    if len(online) != 1:
        raise Failure("Select one online test device with ANDROID_SERIAL")
    if online[0][0].startswith("emulator-"):
        raise Failure("Use a physical device")
    return online[0][0]


def verify(output: str, test: str, receipt: str | None) -> str | None:
    """ADB can exit successfully when a test failed, was skipped or did not run."""
    lines = output.splitlines()

    def values(key: str) -> list[str]:
        return [line.removeprefix(key) for line in lines if line.startswith(key)]

    suite, method = test.split("#")
    codes = values("INSTRUMENTATION_STATUS_CODE: ")
    if any(code in ("-3", "-4") for code in codes):
        raise Failure("Test skipped or precondition unmet")
    expected = ["1", "2", "0"] if receipt else ["1", "0"]
    if (codes != expected or values("INSTRUMENTATION_CODE: ") != ["-1"]
            or values("INSTRUMENTATION_STATUS: class=") != [suite, suite]
            or values("INSTRUMENTATION_STATUS: test=") != [method, method]
            or any(line.startswith(("INSTRUMENTATION_FAILED", "INSTRUMENTATION_ABORTED",
                                    "INSTRUMENTATION_RESULT: shortMsg=")) for line in lines)):
        raise Failure("Missing, unexpected or failed instrumentation result")
    levels = values("INSTRUMENTATION_STATUS: pactLevel=")
    if receipt:
        if values("INSTRUMENTATION_STATUS: pactStep=") != [receipt]:
            raise Failure("Unexpected run or phase")
        if len(levels) != 1 or levels[0] not in LEVELS:
            raise Failure("Missing or unsupported security level")
        return LEVELS[levels[0]]
    return None


def confirm(message: str, word: str) -> None:
    if input(f"{message} Type {word} to confirm: ").strip() != word:
        raise Failure("Operator did not confirm the step")


def exercise(report: dict) -> None:
    report["step"] = "source"
    report["commit"] = run("git", "rev-parse", "HEAD")
    report["step"] = "device"
    serial = target(run("adb", "devices"), os.environ.get("ANDROID_SERIAL"))

    def adb(*args: str, timeout: int = 30) -> str:
        return run("adb", "-s", serial, *args, timeout=timeout)

    def prop(key: str) -> str:
        return adb("shell", "getprop", key)

    if prop("ro.kernel.qemu") == "1" or prop("ro.boot.qemu") == "1":
        raise Failure("Use a physical device")
    if prop("sys.boot_completed") != "1":
        raise Failure("Wait for the device to finish booting")
    model, version = prop("ro.product.model"), prop("ro.build.version.release")
    if not all(v and v.isprintable() and len(v) <= 100 and serial not in v for v in (model, version)):
        raise Failure("Invalid device metadata")
    report.update(model=model, android=version)
    report["step"] = "source"
    if run("git", "status", "--porcelain", "--untracked-files=all"):
        raise Failure("Use a clean checkout for release evidence")
    report["step"] = "build"
    print("Building the platform test APK...", flush=True)
    run("./gradlew", "--warning-mode=fail", ":core:platform:assembleDebugAndroidTest",
        timeout=1800, cwd=ANDROID)
    if run("git", "rev-parse", "HEAD") != report["commit"] or run("git", "status", "--porcelain"):
        raise Failure("Checkout changed during the build")
    apks = list((ANDROID / "core/platform/build/outputs/apk/androidTest/debug").glob("*.apk"))
    if len(apks) != 1:
        raise Failure("Expected exactly one platform test APK")
    report["step"] = "install"
    confirm(f"Install the test APK on {model} (Android {version})? Use a physical test device.", "INSTALL")
    if "Success" not in adb("install", "-r", "-t", str(apks[0]), timeout=120).splitlines():
        raise Failure("Test APK installation failed")
    session = str(uuid.uuid4())

    def check(step: str, test: str = PROBE) -> None:
        report["step"] = step
        print(f"Running {step}", flush=True)
        args = ["-e", "pactPhase", step, "-e", "pactRun", session] if test == PROBE else []
        output = adb("shell", "am", "instrument", "-w", "-r", "-e", "class", test,
                     *args, RUNNER, timeout=120)
        receipt = f"{session}.{step}" if test == PROBE and step != "cleanup" else None
        level = verify(output, test, receipt)
        if level and report.setdefault("security_level", level) != level:
            raise Failure("Security level changed")
        report["passed"].append(step)

    for method in ("theWrappingKeyHasThePromisedRestrictions", "secureHardwareEnforcesTheAuthentication"):
        check(method, f"{INFO}#{method}")
    try:
        print("Use the original strong biometric for both prompts.")
        check("create")
        check("baseline")
        report["step"] = "enrollment"
        confirm("Add one strong biometric in Settings. Keep the original and the screen lock.", "ADDED")
        report["operator"].append("added")
        print("Use only the new biometric. Then use the device credential on the device.")
        check("added")
        report["step"] = "confirm_new_biometric"
        confirm("Confirm that you used the new biometric for the last prompt.", "USED")
        report["operator"].append("used_new")
        check("credential")
        report["step"] = "removal"
        confirm("Remove only the added biometric in Settings. Keep the original.", "REMOVED")
        report["operator"].append("removed")
        print("Use the original biometric.")
        check("removed")
    finally:
        step = report["step"]
        try:
            check("cleanup")
        except (Failure, KeyboardInterrupt):
            report["cleanup"] = "incomplete"
            report["previous_step"] = step
            raise
        report["step"] = step


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report", type=Path, help="New JSON file outside the checkout")
    path = parser.parse_args().report.resolve()
    if path.is_relative_to(ROOT) or path.exists() or not path.parent.is_dir():
        parser.error("Choose a new report file outside the checkout")
    report = {"step": "source", "started_utc": datetime.now(timezone.utc).isoformat(), "passed": [], "operator": [],
              "probe": "incomplete", "vault_check": "manual"}
    with path.open("x", encoding="utf-8") as stream:
        try:
            exercise(report)
            report["probe"] = "passed"
            report.pop("step")
        except (EOFError, KeyboardInterrupt):
            report["reason"] = "Interrupted"
        except Failure as error:
            report["reason"] = str(error)
        finally:
            json.dump(report, stream, indent=2)
            stream.write("\n")
    if "baseline" in report["passed"] and "removed" not in report["operator"]:
        print("Check Settings and remove only the test biometric.", file=sys.stderr)
    if report["probe"] != "passed":
        print(f"{report['step']}: {report['reason']}", file=sys.stderr)
        return 1
    print("Probe passed. Complete the manual vault check in ARCHITECTURE §17.4.1.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
