// SPDX-License-Identifier: MPL-2.0

use crate::Reader;
use pact_types::{CapsuleBinding, ErrorCategory, RoutingReference};

/// Bounded, untrusted fields of a Pact-Seal-2 packet.
/// The reference selects one local route. HPKE must authenticate the header.
pub struct Capsule<'a> {
    /// The profile and opaque reference. Neither establishes trust.
    pub binding: CapsuleBinding,
    /// The exact canonical header, for HPKE associated data.
    pub header: &'a [u8],
    /// X-Wing encapsulation.
    pub enc: &'a [u8],
    /// Encrypted content including the authentication tag.
    pub ciphertext: &'a [u8],
}

impl<'a> Capsule<'a> {
    /// Parses a complete capsule without allocating or opening a key.
    ///
    /// # Errors
    ///
    /// Rejects unsupported profiles, unknown fields, invalid lengths and noncanonical bytes.
    pub fn read(bytes: &'a [u8]) -> Result<Self, ErrorCategory> {
        const LIMIT: usize = 262_144;
        if bytes.len() > LIMIT {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut r = Reader::new(bytes);
        r.map(3)?;
        r.require(0)?;
        let start = r.0.position();
        r.map(4)?;
        for field in [0, 1, 1, 2, 2] {
            r.require(field)?;
        }
        r.fixed::<32>()?;
        r.require(3)?;
        let reference = RoutingReference::from_bytes(r.fixed()?);
        let header = bytes
            .get(start..r.0.position())
            .ok_or(ErrorCategory::MalformedInput)?;
        r.require(1)?;
        let enc = r.bytes(1120)?;
        r.require(2)?;
        let ciphertext = r.bytes(LIMIT)?;
        r.finish()?;
        if enc.len() != 1120 || ciphertext.len() < 16 {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(Self {
            binding: CapsuleBinding {
                profile: 2,
                reference,
            },
            header,
            enc,
            ciphertext,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::Writer;

    fn packet(enc_len: usize, tag_len: usize) -> Result<Vec<u8>, ErrorCategory> {
        let mut w = Writer::default();
        w.map(3)?;
        w.uint(0)?;
        w.map(4)?;
        for n in [0, 1, 1, 2, 2] {
            w.uint(n)?;
        }
        w.bytes(&[7; 32])?;
        w.uint(3)?;
        w.bytes(&[9; 32])?;
        w.uint(1)?;
        w.bytes(&vec![1; enc_len])?;
        w.uint(2)?;
        w.bytes(&vec![2; tag_len])?;
        Ok(w.finish())
    }

    #[test]
    fn rejects_invalid_lengths_and_noncanonical_or_trailing_fields() -> Result<(), ErrorCategory> {
        for (enc, tag) in [(1119, 16), (1121, 16), (1120, 15), (1120, 262_144)] {
            assert!(Capsule::read(&packet(enc, tag)?).is_err());
        }
        let mut good = packet(1120, 16)?;
        let capsule = Capsule::read(&good)?;
        assert_eq!(capsule.binding.reference.as_bytes(), &[9; 32]);
        assert_eq!(capsule.header, &good[2..77]);
        good.push(0);
        assert!(Capsule::read(&good).is_err());
        good.pop();
        good.insert(6, 0x18);
        assert!(Capsule::read(&good).is_err());
        Ok(())
    }
}
