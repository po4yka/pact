#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""Run the Pact debug APKs on a fresh Fold or Flip emulator."""

from __future__ import annotations

import argparse
from contextlib import contextmanager
import os
from pathlib import Path
import platform
import re
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET

APK = Path(__file__).resolve().parents[1] / "apps/android/app/build/outputs/apk"
PACKAGE = "dev.po4yka.pact"
RUNNER = f"{PACKAGE}.test/androidx.test.runner.AndroidJUnitRunner"
PROFILES = {
    "Fold": ("pixel_9_pro_fold", "vertical", "horizontal"),
    "Flip": ("6.7in Foldable", "horizontal", "vertical"),
}


def run(*args: str, timeout: int = 30) -> str:
    result = subprocess.run(args, capture_output=True, text=True, timeout=timeout)
    if result.returncode:
        raise RuntimeError(f"{args[0]} failed: {result.stderr.strip()} {result.stdout.strip()}")
    return result.stdout.strip()


def verify_tests(output: str, suite: str, count: int) -> None:
    """The shell can return zero for a crash, skipped test or failed assertion."""
    def values(key: str) -> list[str]:
        return [line.removeprefix(key) for line in output.splitlines() if line.startswith(key)]

    methods = values("INSTRUMENTATION_STATUS: test=")
    if (values("INSTRUMENTATION_STATUS_CODE: ") != ["1", "0"] * count
            or values("INSTRUMENTATION_CODE: ") != ["-1"]
            or values("INSTRUMENTATION_STATUS: class=") != [suite] * (2 * count)
            or len(methods) != 2 * count or methods[::2] != methods[1::2] or len(set(methods)) != count
            or "INSTRUMENTATION_FAILED" in output or "INSTRUMENTATION_ABORTED" in output
            or "INSTRUMENTATION_RESULT: shortMsg=" in output):
        raise RuntimeError(f"Expected {count} complete tests in {suite}\n{output}")
    print("Passed:", ", ".join(methods[::2]), flush=True)


