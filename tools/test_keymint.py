# SPDX-License-Identifier: MPL-2.0
"""Checks for device selection and the AndroidJUnitRunner output accepted as evidence."""

import unittest

import keymint


class DeviceTest(unittest.TestCase):
    def test_requires_one_online_physical_target(self):
        listing = "List of devices attached\none\tdevice\ntwo\tdevice\nother\toffline"
        self.assertEqual("two", keymint.target(listing, "two"))
        for devices, serial in ((listing, None), (listing, "other"), ("", None),
                                ("emulator-5554\tdevice", None), ("one\tunauthorized", None)):
            with self.subTest(serial=serial), self.assertRaises(keymint.Failure):
                keymint.target(devices, serial)


class InstrumentationTest(unittest.TestCase):
    def output(self, level="STRONG_BOX", code="0"):
        suite, method = keymint.PROBE.split("#")
        fields = f"INSTRUMENTATION_STATUS: class={suite}\nINSTRUMENTATION_STATUS: test={method}\n"
        progress = (f"INSTRUMENTATION_STATUS: pactLevel={level}\n"
                    "INSTRUMENTATION_STATUS: pactStep=run.added\nINSTRUMENTATION_STATUS_CODE: 2\n")
        return (fields + "INSTRUMENTATION_STATUS_CODE: 1\n" + (progress if level else "") + fields
                + f"INSTRUMENTATION_STATUS_CODE: {code}\nINSTRUMENTATION_CODE: -1\n")

    def test_accepts_only_the_requested_test_and_hardware_level(self):
        for level, name in (("STRONG_BOX", "StrongBox"), ("TRUSTED_ENVIRONMENT", "TEE")):
            self.assertEqual(name, keymint.verify(self.output(level), keymint.PROBE, "run.added"))
        self.assertIsNone(keymint.verify(self.output(None), keymint.PROBE, None))

    def test_runner_exit_alone_cannot_prove_success(self):
        complete = self.output()
        for output in ("", "INSTRUMENTATION_CODE: -1", complete + complete, complete.replace("run.added", "other.added"),
                       complete.replace("run.added", "run.baseline"),
                       complete.replace("INSTRUMENTATION_CODE: -1", "INSTRUMENTATION_CODE: 0"),
                       complete.replace("theProbeOpensWithTheOriginalKey", "anotherTest"),
                       complete + "INSTRUMENTATION_RESULT: shortMsg=Process crashed",
                       complete + "INSTRUMENTATION_STATUS: pactLevel=TRUSTED_ENVIRONMENT",
                       self.output(None), self.output("SOFTWARE"), self.output("UNKNOWN")):
            with self.subTest(output=output), self.assertRaises(keymint.Failure):
                keymint.verify(output, keymint.PROBE, "run.added")

    def test_error_failure_ignore_and_assumption_fail_closed(self):
        for code in ("-1", "-2", "-3", "-4"):
            with self.subTest(code=code), self.assertRaises(keymint.Failure):
                keymint.verify(self.output(code=code), keymint.PROBE, "run.added")
