// SPDX-License-Identifier: MPL-2.0

//! The animated QR transport of the trial path.
//!
//! Candidate of ADR-038, for debug and trial builds only. A pairing offer,
//! an introduction, and a capsule are larger than one QR code. The encoder
//! puts the bytes in a CBOR byte string and splits it into Multipart UR
//! parts (BCR-2020-005, BCR-2024-001). It gives each part as upper-case
//! text, and each platform makes the QR image of the text. The decoder
//! collects parts in any order until it can rebuild the bytes. The
//! transport only carries the bytes: the exchange checks them.
//!
//! The codec is in this crate: `bytewords` (BCR-2020-012 and CRC-32),
//! `fountain` (the fountain code), and `ur` (the UR text and the CBOR of a
//! part). It gives the parts of the reference implementation `bc-ur`.

mod bytewords;
mod fountain;
mod ur;

#[cfg(test)]
mod tests;

use crate::{
    error::{
        Result,
        TrialError::{InternalFailure, Rejected, Stale},
    },
    exchange::guard,
};
use fountain::{Decoder, Encoder, Limits, Part, Refusal};
use std::{collections::BTreeSet, sync::Mutex};

/// The largest fragment of one part, in bytes. The text of a part of this
/// size is a QR code of about version 20 at level M in the alphanumeric mode,
/// which a phone camera reads from a phone screen.
const MAX_FRAGMENT: usize = 400;

/// The largest message that the transport carries, in bytes.
const MAX_MESSAGE: usize = 68 * 1024;

/// The bytes of the CBOR head of a byte string of at most `MAX_MESSAGE`
/// bytes.
const CBOR_OVERHEAD: usize = 5;

/// The most fragments of one transfer: a message of 68 KiB in fragments of
/// 400 bytes. The decoder allocates memory in proportion to the fragment
/// count of the first part, so it rejects a larger count first.
const MAX_FRAGMENTS: usize = 175;

/// The longest text of one part that the decoder reads: the alphanumeric
/// capacity of a QR code of version 40 at level H.
const MAX_PART_TEXT: usize = 1_852;

/// The most different parts that one decoder keeps. The decoder keeps the
/// text of each part that it accepts, so the count limits the memory. A part
/// that the decoder already has, or that it rejects, does not count.
const MAX_PARTS: usize = 1024;

/// The limits of the fountain decoder for the CBOR byte string.
const LIMITS: Limits = Limits {
    max_message_len: MAX_MESSAGE.saturating_add(CBOR_OVERHEAD),
    max_fragments: MAX_FRAGMENTS,
    max_fragment_len: MAX_FRAGMENT,
};

/// Candidate of ADR-038, for debug and trial builds only. What the bytes of
/// a transfer are. Each kind has its own UR type, so a scan of the wrong
/// code fails.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum TrialQrKind {
    /// The commitment and the items of a pairing in person: its first two
    /// codes.
    Offer,
    /// The signed messages of a pairing in person: its last three codes.
    Confirmation,
    /// A request capsule.
    Capsule,
    /// A reply capsule.
    Reply,
    /// A public device card and its signed self-revocation for offline custody.
    Emergency,
}

