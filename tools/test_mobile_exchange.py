# SPDX-License-Identifier: MPL-2.0
"""Reject a physical target before the test APK can be installed."""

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
