// SPDX-License-Identifier: MPL-2.0

#![no_main]

use libfuzzer_sys::fuzz_target;
use pact_protocol::ApprovalRequest;

fuzz_target!(|data: &[u8]| {
    if let Ok(request) = ApprovalRequest::decode(data) {
        assert_eq!(request.encode().unwrap(), data);
    }
});
