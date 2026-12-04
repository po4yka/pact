// SPDX-License-Identifier: MPL-2.0

#![no_main]

use libfuzzer_sys::fuzz_target;
use pact_protocol::ApprovalRequest;

fuzz_target!(|data: &[u8]| {
    // An accepted input is the single permitted encoding of its value.
    if let Ok(request) = ApprovalRequest::decode(data) {
        assert_eq!(request.encode().unwrap(), data);
    }
});
