// SPDX-License-Identifier: MPL-2.0

//! Bounded deterministic CBOR for the encrypted local vault, the candidate
//! request payload (`protocol/schemas/approval-request.md`), and the candidate
//! signed object (`protocol/schemas/signed-object.md`).

#![forbid(unsafe_code)]

mod capsule;
pub use capsule::Capsule;

use minicbor::{Decoder, Encoder};
use pact_types::ErrorCategory;

#[derive(Default)]
struct Buffer {
    bytes: Vec<u8>,
    wipe: Option<fn(&mut [u8])>,
}

impl minicbor::encode::Write for Buffer {
    type Error = std::collections::TryReserveError;

    fn write_all(&mut self, data: &[u8]) -> Result<(), Self::Error> {
        let needed = self.bytes.len().saturating_add(data.len());
        if needed > self.bytes.capacity()
            && let Some(wipe) = self.wipe
        {
            let mut next = Vec::new();
            next.try_reserve_exact(needed.max(self.bytes.capacity().saturating_mul(2)).max(64))?;
            next.extend_from_slice(&self.bytes);
            wipe(&mut self.bytes);
            self.bytes = next;
        }
        self.bytes.extend_from_slice(data);
        Ok(())
    }
}

impl Drop for Buffer {
    fn drop(&mut self) {
        if let Some(wipe) = self.wipe {
            wipe(&mut self.bytes);
        }
    }
}

/// A canonical CBOR writer for the closed local schemas.
pub struct Writer(Encoder<Buffer>);

impl Default for Writer {
    fn default() -> Self {
        Self(Encoder::new(Buffer::default()))
    }
}

impl Writer {
    /// Wipes each replaced allocation and unfinished buffer. The caller must
    /// protect the vector returned by `finish`.
    #[must_use]
    pub fn with_cleanup(wipe: fn(&mut [u8])) -> Self {
        Self(Encoder::new(Buffer {
            bytes: Vec::new(),
            wipe: Some(wipe),
        }))
    }

    /// Number of encoded bytes before any fixed-size record padding.
    #[must_use]
    pub fn byte_count(&self) -> usize {
        self.0.writer().bytes.len()
    }

    /// Starts a map of a known length.
    ///
    /// # Errors
    ///
    /// Returns an internal error if the encoder rejects the value.
    pub fn map(&mut self, size: u64) -> Result<(), ErrorCategory> {
        self.0
            .map(size)
            .map(|_| ())
            .map_err(|_| ErrorCategory::InternalFailure)
    }
    /// Starts an array of a known length.
    ///
    /// # Errors
    ///
    /// Returns an internal error if the encoder rejects the value.
    pub fn array(&mut self, size: u64) -> Result<(), ErrorCategory> {
        self.0
            .array(size)
            .map(|_| ())
            .map_err(|_| ErrorCategory::InternalFailure)
    }
    /// Writes an unsigned integer in its shortest form.
    ///
    /// # Errors
    ///
    /// Returns an internal error if the encoder rejects the value.
    pub fn uint(&mut self, value: u64) -> Result<(), ErrorCategory> {
        self.0
            .u64(value)
            .map(|_| ())
            .map_err(|_| ErrorCategory::InternalFailure)
    }
    /// Writes a byte string.
    ///
    /// # Errors
    ///
    /// Returns an internal error if the encoder rejects the value.
    pub fn bytes(&mut self, value: &[u8]) -> Result<(), ErrorCategory> {
        self.0
            .bytes(value)
            .map(|_| ())
            .map_err(|_| ErrorCategory::InternalFailure)
    }
    /// Writes UTF-8 text.
    ///
    /// # Errors
    ///
    /// Returns an internal error if the encoder rejects the value.
    pub fn text(&mut self, value: &str) -> Result<(), ErrorCategory> {
        self.0
            .str(value)
            .map(|_| ())
            .map_err(|_| ErrorCategory::InternalFailure)
    }
    /// Writes the simple value null.
    ///
    /// # Errors
    ///
    /// Returns an internal error if the encoder rejects the value.
    pub fn null(&mut self) -> Result<(), ErrorCategory> {
        self.0
            .null()
            .map(|_| ())
            .map_err(|_| ErrorCategory::InternalFailure)
    }
    /// Takes the encoded bytes.
    #[must_use]
    pub fn finish(self) -> Vec<u8> {
        std::mem::take(&mut self.0.into_writer().bytes)
    }
}

/// A reader for a fixed-depth schema. It rejects nonminimal lengths before returning a field.
#[derive(Clone)]
pub struct Reader<'a>(Decoder<'a>);

impl<'a> Reader<'a> {
    /// Borrows an input after its enclosing storage limit has been checked.
    #[must_use]
    pub fn new(input: &'a [u8]) -> Self {
        Self(Decoder::new(input))
    }

    fn width(&self, start: usize, value: u64, payload: usize) -> Result<(), ErrorCategory> {
        let header = match value {
            0..=23 => 1,
            24..=255 => 2,
            256..=65_535 => 3,
            65_536..=4_294_967_295 => 5,
            _ => 9,
        };
        if self
            .0
            .position()
            .checked_sub(start)
            .and_then(|size| size.checked_sub(payload))
            == Some(header)
        {
            Ok(())
        } else {
            Err(ErrorCategory::MalformedInput)
        }
    }

