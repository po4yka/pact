// SPDX-License-Identifier: MPL-2.0

#![no_main]

use libfuzzer_sys::fuzz_target;
use pact_protocol::SignedRequest;

fuzz_target!(|data: &[u8]| {
    if let Ok(object) = SignedRequest::decode_unverified(data) {
        assert_eq!(object.to_be_signed().unwrap(), data);
    }
});
