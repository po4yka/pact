// SPDX-License-Identifier: MPL-2.0

//! The animated QR transport of the trial path.
//!
//! Candidate of ADR-038, for debug and trial builds only. A pairing offer,
//! an introduction, and a capsule are larger than one QR code. The encoder
//! splits the bytes into Multipart UR fountain parts (BCR-2020-005) and
//! gives each part as text. Each platform makes the QR image of the text.
//! The decoder collects parts in any order until it can rebuild the bytes.
//! The transport only carries the bytes: the exchange checks them.

use crate::{
    error::{
        Result,
        TrialError::{InternalFailure, Rejected, Stale},
    },
    exchange::guard,
};
use std::{collections::BTreeSet, sync::Mutex};

/// The largest fragment of one part, in bytes. The text of a part of this
/// size is a QR code of about version 20 at level M in the alphanumeric mode,
/// which a phone camera reads from a phone screen.
const MAX_FRAGMENT: usize = 400;

/// The largest message that the transport carries, in bytes.
const MAX_MESSAGE: usize = 64 * 1024;

/// The longest text of one part that the decoder reads.
const MAX_PART_TEXT: usize = 4 * 1024;

/// The most fragments of one transfer: a message of 64 KiB. The decoder of
/// `ur` allocates memory in proportion to the fragment count of a part, so
/// the decoder rejects a larger count before `ur` reads the part.
const MAX_FRAGMENTS: u32 = 164;

/// The most different parts that one decoder keeps. The decoder keeps the
/// text of each part that it accepts, and a fountain decoder keeps the mixed
/// parts, so the count limits the memory. A part that the decoder already
/// has, or that it rejects, does not count.
const MAX_PARTS: usize = 1024;

/// Candidate of ADR-038, for debug and trial builds only. What the bytes of
/// a transfer are. Each kind has its own UR type, so a scan of the wrong
/// code fails.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum TrialQrKind {
    /// The offer of `TrialExchange::offer`.
    Offer,
    /// The introduction of `TrialExchange::introduce`.
    Introduction,
    /// A request or a reply capsule.
    Capsule,
}

impl TrialQrKind {
    /// The UR type of the kind.
    const fn ur_type(self) -> &'static str {
        match self {
            Self::Offer => "pact-offer",
            Self::Introduction => "pact-introduction",
            Self::Capsule => "pact-capsule",
        }
    }
}

/// Candidate of ADR-038, for debug and trial builds only. The progress of a
/// decoder.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Record)]
pub struct TrialQrProgress {
    /// The fragments that the decoder has, received or rebuilt.
    pub read: u32,
    /// The number of fragments of the message. 0 before the first part.
    pub total: u32,
    /// True when the decoder can give the message.
    pub complete: bool,
}

/// Candidate of ADR-038, for debug and trial builds only. Splits bytes into
/// the parts of an animated QR code. The first `total` parts are the plain
/// fragments, the parts after them are fountain parts, without end.
#[derive(uniffi::Object)]
pub struct TrialQrEncoder {
    encoder: Mutex<ur::Encoder<'static>>,
    total: u32,
}

#[uniffi::export]
impl TrialQrEncoder {
    /// Makes an encoder for the bytes of one transfer.
    ///
    /// # Errors
    ///
    /// `Rejected` for no bytes or for more than 64 KiB.
    #[uniffi::constructor]
    #[expect(
        clippy::needless_pass_by_value,
        reason = "UniFFI passes an owned value"
    )]
    pub fn new(kind: TrialQrKind, bytes: Vec<u8>) -> Result<Self> {
        guard(|| {
            if bytes.is_empty() || bytes.len() > MAX_MESSAGE {
                return Err(Rejected);
            }
            let encoder =
                ur::Encoder::new(&bytes, MAX_FRAGMENT, kind.ur_type()).map_err(|_| Rejected)?;
            let total = u32::try_from(encoder.fragment_count()).map_err(|_| Rejected)?;
            Ok(Self {
                encoder: Mutex::new(encoder),
                total,
            })
        })
    }

    /// The number of fragments: the parts that a decoder needs at least.
    #[must_use]
    pub fn total(&self) -> u32 {
        self.total
    }

    /// Makes the text of the next part, in upper case for the alphanumeric
    /// QR mode.
    ///
    /// # Errors
    ///
    /// `InternalFailure` when the part cannot be made.
    pub fn next_part(&self) -> Result<String> {
        guard(|| {
            Ok(self
                .encoder
                .lock()
                .map_err(|_| InternalFailure)?
                .next_part()
                .map_err(|_| InternalFailure)?
                .to_ascii_uppercase())
        })
    }
}

/// The state of a decoder.
struct DecoderState {
    decoder: ur::Decoder,
    seen: BTreeSet<String>,
}

/// Candidate of ADR-038, for debug and trial builds only. Collects the parts
/// of an animated QR code. A part that does not read, or that is of another
/// kind or transfer, fails alone: the decoder keeps the parts that it has.
/// The first part that the decoder accepts sets the transfer. When the
/// decoder returns `Stale` many times in a row, or `message` returns
/// `Rejected`, the platform makes a new decoder.
#[derive(uniffi::Object)]
pub struct TrialQrDecoder {
    prefix: String,
    state: Mutex<DecoderState>,
}

