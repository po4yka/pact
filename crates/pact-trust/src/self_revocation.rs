// SPDX-License-Identifier: MPL-2.0

//! The self-revocation of `docs/ARCHITECTURE.md` §11.9 with the registry form of `protocol/schemas/trust.md`. It names no preceding state.

use pact_codec::Writer;
use pact_crypto::vault::digest;
use pact_types::{ErrorCategory, KeyBundleHash, KeyPurpose, TrustStateHash, TrustStateVersion};

use crate::signed::Endorsement;
use crate::{DeviceKeyBundle, Domain, Identity, Signed, endorsement_input};

/// Returns `revocation_hash` of one device bundle.
///
/// # Errors
///
/// [`ErrorCategory::InternalFailure`] if the encoder fails.
pub fn revocation_hash(domain: Domain, bundle: KeyBundleHash) -> Result<[u8; 64], ErrorCategory> {
    let mut w = Writer::default();
    w.array(2)?;
    w.text(domain.self_revocation)?;
    w.array(1)?;
    w.bytes(bundle.as_bytes())?;
    Ok(digest(&w.finish()))
}

/// The `ToBeSigned` of the self-revocation of `core` for its management keys. `head` is the identity state of the device when it signs.
///
/// # Errors
///
/// The errors of [`DeviceKeyBundle::hash`].
pub fn self_revocation_input(
    domain: Domain,
    core: &DeviceKeyBundle,
    head: (TrustStateVersion, TrustStateHash),
) -> Result<Vec<u8>, ErrorCategory> {
    let hash = revocation_hash(domain, core.hash(domain)?)?;
    endorsement_input(domain, core, head, &hash)
}

/// A self-revocation in its open form. Nothing in it is trusted before [`Self::verify`] with a core from the store of the receiver.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct SelfRevocation {
    signed: Signed,
    fields: Endorsement,
}

impl SelfRevocation {
    /// The largest size of the open form in bytes.
    pub const MAX_LEN: usize = 8 * 1024;

    /// Reads a signed object of type 4. The head is checked only for its form.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] for another signed object.
    pub fn new(domain: Domain, signed: Signed) -> Result<Self, ErrorCategory> {
        let fields = Endorsement::parse(domain, &signed.message)?;
        Ok(Self { signed, fields })
    }

    /// Decodes the open form: one signed payload without evidence.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the format.
    pub fn decode(domain: Domain, bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        Self::new(domain, Signed::decode(bytes)?)
    }

    /// Encodes the open form.
    ///
    /// # Errors
    ///
    /// The errors of [`Signed::encode`].
    pub fn encode(&self) -> Result<Vec<u8>, ErrorCategory> {
        self.signed.encode()
    }

    /// Whether the event names the management keys of `core`.
    #[must_use]
    pub fn names(&self, domain: Domain, core: &DeviceKeyBundle) -> bool {
        core.signing_hash(domain, KeyPurpose::DeviceManagementSigning)
            .is_ok_and(|hash| hash == self.fields.signing)
    }

    /// Verifies the event against a core from the store and returns the revoked bundle hash. The core never comes from the event.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::InvalidEvidence`] if the event does not revoke the bundle of `core`, if another device sends it, or if a signature is not valid.
    /// - The errors of [`DeviceKeyBundle::hash`].
    pub fn verify(
        &self,
        domain: Domain,
        core: &DeviceKeyBundle,
    ) -> Result<KeyBundleHash, ErrorCategory> {
        let head = (self.fields.version, self.fields.state);
        // The whole message must be the one of this core, also in its encoding.
        if self.signed.message != self_revocation_input(domain, core, head)? {
            return Err(ErrorCategory::InvalidEvidence);
        }
        self.signed.verify(&core.management)?;
        core.hash(domain)
    }
}

/// The self-revocations of bundles that the receiver does not know yet. They change no trust. The receiver has one list for all identities.
#[derive(Clone, Debug, Default)]
pub struct WaitingRevocations(Vec<SelfRevocation>);

impl WaitingRevocations {
    /// The largest number of entries.
    pub const MAX: usize = 16;

    /// Keeps an event that no identity of the receiver knows. An exact copy is not added again. Returns false if the list is full.
    #[must_use]
    pub fn keep(&mut self, revocation: SelfRevocation) -> bool {
        if self.0.contains(&revocation) {
            return true;
        }
        let free = self.0.len() < Self::MAX;
        if free {
            self.0.push(revocation);
        }
        free
    }

    /// The entries in the order of their arrival.
    #[must_use]
    pub fn entries(&self) -> &[SelfRevocation] {
        &self.0
    }

    /// Deletes the entry that the user selected.
    pub fn remove(&mut self, revocation: &SelfRevocation) {
        self.0.retain(|entry| entry != revocation);
    }

    /// Verifies and removes each entry whose bundle `identity` now stores. An entry that fails the verification is also removed, and has no effect.
    pub(crate) fn apply(&mut self, identity: &mut Identity) {
        self.0
            .retain(|entry| identity.revoke_self(entry) == Ok(false));
    }
}