class Device:
    def __init__(self, adb: str, serial: str):
        self.adb = adb
        self.serial = serial

    def command(self, *args: str, timeout: int = 30) -> str:
        return run(self.adb, "-s", self.serial, *args, timeout=timeout)

    def shell(self, *args: str, timeout: int = 30) -> str:
        return self.command("shell", *args, timeout=timeout)

    def install(self) -> None:
        for path in ("debug/app-debug.apk", "androidTest/debug/app-debug-androidTest.apk"):
            if "Success" not in self.command("install", "-t", str(APK / path), timeout=120).splitlines():
                raise RuntimeError(f"Could not install {path}")

    def position(self, angle: int, rotation: int = 0) -> None:
        state = {0: "CLOSED", 90: "HALF_OPENED", 180: "OPENED"}[angle]
        response = self.command("emu", "sensor", "set", "hinge-angle0", str(angle))
        if "OK" not in response:
            raise RuntimeError(f"Hinge command failed: {response}")
        self.shell("wm", "user-rotation", "lock", str(rotation))
        deadline = time.monotonic() + 30
        while True:
            current = self.shell("cmd", "device_state", "state")
            if f"name='{state}'" in current:
                break
            if time.monotonic() > deadline:
                raise RuntimeError(f"Expected {state}, received {current}")
            time.sleep(0.5)
        time.sleep(2)
        self.shell("input", "keyevent", "KEYCODE_WAKEUP")
        self.shell("wm", "dismiss-keyguard")
        print(state, "rotation", rotation, self.shell("wm", "size"), flush=True)

    def instrument(self, name: str, count: int, *options: str) -> None:
        suite = f"{PACKAGE}.{name}"
        output = self.shell("am", "instrument", "-w", "-r", *options, "-e", "class", suite, RUNNER,
                            timeout=180)
        verify_tests(output, suite, count)

    def view(self, label: str) -> dict[str, str]:
        """Wait for an English accessibility label on the fresh AVD."""
        deadline = time.monotonic() + 60
        while time.monotonic() < deadline:
            dump = self.command("exec-out", "uiautomator", "dump", "/dev/tty")
            xml, end, _ = dump.partition("</hierarchy>")
            if end:
                items = {
                    node.get("text") or node.get("content-desc", ""): node.attrib["bounds"]
                    for node in ET.fromstring(xml + end).iter("node") if node.get("package") == PACKAGE
                }
                if any(text.startswith(label) for text in items):
                    return items
                if label == "Try sample codes" and "Next scene" in items:
                    self.tap(items["Next scene"])
            time.sleep(0.5)
        raise RuntimeError(f"Could not find {label!r} in Pact")

    def tap(self, bounds: str) -> None:
        x, y = center(bounds)
        self.shell("input", "tap", str(x), str(y))
        time.sleep(1)

    def check_mark(self, row: str) -> None:
        items = self.view("Row 1,")
        if row not in items:
            raise RuntimeError("The practice code changed")
        if "Rows marked: 1 of 4" not in items:
            x, y = center(items[row])
            self.shell("input", "swipe", str(x), str(y), str(x), "24", "370")
            items = self.view("Rows marked:")
            self.shell("input", "swipe", str(x), "140", str(x), str(y + 720), "420")
        if "Rows marked: 1 of 4" not in items:
            raise RuntimeError("The practice mark was lost")
        print("Same practice code and one marked row", flush=True)

    def practice(self, profile: str) -> None:
        self.shell("am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
        for label in ("See an example", "Try sample codes"):
            self.tap(self.view(label)[label])
        items = self.view("Row 1,")
        row = next(key for key in items if key.startswith("Row 1,"))
        self.tap(items[row])
        self.check_mark(row)
        if profile == "Fold":
            self.position(0)
            self.check_mark(row)
        for angle in (90, 180):
            self.position(angle)
            self.check_mark(row)


def center(bounds: str) -> tuple[int, int]:
    left, top, right, bottom = map(int, re.findall(r"-?\d+", bounds))
    if right <= left or bottom <= top:
        raise RuntimeError(f"Empty bounds: {bounds}")
    return (left + right) // 2, (top + bottom) // 2


@contextmanager
def emulator(profile: str):
    sdk = Path(os.environ["ANDROID_HOME"])
    tools = sdk / "cmdline-tools" / os.environ.get("ANDROID_CMDLINE_TOOLS_VERSION", "latest")
    adb = str(sdk / "platform-tools/adb")
    abi = "arm64-v8a" if platform.machine() in ("arm64", "aarch64") else "x86_64"
    image = f"system-images;android-37.0;google_apis_ps16k;{abi}"
    port = 5582 if profile == "Fold" else 5584
    device = Device(adb, f"emulator-{port}")
    if device.serial in run(adb, "devices"):
        raise RuntimeError(f"{device.serial} is already in use")
    with tempfile.TemporaryDirectory(prefix="pact-avd-") as home:
        env = dict(os.environ, ANDROID_AVD_HOME=home)
        name = f"Pact{profile}"
        subprocess.run([tools / "bin/avdmanager", "create", "avd",
                        "-n", name, "-k", image, "-d", PROFILES[profile][0]],
                       input="no\n", text=True, env=env, check=True, timeout=90)
        command = [sdk / "emulator/emulator", "-avd", name, "-port", str(port), "-no-window", "-no-audio",
                   "-partition-size", "4096", "-no-snapshot", "-no-boot-anim", "-gpu", "swiftshader_indirect",
                   "-accel", "on"]
        with subprocess.Popen(command, env=env) as process:
            try:
                deadline = time.monotonic() + 300
                while time.monotonic() < deadline:
                    if process.poll() is not None:
                        raise RuntimeError(f"{name} stopped before boot")
                    if f"{device.serial}\tdevice" in run(adb, "devices"):
                        if (device.shell("getprop", "sys.boot_completed") == "1"
                                and device.shell("pm", "path", "android").startswith("package:")):
                            break
                    time.sleep(2)
                else:
                    raise TimeoutError(f"Boot timed out for {name}")
                if device.command("emu", "avd", "name").splitlines()[0] != name:
                    raise RuntimeError("Unexpected emulator on the selected port")
                print(device.shell("df", "-h", "/data"), flush=True)
                yield device
            finally:
                if process.poll() is None:
                    process.terminate()
                    try:
                        process.wait(timeout=30)
                    except subprocess.TimeoutExpired:
                        process.kill()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("profile", choices=PROFILES)
    profile = parser.parse_args().profile
    _, portrait, landscape = PROFILES[profile]
    with emulator(profile) as device:
        device.install()
        for angle, rotation, axis in ((90, 0, portrait), (90, 1, landscape), (180, 0, "flat")):
            device.position(angle, rotation)
            device.instrument("FoldWindowDeviceTest", 1, "-e", "fold", axis)
        device.instrument("TrialQrDecoderDeviceTest", 5)
        device.practice(profile)


if __name__ == "__main__":
    main()
