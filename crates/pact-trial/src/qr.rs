// SPDX-License-Identifier: MPL-2.0

//! The animated QR transport of the trial path.
//!
//! Candidate of ADR-038, for debug and trial builds only. A pairing offer,
//! an introduction, and a capsule are larger than one QR code. The encoder
//! splits the bytes into Multipart UR fountain parts (BCR-2020-005) and
//! gives each part as text and as a QR matrix. The decoder collects parts in
//! any order until it can rebuild the bytes. The transport only carries the
//! bytes: the exchange checks them.

use crate::{
    error::{
        Result,
        TrialError::{InternalFailure, Rejected},
    },
    exchange::guard,
};
use qrcode::{EcLevel, QrCode};
use std::sync::Mutex;

/// The largest fragment of one part, in bytes. A part of this size is a QR
/// code of about version 20 at level M, which a phone camera reads from a
/// phone screen.
const MAX_FRAGMENT: usize = 400;

/// The largest message that the transport carries, in bytes.
const MAX_MESSAGE: usize = 64 * 1024;

/// The longest text of one part that the decoder reads.
const MAX_PART_TEXT: usize = 4 * 1024;

/// The most parts that one decoder reads. A fountain decoder keeps the mixed
/// parts, so the count limits the memory.
const MAX_PARTS: u32 = 1024;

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

/// Candidate of ADR-038, for debug and trial builds only. One part of a
/// transfer.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct TrialQrFrame {
    /// The text of the part, in upper case for the alphanumeric QR mode.
    pub text: String,
    /// The number of modules on one side of the QR matrix, without the
    /// quiet zone. The user interface adds a quiet zone of 4 modules.
    pub size: u32,
    /// The modules row by row, `size` × `size` values: 1 is dark, 0 is light.
    pub modules: Vec<u8>,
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

    /// Makes the next part.
    ///
    /// # Errors
    ///
    /// `InternalFailure` when the part or its QR matrix cannot be made.
    pub fn next_frame(&self) -> Result<TrialQrFrame> {
        guard(|| {
            let text = self
                .encoder
                .lock()
                .map_err(|_| InternalFailure)?
                .next_part()
                .map_err(|_| InternalFailure)?
                .to_ascii_uppercase();
            let code = QrCode::with_error_correction_level(text.as_bytes(), EcLevel::M)
                .map_err(|_| InternalFailure)?;
            let size = u32::try_from(code.width()).map_err(|_| InternalFailure)?;
            let modules = code
                .to_colors()
                .into_iter()
                .map(|color| u8::from(color == qrcode::Color::Dark))
                .collect();
            Ok(TrialQrFrame {
                text,
                size,
                modules,
            })
        })
    }
}

/// The state of a decoder.
struct DecoderState {
    decoder: ur::Decoder,
    parts: u32,
}

/// Candidate of ADR-038, for debug and trial builds only. Collects the parts
/// of an animated QR code. A part that does not read, or that is of an other
/// kind, fails alone: the decoder keeps the parts that it has.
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
                parts: 0,
            }),
        }
    }

    /// Reads the text of one scanned part. A part that the decoder has
    /// already read changes nothing.
    ///
    /// # Errors
    ///
    /// `Rejected` for a text that is not a part of this kind or of this
    /// transfer, and after 1024 parts.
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
            if !text.starts_with(&self.prefix) {
                return Err(Rejected);
            }
            let mut state = self.state.lock().map_err(|_| InternalFailure)?;
            if !state.decoder.complete() {
                if state.parts >= MAX_PARTS {
                    return Err(Rejected);
                }
                state.parts = state.parts.saturating_add(1);
                state.decoder.receive(&text).map_err(|_| Rejected)?;
            }
            progress(&state.decoder)
        })
    }

    /// Returns the bytes when the decoder has all fragments, else nothing.
    ///
    /// # Errors
    ///
    /// `Rejected` when the rebuilt bytes do not match their checksum or are
    /// larger than 64 KiB.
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
            let frame = encoder.next_frame()?;
            if index < skip {
                continue;
            }
            if decoder.receive(frame.text)?.complete {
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
    fn the_frame_is_an_upper_case_square_qr_matrix() -> Result<()> {
        let encoder = TrialQrEncoder::new(TrialQrKind::Capsule, message(6_600))?;
        assert_eq!(encoder.total(), 17);
        let frame = encoder.next_frame()?;
        assert!(frame.text.starts_with("UR:PACT-CAPSULE/1-17/"));
        let side = usize::try_from(frame.size).unwrap_or(0);
        assert_eq!(frame.modules.len(), side.saturating_mul(side));
        assert!(frame.size <= 101, "version 21 or lower: {}", frame.size);
        assert!(frame.modules.iter().all(|module| *module <= 1));
        Ok(())
    }

    #[test]
    fn a_part_of_an_other_kind_fails_and_the_decoder_keeps_its_parts() -> Result<()> {
        let offer = TrialQrEncoder::new(TrialQrKind::Offer, message(2_000))?;
        let capsule = TrialQrEncoder::new(TrialQrKind::Capsule, message(2_000))?;
        let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
        let first = decoder.receive(offer.next_frame()?.text)?;
        assert_eq!((first.read, first.total), (1, 5));
        assert_eq!(
            decoder.receive(capsule.next_frame()?.text),
            Err(TrialError::Rejected)
        );
        assert_eq!(
            decoder.receive("not a code".into()),
            Err(TrialError::Rejected)
        );
        assert_eq!(decoder.receive(offer.next_frame()?.text)?.read, 2);
        assert_eq!(decoder.message()?, None);
        Ok(())
    }

    #[test]
    fn a_part_of_an_other_transfer_of_the_same_kind_fails() -> Result<()> {
        let first = TrialQrEncoder::new(TrialQrKind::Offer, message(2_000))?;
        let second = TrialQrEncoder::new(TrialQrKind::Offer, message(3_000))?;
        let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
        decoder.receive(first.next_frame()?.text)?;
        assert_eq!(
            decoder.receive(second.next_frame()?.text),
            Err(TrialError::Rejected)
        );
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
