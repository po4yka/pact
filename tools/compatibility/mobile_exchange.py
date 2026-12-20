# SPDX-License-Identifier: MPL-2.0
"""Relay fresh test packets between an iOS Simulator and an Android Emulator."""

import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))
from ios_results import inventory, xcresult  # noqa: E402

PACKAGE = "dev.po4yka.pact.core.ffi"
APP = PACKAGE + ".test"
APK = ROOT / "apps/android/core/ffi/build/outputs/apk/androidTest/debug/ffi-debug-androidTest.apk"
PRODUCTS = ROOT / "apps/ios/build/DerivedData-default/PactPackages/Build/Products"
CASE = "tests::persistence::relay::payment_after_reopen_with_a_third_contact_and_replay"


def run(*args, **kwargs):
    return subprocess.run(args, cwd=ROOT, stdout=subprocess.PIPE, timeout=90,
                          check=True, **kwargs).stdout


def targets(serial, udid):
    if not re.fullmatch(r"emulator-[0-9]+", serial):
        raise ValueError("Specify an Android Emulator serial")
    adb = ("adb", "-s", serial)
    if run(*adb, "shell", "getprop", "ro.kernel.qemu").strip() != b"1":
        raise ValueError("Expected an Android Emulator")
    devices = json.loads(run("xcrun", "simctl", "list", "devices", "booted", "-j"))
    if not any(item["udid"] == udid for platform, items in devices["devices"].items()
               if ".iOS-" in platform for item in items):
        raise ValueError("Specify the UDID of a booted iOS Simulator")
    return adb


def check_android_cases(output):
    expected = sorted([
        (PACKAGE + ".OperationCompatibilityTest", "guidanceMatchesTheCommonCases"),
        (PACKAGE + ".TrialCarrierTest", "checkFileFraming"),
    ])
    results = []
    fields = {}
    lines = output.decode(errors="replace").splitlines()
    for line in lines:
        if line.startswith("INSTRUMENTATION_STATUS: "):
            key, _, value = line.removeprefix("INSTRUMENTATION_STATUS: ").partition("=")
            fields[key] = value
        elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            if line.endswith(": 0"):
                results.append((fields.get("class", ""), fields.get("test", "")))
            elif not line.endswith(": 1"):
                raise ValueError("An Android relay test failed or did not run")
            fields.clear()
    if sorted(results) != expected or "INSTRUMENTATION_CODE: -1" not in lines or "OK (2 tests)" not in lines:
        raise ValueError("Expected both Android relay tests to pass once")


def check_ios_cases(nodes):
    tests = inventory(nodes, {"PactCoreFFITests"})
    if tests["PactCoreFFITests"] != [
        ["OperationCompatibilityTests/guidanceMatchesTheCommonCases()", "Passed"],
        ["TrialCarrierTests/checkFileFraming()", "Passed"],
    ]:
        raise ValueError("Expected both iOS relay tests to pass once")


def android(adb, packet):
    private = ("run-as", APP)
    returned = "cache/returned.pact"
    source = "cache/transfer.pact"
    try:
        run(*adb, "shell", *private, "rm", "-f", source, returned)
        run(*adb, "shell", "-T", f"run-as {APP} sh -c 'cat > {source}'", input=packet)
        if run(*adb, "exec-out", *private, "cat", source) != packet:
            raise ValueError("The transfer to the emulator was incomplete")
        output = run(*adb, "shell", "am", "instrument", "-w", "-r", "-e", "class",
                     PACKAGE + ".OperationCompatibilityTest," + PACKAGE + ".TrialCarrierTest",
                     "-e", "pactRelay", "1", APP + "/androidx.test.runner.AndroidJUnitRunner")
        check_android_cases(output)
        return run(*adb, "exec-out", *private, "cat", returned)
    finally:
        run(*adb, "shell", *private, "rm", "-f", source, returned)


def ios(udid, plan, source, packet):
    bundle = source.with_suffix(".xcresult")
    source.write_bytes(packet)
    run("xcodebuild", "test-without-building", "-quiet", "-xctestrun", plan, "-resultBundlePath", bundle,
        "-destination", "platform=iOS Simulator,id=" + udid, "-parallel-testing-enabled", "NO",
        "-only-testing:PactCoreFFITests/OperationCompatibilityTests",
        "-only-testing:PactCoreFFITests/TrialCarrierTests",
        env={**os.environ, "TEST_RUNNER_PACT_TEST_FILE": str(source)})
    check_ios_cases(xcresult(bundle, "tests")["testNodes"])
    return source.with_suffix(".pact.ios").read_bytes()


def relay(host, root, adb, udid, plan):
    for name in ("request", "reply"):
        deadline = time.monotonic() + 150
        while not (root / f"{name}.ready").exists():
            if host.poll() is not None or time.monotonic() > deadline:
                raise RuntimeError(f"Rust did not produce the {name}")
            time.sleep(0.1)
        original = (root / f"{name}.pact").read_bytes()
        source = root / f"{name}-input.pact"
        if name == "request":
            received = android(adb, ios(udid, plan, source, original))
        else:
            received = ios(udid, plan, source, android(adb, original))
        if original != received:
            raise ValueError(f"The {name} changed during transfer")
        temp = root / f"{name}.tmp"
        temp.write_bytes(received)
        temp.rename(root / f"{name}.returned")
    if host.wait(timeout=30) != 0:
        raise RuntimeError("Rust rejected the exchange")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--emulator", required=True)
    parser.add_argument("--simulator", required=True)
    args = parser.parse_args()
    adb = targets(args.emulator, args.simulator)
    plan, = PRODUCTS.glob("PactPackagesCI_*.xctestrun")
    run(*adb, "install", "-r", "-t", APK)
    build = run("cargo", "test", "--locked", "-p", "pact-trial", "--lib", "--no-run",
                "--message-format=json")
    binary, = [record["executable"] for record in map(json.loads, build.splitlines())
               if record.get("executable") and record["target"]["name"] == "pact_trial"]
    with tempfile.TemporaryDirectory(prefix="pact-relay-") as folder:
        inbox = Path(folder) / "pact-test-relay"
        inbox.mkdir()
        with subprocess.Popen([binary, "--exact", CASE], cwd=folder) as host:
            try:
                relay(host, inbox, adb, args.simulator, plan)
            finally:
                if host.poll() is None:
                    host.terminate()
    print("Request and reply passed both native adapters and the host exchange.")


if __name__ == "__main__":
    main()
