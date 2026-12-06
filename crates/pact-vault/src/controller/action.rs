// SPDX-License-Identifier: MPL-2.0

use super::{PayloadHash, Result, digest};

#[derive(Clone, Copy)]
pub(super) enum Action<'a> {
    Create,
    Unlock,
    Rotate,
    VerifySeed,
    Label(&'a str),
}

impl Action<'_> {
    pub(super) fn payload_hash(self) -> Result<PayloadHash> {
        let mut encoded = pact_codec::Writer::default();
        let (name, argument) = match self {
            Self::Create => ("create", ""),
            Self::Unlock => ("unlock", ""),
            Self::Rotate => ("rotate", ""),
            Self::VerifySeed => ("verify-seed", ""),
            Self::Label(label) => ("set-label", label),
        };
        encoded.array(2)?;
        encoded.text(name)?;
        encoded.text(argument)?;
        Ok(PayloadHash::from_bytes(digest(&zeroize::Zeroizing::new(
            encoded.finish(),
        ))))
    }
}
