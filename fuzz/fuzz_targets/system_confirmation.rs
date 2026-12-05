// SPDX-License-Identifier: MPL-2.0

#![no_main]

use libfuzzer_sys::fuzz_target;
use pact_protocol::confirmation::matches_test_prompt;

fuzz_target!(|data: &[u8]| {
    assert_eq!(
        matches_test_prompt(data),
        data == b"\xa2\x66prompt\x62OK\x65extra\x41\x01"
            || data == b"\xa2\x65extra\x41\x01\x66prompt\x62OK"
    );
});
