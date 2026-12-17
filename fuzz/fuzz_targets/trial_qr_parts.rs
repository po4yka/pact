// SPDX-License-Identifier: MPL-2.0

//! Scanned text goes into the animated QR decoder of the trial path. The
//! input is split at line breaks into parts. The decoder must not panic,
//! and a complete message must stay within the limit of 64 KiB.

#![no_main]

use libfuzzer_sys::fuzz_target;
use pact_trial::{TrialQrDecoder, TrialQrKind};

fuzz_target!(|data: &[u8]| {
    let text = String::from_utf8_lossy(data);
    let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
    for part in text.split('\n') {
        let _ = decoder.receive(part.to_owned());
    }
    if let Ok(Some(message)) = decoder.message() {
        assert!(!message.is_empty() && message.len() <= 64 * 1024);
    }
});
