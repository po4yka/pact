# SPDX-License-Identifier: MPL-2.0
"""Reject physical targets and incomplete test runs."""

import unittest
from unittest.mock import patch

from compatibility import mobile_exchange


class MobileExchangeTest(unittest.TestCase):
    @patch.object(mobile_exchange, "run")
    def test_requires_an_emulator_serial(self, run):
        for serial in ["device", "emulator-", "emulator-5554 extra"]:
            with self.assertRaises(ValueError):
                mobile_exchange.targets(serial, "ios")
        run.assert_not_called()

    @patch.object(mobile_exchange, "run", return_value=b"0")
    def test_rejects_a_physical_target_even_with_an_emulator_serial(self, run):
        with self.assertRaises(ValueError):
            mobile_exchange.targets("emulator-5554", "ios")
        run.assert_called_once_with("adb", "-s", "emulator-5554", "shell", "getprop", "ro.kernel.qemu")

    @patch.object(mobile_exchange, "run")
    def test_requires_a_booted_ios_simulator(self, run):
        devices = b'{"devices":{"runtime.iOS-27-0":[{"udid":"ios"}],"runtime.tvOS-27-0":[{"udid":"tv"}]}}'
        run.side_effect = [b"1", devices] * 3
        for udid in ["missing", "tv"]:
            with self.assertRaises(ValueError):
                mobile_exchange.targets("emulator-5554", udid)
        self.assertEqual(mobile_exchange.targets("emulator-5554", "ios"), ("adb", "-s", "emulator-5554"))

    def test_ios_requires_both_cases_to_pass_once(self):
        guidance = {"nodeType": "Test Case", "result": "Passed",
                    "nodeIdentifier": "OperationCompatibilityTests/guidanceMatchesTheCommonCases()"}
        carrier = {"nodeType": "Test Case", "result": "Passed",
                   "nodeIdentifier": "TrialCarrierTests/checkFileFraming()"}
        bundle = {"nodeType": "Unit test bundle", "name": "PactCoreFFITests"}
        mobile_exchange.check_ios_cases([dict(bundle, children=[carrier, guidance])])
        for cases in [[carrier], [carrier, dict(guidance, result="Skipped")], [carrier, carrier]]:
            with self.assertRaises(ValueError):
                mobile_exchange.check_ios_cases([dict(bundle, children=cases)])

    def test_android_requires_the_named_cases_even_with_a_success_summary(self):
        def result(suite, name, code):
            return (f"INSTRUMENTATION_STATUS: class={mobile_exchange.PACKAGE}.{suite}\n"
                    f"INSTRUMENTATION_STATUS: test={name}\n"
                    f"INSTRUMENTATION_STATUS_CODE: {code}\n")

        guidance = result("OperationCompatibilityTest", "guidanceMatchesTheCommonCases", 0)
        carrier = result("TrialCarrierTest", "checkFileFraming", 0)
        summary = "OK (2 tests)\nINSTRUMENTATION_CODE: -1\n"
        mobile_exchange.check_android_cases((carrier + guidance + summary).encode())
        for other in ["", carrier, guidance.replace(": 0", ": -3"), guidance.replace("Cases", "Other")]:
            with self.assertRaises(ValueError):
                mobile_exchange.check_android_cases((carrier + other + summary).encode())