impl TrialQrKind {
    /// The UR type of the kind.
    const fn ur_type(self) -> &'static str {
        match self {
            Self::Offer => "pact-offer",
            Self::Confirmation => "pact-confirmation",
            Self::Capsule => "pact-capsule",
            Self::Reply => "pact-reply",
            Self::Emergency => "pact-emergency",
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
/// fragments, the parts after them are fountain parts, without end. A
/// message of one fragment gives the same single-part text each time.
#[derive(uniffi::Object)]
pub struct TrialQrEncoder {
    kind: TrialQrKind,
    single: Option<String>,
    encoder: Mutex<Encoder>,
    total: u32,
}

#[uniffi::export]
impl TrialQrEncoder {
    /// Makes an encoder for the bytes of one transfer.
    ///
    /// # Errors
    ///
    /// `Rejected` for no bytes or for more than 68 KiB.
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
            let cbor = ur::byte_string(&bytes);
            let encoder = Encoder::new(&cbor, MAX_FRAGMENT).ok_or(Rejected)?;
            let total = encoder.seq_len();
            let fits = usize::try_from(total).is_ok_and(|count| count <= MAX_FRAGMENTS)
                && encoder.fragment_len() <= MAX_FRAGMENT;
            if !fits {
                return Err(Rejected);
            }
            let single = (total == 1).then(|| ur::single(kind.ur_type(), &cbor));
            Ok(Self {
                kind,
                single,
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
    /// `InternalFailure` when the state is not usable.
    pub fn next_part(&self) -> Result<String> {
        guard(|| {
            if let Some(single) = &self.single {
                return Ok(single.clone());
            }
            let mut encoder = self.encoder.lock().map_err(|_| InternalFailure)?;
            Ok(ur::multipart(self.kind.ur_type(), &encoder.next_part()))
        })
    }
}

/// The state of a decoder.
struct DecoderState {
    decoder: Decoder,
    seen: BTreeSet<String>,
    message: Option<Vec<u8>>,
}

impl DecoderState {
    /// An empty state.
    fn new() -> Self {
        Self {
            decoder: Decoder::new(LIMITS),
            seen: BTreeSet::new(),
            message: None,
        }
    }

    /// The progress of the state.
    fn progress(&self) -> Result<TrialQrProgress> {
        let (read, total) = self.decoder.progress();
        Ok(TrialQrProgress {
            read: u32::try_from(read).map_err(|_| InternalFailure)?,
            total: u32::try_from(total).map_err(|_| InternalFailure)?,
            complete: self.message.is_some(),
        })
    }
}

/// Candidate of ADR-038, for debug and trial builds only. Collects the parts
/// of an animated QR code. A part that does not read, or that is of another
/// kind or transfer, fails alone: the decoder keeps the parts that it has.
/// The first part that the decoder accepts sets the transfer. When the
/// decoder gives `Stale` many times in a row, the platform calls `reset`,
/// for example from a "Scan again" action.
#[derive(uniffi::Object)]
pub struct TrialQrDecoder {
    kind: TrialQrKind,
    state: Mutex<DecoderState>,
}

#[uniffi::export]
impl TrialQrDecoder {
    /// Makes a decoder for one kind of transfer.
    #[uniffi::constructor]
    #[must_use]
    pub fn new(kind: TrialQrKind) -> Self {
        Self {
            kind,
            state: Mutex::new(DecoderState::new()),
        }
    }

    /// Reads the text of one scanned part. A part that the decoder already
    /// has changes nothing. After the decoder is complete, it ignores more
    /// parts.
    ///
    /// # Errors
    ///
    /// `Rejected` for a text that is not a part of this kind, that does not
    /// read, or that is out of the limits. `Rejected` also when the decoder
    /// has all fragments but the message is wrong: the decoder then starts
    /// again. `Stale` for a part of another transfer, and when the decoder
    /// has 1,024 parts.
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
            let part = part(self.kind, &text)?;
            let mut state = self.state.lock().map_err(|_| InternalFailure)?;
            if state.message.is_some() || state.seen.contains(&text) {
                return state.progress();
            }
            if state.seen.len() >= MAX_PARTS {
                return Err(Stale);
            }
            match state.decoder.receive(&part) {
                Ok(()) => {}
                Err(Refusal::Invalid) => return Err(Rejected),
                Err(Refusal::Mixed) => return Err(Stale),
                Err(Refusal::Corrupt) => {
                    *state = DecoderState::new();
                    return Err(Rejected);
                }
            }
            state.seen.insert(text);
            if let Some(cbor) = state.decoder.message() {
                let message = ur::read_byte_string(cbor)
                    .filter(|bytes| (1..=MAX_MESSAGE).contains(&bytes.len()))
                    .map(<[u8]>::to_vec);
                let Some(message) = message else {
                    *state = DecoderState::new();
                    return Err(Rejected);
                };
                state.message = Some(message);
            }
            state.progress()
        })
    }

    /// Returns the bytes when the decoder is complete, else nothing.
    ///
    /// # Errors
    ///
    /// `InternalFailure` when the state is not usable.
    pub fn message(&self) -> Result<Option<Vec<u8>>> {
        guard(|| {
            let state = self.state.lock().map_err(|_| InternalFailure)?;
            Ok(state.message.clone())
        })
    }

    /// Returns the progress now. After a `Rejected` for a wrong message
    /// the decoder starts again, and the progress has no part read: the
    /// platform reads it here to show the new count.
    ///
    /// # Errors
    ///
    /// `InternalFailure` when the state is not usable.
    pub fn progress(&self) -> Result<TrialQrProgress> {
        guard(|| {
            let state = self.state.lock().map_err(|_| InternalFailure)?;
            state.progress()
        })
    }

    /// Drops all parts, so the decoder can read a new transfer. It also
    /// makes a decoder usable again after an internal failure.
    ///
    /// # Errors
    ///
    /// None in practice: the call always replaces the state.
    pub fn reset(&self) -> Result<()> {
        guard(|| {
            *self
                .state
                .lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner) = DecoderState::new();
            Ok(())
        })
    }
}

/// The fountain part of a lower-case `text` of `kind`. A single-part UR is
/// the part 1 of 1.
fn part(kind: TrialQrKind, text: &str) -> Result<Part> {
    match ur::read(kind.ur_type(), text).ok_or(Rejected)? {
        ur::Text::Part(part) => Ok(part),
        ur::Text::Single(cbor) => Ok(Part {
            seq_num: 1,
            seq_len: 1,
            message_len: u32::try_from(cbor.len()).map_err(|_| Rejected)?,
            checksum: bytewords::crc32(&cbor),
            data: cbor,
        }),
    }
}

/// The text of a part of `kind` with any header and data, and with a valid
/// checksum of the text. A fuzz target uses it to reach the fountain decoder
/// past the checksum of the text. Only a build with `--cfg fuzzing` has it.
#[cfg(fuzzing)]
#[doc(hidden)]
#[must_use]
pub fn fuzz_part_text(
    kind: TrialQrKind,
    seq_num: u32,
    seq_len: u32,
    message_len: u32,
    checksum: u32,
    data: Vec<u8>,
) -> String {
    ur::multipart(
        kind.ur_type(),
        &Part {
            seq_num,
            seq_len,
            message_len,
            checksum,
            data,
        },
    )
}
