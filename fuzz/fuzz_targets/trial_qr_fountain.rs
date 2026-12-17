// SPDX-License-Identifier: MPL-2.0

//! Parts with any header and data, but with a valid checksum of the text, go
//! into the animated QR decoder of the trial path. Thus the input reaches
//! the fountain decoder. Each record of the input is 17 bytes of header
//! fields and a data length, then the data. The decoder must not panic, and
//! a complete message must stay within the limit of 64 KiB.

#![no_main]

use libfuzzer_sys::fuzz_target;
use pact_trial::{TrialQrDecoder, TrialQrKind, fuzz_part_text};

/// Reads a big-endian number of `N` bytes from the start of `data`.
fn take<const N: usize>(data: &mut &[u8]) -> Option<[u8; N]> {
    let (head, rest) = data.split_first_chunk::<N>()?;
    *data = rest;
    Some(*head)
}

fuzz_target!(|input: &[u8]| {
    let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
    let mut data = input;
    for _ in 0..256 {
        let Some(seq_num) = take::<2>(&mut data) else { break };
        let Some([seq_len, message_len_high]) = take::<2>(&mut data) else { break };
        let Some(message_len) = take::<2>(&mut data) else { break };
        let Some(checksum) = take::<4>(&mut data) else { break };
        let Some([length]) = take::<1>(&mut data) else { break };
        let length = usize::from(length).saturating_mul(2).min(data.len());
        let (part, rest) = data.split_at(length);
        data = rest;
        let text = fuzz_part_text(
            TrialQrKind::Offer,
            u32::from(u16::from_be_bytes(seq_num)),
            u32::from(seq_len),
            u32::from(message_len_high) << 16 | u32::from(u16::from_be_bytes(message_len)),
            u32::from_be_bytes(checksum),
            part.to_vec(),
        );
        if decoder.receive(text).is_ok_and(|progress| progress.complete) {
            let message = decoder.message().ok().flatten().unwrap_or_default();
            assert!(!message.is_empty() && message.len() <= 64 * 1024);
        }
    }
});