#[uniffi::export]
impl TrialQrDecoder {
    /// Makes a decoder for one kind of transfer.
    #[uniffi::constructor]
    #[must_use]
    pub fn new(kind: TrialQrKind) -> Self {
        Self {
            prefix: format!("ur:{}/", kind.ur_type()),
            state: Mutex::new(DecoderState {
                decoder: ur::Decoder::default(),
                seen: BTreeSet::new(),
            }),
        }
    }

    /// Reads the text of one scanned part. A part that the decoder already
    /// has changes nothing. After the decoder is complete, it ignores more
    /// parts.
    ///
    /// # Errors
    ///
    /// `Rejected` for a text that is not a part of this kind or that does not
    /// read, or for a part of more than 164 fragments. `Stale` for a part of
    /// another transfer, and when the decoder has 1,024 parts.
    #[expect(
        clippy::needless_pass_by_value,
        reason = "UniFFI passes an owned value"
    )]
    pub fn receive(&self, text: String) -> Result<TrialQrProgress> {
        guard(|| {
            if text.len() > MAX_PART_TEXT {
                return Err(Rejected);
            }
            let text = text.trim().to_ascii_lowercase();
            text.strip_prefix(self.prefix.as_str())
                .and_then(sequence)
                .ok_or(Rejected)?;
            let mut state = self.state.lock().map_err(|_| InternalFailure)?;
            if state.decoder.complete() || state.seen.contains(&text) {
                return progress(&state.decoder);
            }
            if state.seen.len() >= MAX_PARTS {
                return Err(Stale);
            }
            state.decoder.receive(&text).map_err(|error| match error {
                ur::ur::Error::Fountain(ur::fountain::Error::InconsistentPart) => Stale,
                _ => Rejected,
            })?;
            state.seen.insert(text);
            progress(&state.decoder)
        })
    }

    /// Returns the bytes when the decoder has all fragments, else nothing.
    ///
    /// # Errors
    ///
    /// `Rejected` when the rebuilt bytes do not match their checksum or are
    /// larger than 64 KiB. The decoder then stays in this state.
    pub fn message(&self) -> Result<Option<Vec<u8>>> {
        guard(|| {
            let state = self.state.lock().map_err(|_| InternalFailure)?;
            match state.decoder.message().map_err(|_| Rejected)? {
                Some(bytes) if bytes.len() > MAX_MESSAGE => Err(Rejected),
                message => Ok(message),
            }
        })
    }
}

/// The sequence number of a part, from the text after the type:
/// `<sequence>-<fragments>/<body>`. Nothing when the numbers do not read, when
/// the sequence is 0, or when the part has 0 or more than 164 fragments.
fn sequence(rest: &str) -> Option<u32> {
    let (indices, _) = rest.split_once('/')?;
    let (sequence, fragments) = indices.split_once('-')?;
    let sequence: u32 = sequence.parse().ok()?;
    let fragments: u32 = fragments.parse().ok()?;
    (sequence > 0 && (1..=MAX_FRAGMENTS).contains(&fragments)).then_some(sequence)
}

/// The progress of a decoder.
fn progress(decoder: &ur::Decoder) -> Result<TrialQrProgress> {
    let total = u32::try_from(decoder.fragment_count()).map_err(|_| Rejected)?;
    let read =
        u32::try_from(decoder.resolved_fragment_count().unwrap_or(0)).map_err(|_| Rejected)?;
    Ok(TrialQrProgress {
        read,
        total,
        complete: decoder.complete(),
    })
}

#[cfg(test)]
mod tests {
    use super::{TrialQrDecoder, TrialQrEncoder, TrialQrKind};
    use crate::{TrialError, error::Result};

    fn message(len: usize) -> Vec<u8> {
        (0..len)
            .map(|i| u8::try_from(i % 251).unwrap_or(0))
            .collect()
    }

    fn transfer(kind: TrialQrKind, bytes: &[u8], skip: usize) -> Result<Vec<u8>> {
        let encoder = TrialQrEncoder::new(kind, bytes.to_vec())?;
        let decoder = TrialQrDecoder::new(kind);
        for index in 0..200_usize {
            let part = encoder.next_part()?;
            if index < skip {
                continue;
            }
            if decoder.receive(part)?.complete {
                break;
            }
        }
        decoder.message()?.ok_or(TrialError::Stale)
    }

    #[test]
    fn an_offer_of_the_size_of_a_pairing_offer_goes_through() -> Result<()> {
        let bytes = message(6_600);
        assert_eq!(transfer(TrialQrKind::Offer, &bytes, 0)?, bytes);
        Ok(())
    }

    #[test]
    fn a_scan_that_misses_the_first_parts_completes_from_fountain_parts() -> Result<()> {
        let bytes = message(6_600);
        assert_eq!(transfer(TrialQrKind::Introduction, &bytes, 5)?, bytes);
        Ok(())
    }