    /// Requires the exact map length.
    ///
    /// # Errors
    ///
    /// Returns a malformed-input error if the next field violates the schema.
    pub fn map(&mut self, length: u64) -> Result<(), ErrorCategory> {
        let start = self.0.position();
        if self.0.map().map_err(|_| ErrorCategory::MalformedInput)? != Some(length) {
            return Err(ErrorCategory::MalformedInput);
        }
        self.width(start, length, 0)
    }
    /// Requires the exact array length.
    ///
    /// # Errors
    ///
    /// Returns a malformed-input error if the next field violates the schema.
    pub fn array(&mut self, length: u64) -> Result<(), ErrorCategory> {
        let start = self.0.position();
        if self.0.array().map_err(|_| ErrorCategory::MalformedInput)? != Some(length) {
            return Err(ErrorCategory::MalformedInput);
        }
        self.width(start, length, 0)
    }
    /// Reads the length of an array of 1 to `max` elements.
    ///
    /// # Errors
    ///
    /// Returns a malformed-input error for an indefinite length, a length of
    /// zero or over `max`, or a nonminimal length.
    pub fn array_up_to(&mut self, max: u64) -> Result<u64, ErrorCategory> {
        self.array_in(1..=max)
    }
    /// Reads a definite array with a bounded number of elements.
    ///
    /// # Errors
    ///
    /// Rejects nonminimal lengths and counts outside the range.
    pub fn array_in(
        &mut self,
        range: core::ops::RangeInclusive<u64>,
    ) -> Result<u64, ErrorCategory> {
        let start = self.0.position();
        let length = self
            .0
            .array()
            .map_err(|_| ErrorCategory::MalformedInput)?
            .ok_or(ErrorCategory::MalformedInput)?;
        if !range.contains(&length) {
            return Err(ErrorCategory::MalformedInput);
        }
        self.width(start, length, 0)?;
        Ok(length)
    }
    /// Reads a shortest-form unsigned integer.
    ///
    /// # Errors
    ///
    /// Returns a malformed-input error if the next field violates the schema.
    pub fn uint(&mut self) -> Result<u64, ErrorCategory> {
        let start = self.0.position();
        let n = self.0.u64().map_err(|_| ErrorCategory::MalformedInput)?;
        self.width(start, n, 0)?;
        Ok(n)
    }
    /// Requires an exact integer key or discriminant.
    ///
    /// # Errors
    ///
    /// Returns a malformed-input error if the next field violates the schema.
    pub fn require(&mut self, n: u64) -> Result<(), ErrorCategory> {
        if self.uint()? == n {
            Ok(())
        } else {
            Err(ErrorCategory::MalformedInput)
        }
    }
    /// Reads a fixed-size byte string without an intermediate allocation.
    ///
    /// # Errors
    ///
    /// Returns a malformed-input error if the next field violates the schema.
    pub fn fixed<const N: usize>(&mut self) -> Result<[u8; N], ErrorCategory> {
        let start = self.0.position();
        let b = self.0.bytes().map_err(|_| ErrorCategory::MalformedInput)?;
        let value = b.try_into().map_err(|_| ErrorCategory::MalformedInput)?;
        self.width(
            start,
            u64::try_from(N).map_err(|_| ErrorCategory::MalformedInput)?,
            N,
        )?;
        Ok(value)
    }
    /// Borrows a byte string of at most `max` bytes.
    ///
    /// # Errors
    ///
    /// Returns a malformed-input error if the next field violates the schema.
    pub fn bytes(&mut self, max: usize) -> Result<&'a [u8], ErrorCategory> {
        let start = self.0.position();
        let value = self.0.bytes().map_err(|_| ErrorCategory::MalformedInput)?;
        if value.len() > max {
            return Err(ErrorCategory::MalformedInput);
        }
        self.width(
            start,
            u64::try_from(value.len()).map_err(|_| ErrorCategory::MalformedInput)?,
            value.len(),
        )?;
        Ok(value)
    }
    /// Requires the simple value null.
    ///
    /// # Errors
    ///
    /// Returns a malformed-input error if the next field violates the schema.
    pub fn null(&mut self) -> Result<(), ErrorCategory> {
        self.0.null().map_err(|_| ErrorCategory::MalformedInput)
    }
    /// Borrows bounded UTF-8 text.
    ///
    /// # Errors
    ///
    /// Returns a malformed-input error if the next field violates the schema.
    pub fn text(&mut self, max: usize) -> Result<&'a str, ErrorCategory> {
        let start = self.0.position();
        let value = self.0.str().map_err(|_| ErrorCategory::MalformedInput)?;
        if value.len() > max {
            return Err(ErrorCategory::MalformedInput);
        }
        self.width(
            start,
            u64::try_from(value.len()).map_err(|_| ErrorCategory::MalformedInput)?,
            value.len(),
        )?;
        Ok(value)
    }
    /// Refuses trailing bytes.
    ///
    /// # Errors
    ///
    /// Returns a malformed-input error if the next field violates the schema.
    pub fn finish(self) -> Result<(), ErrorCategory> {
        if self.0.position() == self.0.input().len() {
            Ok(())
        } else {
            Err(ErrorCategory::MalformedInput)
        }
    }
}

#[cfg(test)]
mod tests;
