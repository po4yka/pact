// SPDX-License-Identifier: MPL-2.0

use pact_trust::SigningKeys;

use crate::{error::Result, identity::Card};

/// The biometric approval keys of one relationship (ADR-054). The pairing sets
/// them, and only the user changes `ignored` after it.
#[derive(Clone, Default)]
pub(crate) struct Biometric {
    /// The key of this phone, which the contact stored.
    pub(crate) own: Option<SigningKeys>,
    /// The key of the contact.
    pub(crate) peer: Option<SigningKeys>,
    /// The user does not expect the key of the contact any more.
    pub(crate) ignored: bool,
}

impl Biometric {
    pub(crate) const fn is_empty(&self) -> bool {
        self.own.is_none() && self.peer.is_none()
    }
}

/// Each signing key of one contact: of its card, and its biometric key.
pub(super) fn signing_keys(
    card: &Card,
    biometric: Option<&SigningKeys>,
) -> Result<Vec<SigningKeys>> {
    let core = crate::meeting::core(card)?;
    Ok([core.approval, core.management]
        .into_iter()
        .chain(biometric.cloned())
        .collect())
}
