// SPDX-License-Identifier: MPL-2.0

//! Byte-preserving file import and a bounded foreground GATT channel.
//! A successfully assembled object still requires normal protocol verification.

#![forbid(unsafe_code)]

use pact_crypto::{portable, secret::SecretBytes};
use pact_types::ErrorCategory::{self, MalformedInput};

/// The candidate limit of a complete capsule matches the animated QR limit.
/// The capsule of the largest signed payload without evidence fits.
pub const FILE_LIMIT: usize = 68 * 1024;
const MAX_SEALED: usize = FILE_LIMIT + 40;
const HEADER: usize = 8;
const AAD: &[u8] = b"Pact/Trial/BLE/1";

/// Validates exactly one canonical capsule without choosing a local route.
///
/// # Errors
/// Rejects invalid framing, lengths and trailing bytes.
pub fn capsule(file: &[u8]) -> Result<(), ErrorCategory> {
    if file.len() > FILE_LIMIT {
        return Err(MalformedInput);
    }
    pact_codec::Capsule::read(file).map(drop)
}

/// Binds the bytes to the fresh secret exchanged by QR.
///
/// # Errors
/// Rejects an empty or oversized file and encryption failure.
pub fn seal(key: &SecretBytes, file: &[u8]) -> Result<Vec<u8>, ErrorCategory> {
    if !(1..=FILE_LIMIT).contains(&file.len()) {
        return Err(MalformedInput);
    }
    let (nonce, data) = portable::seal(key, |_| Ok(AAD.to_vec()), file)?;
    Ok([nonce.as_slice(), &data].concat())
}

/// Verifies the radio session before any file is parsed.
///
/// # Errors
/// Refuses invalid lengths, altered bytes and a different QR session.
pub fn open(key: &SecretBytes, sealed: &[u8]) -> Result<Vec<u8>, ErrorCategory> {
    if !(41..=MAX_SEALED).contains(&sealed.len()) {
        return Err(MalformedInput);
    }
    let (nonce, body) = sealed.split_first_chunk().ok_or(MalformedInput)?;
    let mut file = portable::open(key, nonce, AAD, body)?;
    Ok(std::mem::take(&mut *file))
}

/// Encodes a single GATT value within the negotiated value length.
///
/// # Errors
/// Rejects out-of-range cursors, lengths and insufficient space for data.
pub fn frame(sealed: &[u8], offset: u32, limit: u32) -> Result<Vec<u8>, ErrorCategory> {
    let start = usize::try_from(offset).map_err(|_| MalformedInput)?;
    let limit = usize::try_from(limit).map_err(|_| MalformedInput)?.min(188);
    if !(41..=MAX_SEALED).contains(&sealed.len()) || start >= sealed.len() || limit <= HEADER {
        return Err(MalformedInput);
    }
    let total = u32::try_from(sealed.len()).map_err(|_| MalformedInput)?;
    let end = start
        .saturating_add(limit.saturating_sub(HEADER))
        .min(sealed.len());
    Ok([
        offset.to_be_bytes().as_slice(),
        &total.to_be_bytes(),
        sealed.get(start..end).ok_or(MalformedInput)?,
    ]
    .concat())
}

/// Appends a contiguous value and returns the fixed total length.
///
/// # Errors
/// Rejects gaps, duplicates, length changes and excess bytes without modifying the buffer.
pub fn append(partial: &mut Vec<u8>, value: &[u8], total: u32) -> Result<u32, ErrorCategory> {
    if !(9..=188).contains(&value.len()) {
        return Err(MalformedInput);
    }
    let (cursor, rest) = value.split_first_chunk().ok_or(MalformedInput)?;
    let (size, chunk) = rest.split_first_chunk().ok_or(MalformedInput)?;
    let announced = u32::from_be_bytes(*size);
    let length = usize::try_from(announced).map_err(|_| MalformedInput)?;
    if !(41..=MAX_SEALED).contains(&length)
        || (partial.is_empty() && total != 0)
        || (!partial.is_empty() && total != announced)
        || usize::try_from(u32::from_be_bytes(*cursor)).ok() != Some(partial.len())
        || partial.len().saturating_add(chunk.len()) > length
    {
        return Err(MalformedInput);
    }
    partial.extend_from_slice(chunk);
    Ok(announced)
}

#[cfg(test)]
mod tests;