    #[test]
    fn the_part_is_upper_case_alphanumeric_text() -> Result<()> {
        let encoder = TrialQrEncoder::new(TrialQrKind::Capsule, message(6_600))?;
        assert_eq!(encoder.total(), 17);
        let part = encoder.next_part()?;
        assert!(part.starts_with("UR:PACT-CAPSULE/1-17/"));
        assert!(part.len() < 1_000, "one part is {} characters", part.len());
        assert!(
            part.chars()
                .all(|c| c.is_ascii_uppercase() || c.is_ascii_digit() || ":/-".contains(c))
        );
        Ok(())
    }

    #[test]
    fn a_part_of_an_other_kind_fails_and_the_decoder_keeps_its_parts() -> Result<()> {
        let offer = TrialQrEncoder::new(TrialQrKind::Offer, message(2_000))?;
        let capsule = TrialQrEncoder::new(TrialQrKind::Capsule, message(2_000))?;
        let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
        let first = decoder.receive(offer.next_part()?)?;
        assert_eq!((first.read, first.total), (1, 5));
        assert_eq!(
            decoder.receive(capsule.next_part()?),
            Err(TrialError::Rejected)
        );
        assert_eq!(
            decoder.receive("not a code".into()),
            Err(TrialError::Rejected)
        );
        assert_eq!(decoder.receive(offer.next_part()?)?.read, 2);
        assert_eq!(decoder.message()?, None);
        Ok(())
    }

    #[test]
    fn a_part_of_an_other_transfer_of_the_same_kind_fails() -> Result<()> {
        let first = TrialQrEncoder::new(TrialQrKind::Offer, message(2_000))?;
        let second = TrialQrEncoder::new(TrialQrKind::Offer, message(3_000))?;
        let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
        decoder.receive(first.next_part()?)?;
        assert_eq!(decoder.receive(second.next_part()?), Err(TrialError::Stale));
        assert_eq!(decoder.receive(first.next_part()?)?.read, 2);
        Ok(())
    }

    #[test]
    fn parts_in_a_shuffled_order_with_losses_and_repeats_complete() -> Result<()> {
        let bytes = message(64 * 1024);
        let encoder = TrialQrEncoder::new(TrialQrKind::Capsule, bytes.clone())?;
        assert_eq!(encoder.total(), 164);
        let parts: Vec<String> = (0..400)
            .map(|_| encoder.next_part())
            .collect::<Result<_>>()?;
        for seed in 1..=4_u64 {
            let decoder = TrialQrDecoder::new(TrialQrKind::Capsule);
            let mut state = seed;
            let mut order: Vec<&String> = parts.iter().collect();
            for index in (1..order.len()).rev() {
                state = state
                    .wrapping_mul(6_364_136_223_846_793_005)
                    .wrapping_add(1);
                let other = usize::try_from(state >> 33).unwrap_or(0) % index.saturating_add(1);
                order.swap(index, other);
            }
            for (index, part) in order.iter().enumerate() {
                // Drop one part of three, and read each kept part twice.
                if index % 3 == 0 {
                    continue;
                }
                decoder.receive((*part).clone())?;
                decoder.receive((*part).clone())?;
            }
            assert_eq!(decoder.message()?, Some(bytes.clone()), "seed {seed}");
        }
        Ok(())
    }

    #[test]
    fn a_part_with_a_huge_fragment_count_is_rejected_before_it_is_read() -> Result<()> {
        let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
        for text in [
            "UR:PACT-OFFER/4000000001-4000000000/LPAMAMAMAM",
            "UR:PACT-OFFER/166-165/LPAMAMAMAM",
            "UR:PACT-OFFER/0-5/LPAMAMAMAM",
            "UR:PACT-OFFER/1-0/LPAMAMAMAM",
            "UR:PACT-OFFER/A-5/LPAMAMAMAM",
        ] {
            assert_eq!(
                decoder.receive(text.into()),
                Err(TrialError::Rejected),
                "{text}"
            );
        }
        let offer = TrialQrEncoder::new(TrialQrKind::Offer, message(2_000))?;
        assert_eq!(decoder.receive(offer.next_part()?)?.read, 1);
        Ok(())
    }

    #[test]
    fn repeated_parts_do_not_use_up_the_part_limit() -> Result<()> {
        let encoder = TrialQrEncoder::new(TrialQrKind::Offer, message(6_600))?;
        let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
        let first = encoder.next_part()?;
        for _ in 0..2_000 {
            assert_eq!(decoder.receive(first.clone())?.read, 1);
        }
        while !decoder.receive(encoder.next_part()?)?.complete {}
        assert!(decoder.message()?.is_some());
        Ok(())
    }

    #[test]
    fn no_bytes_and_too_many_bytes_are_rejected() {
        assert!(TrialQrEncoder::new(TrialQrKind::Offer, Vec::new()).is_err());
        assert!(TrialQrEncoder::new(TrialQrKind::Offer, message(64 * 1024 + 1)).is_err());
    }

    #[test]
    fn a_too_long_text_is_rejected() {
        let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
        assert_eq!(
            decoder.receive(format!("ur:pact-offer/{}", "a".repeat(5_000))),
            Err(TrialError::Rejected)
        );
    }
}
