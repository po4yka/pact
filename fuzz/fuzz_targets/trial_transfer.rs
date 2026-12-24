// SPDX-License-Identifier: MPL-2.0

//! Check untrusted carrier bytes before contact selection or a recovery key prompt.

#![no_main]

use libfuzzer_sys::fuzz_target;
use pact_trial::{trial_check_archive, trial_file, trial_radio_append, trial_read_file};

fuzz_target!(|data: &[u8]| {
    if data.len() > 16 * 1024 * 1024 + 1 {
        return;
    }
    if trial_check_archive(data.to_vec()).is_ok() {
        assert!(data.len() <= 16 * 1024 * 1024);
    }
    if let Ok(file) = trial_read_file(data.to_vec()) {
        assert!(data.len() <= 68 * 1024);
        assert_eq!(data, trial_file(file.packet, file.revocation).unwrap());
    }
    if let Ok(state) = trial_radio_append(Vec::new(), data.to_vec(), 0) {
        assert!((41..=68 * 1024 + 40).contains(&state.total));
        assert_eq!(state.partial, &data[8..]);
        assert_eq!(state.complete, state.partial.len() == state.total as usize);
        assert!(trial_radio_append(state.partial, data.to_vec(), state.total).is_err());
    }
});
