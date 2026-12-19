// SPDX-License-Identifier: MPL-2.0

//! File and radio adapters. Only the exchange can accept a packet or revoke a device.

use crate::{TrialError::Rejected, capsule, error::Result, exchange::guard};
use pact_crypto::portable;
use pact_transport as channel;

/// A structurally valid but still untrusted file.
#[derive(uniffi::Record)]
pub struct TrialFile {
    /// Original bytes for the normal verification path.
    pub packet: Vec<u8>,
    /// True for an open management event.
    pub revocation: bool,
}

fn classify(packet: &[u8]) -> Result<bool> {
    if packet.first() == Some(&0x82) {
        if packet.len() > 8192 {
            return Err(Rejected);
        }
        let event = capsule::parse(packet)?;
        if event.evidence.is_some() || event.classic.len() != 64 || event.quantum.len() != 4627 {
            return Err(Rejected);
        }
        pact_trust::check_revocation_input(event.message)?;
        Ok(true)
    } else {
        channel::capsule(packet)?;
        Ok(false)
    }
}

/// Preserves the complete bytes of a capsule or a signed revocation.
///
/// # Errors
/// Rejects the wrong type or malformed framing.
#[uniffi::export]
pub fn trial_file(packet: Vec<u8>, revocation: bool) -> Result<Vec<u8>> {
    guard(move || {
        if classify(&packet)? == revocation {
            Ok(packet)
        } else {
            Err(Rejected)
        }
    })
}

/// Checks file framing without changing the current exchange.
///
/// # Errors
/// Rejects oversized and malformed files.
#[uniffi::export]
pub fn trial_read_file(file: Vec<u8>) -> Result<TrialFile> {
    guard(move || {
        Ok(TrialFile {
            revocation: classify(&file)?,
            packet: file,
        })
    })
}

/// Generates a new one-transfer QR secret.
///
/// # Errors
/// Rejects an unavailable entropy source.
#[uniffi::export]
pub fn trial_radio_key() -> Result<String> {
    guard(|| Ok(portable::present(&portable::generate()?)?))
}

/// Encrypts a complete file for a new foreground transfer.
///
/// # Errors
/// Rejects a wrong key format, bad file or provider failure.
#[uniffi::export]
pub fn trial_radio_seal(key: String, file: Vec<u8>) -> Result<Vec<u8>> {
    guard(move || {
        classify(&file)?;
        Ok(channel::seal(&portable::parse(key)?, &file)?)
    })
}

/// Authenticates the transfer before passing it to file import.
///
/// # Errors
/// Rejects the wrong session, malformed content or damage.
#[uniffi::export]
pub fn trial_radio_open(key: String, sealed: Vec<u8>) -> Result<Vec<u8>> {
    guard(move || {
        let file = channel::open(&portable::parse(key)?, &sealed)?;
        classify(&file)?;
        Ok(file)
    })
}

/// Returns one value within the negotiated GATT limit, including the frame header.
///
/// # Errors
/// Rejects invalid lengths and offsets.
#[uniffi::export]
pub fn trial_radio_frame(sealed: Vec<u8>, offset: u32, limit: u32) -> Result<Vec<u8>> {
    guard(move || Ok(channel::frame(&sealed, offset, limit)?))
}

/// State for one ordered transfer, cleared on disconnect.
#[derive(uniffi::Record)]
pub struct TrialRadioProgress {
    /// Sealed bytes received so far.
    pub partial: Vec<u8>,
    /// Declared size including nonce and tag.
    pub total: u32,
    /// True when the whole buffer is ready for authentication.
    pub complete: bool,
}

/// Checks and appends one GATT value. Start with an empty buffer and total zero.
///
/// # Errors
/// Rejects repeated or skipped frames, invalid sizes and overflow.
#[uniffi::export]
pub fn trial_radio_append(
    partial: Vec<u8>,
    frame: Vec<u8>,
    total: u32,
) -> Result<TrialRadioProgress> {
    guard(move || {
        let mut partial = partial;
        let total = channel::append(&mut partial, &frame, total)?;
        let complete = usize::try_from(total).ok() == Some(partial.len());
        Ok(TrialRadioProgress {
            partial,
            total,
            complete,
        })
    })
}
