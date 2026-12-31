// SPDX-License-Identifier: MPL-2.0

//! The rejection rules of the registry against stored contacts.

use pact_trust::{DeviceKeyBundle, SigningKeys, TrustState};
use pact_types::{
    DeviceId, ErrorCategory, KeyBundleHash, MemberReference, RelationshipId, RoutingReference,
    TrustStateHash,
};

use super::{Party, Path};

/// A device of a contact that completed a pairing with this device. Its values
/// stay stored, and stay rejected, after a revocation or a replacement.
#[derive(Clone, Debug)]
pub struct KnownDevice {
    /// The person.
    pub member: MemberReference,
    /// The device.
    pub device: DeviceId,
    /// The bundle hash of the device.
    pub bundle_hash: KeyBundleHash,
    /// The bundle core of the device.
    pub bundle: DeviceKeyBundle,
    /// The biometric keys that the relationship stores, or none (ADR-054).
    pub biometric: Option<SigningKeys>,
    /// The relationship.
    pub relationship: RelationshipId,
    /// The routes in both directions.
    pub routes: [RoutingReference; 2],
    /// The hash of the stored identity state of the person.
    pub state: TrustStateHash,
    /// Whether the device is paired and not revoked.
    pub active: bool,
}

/// What the user selected before the pairing.
#[derive(Clone, Copy, Debug)]
pub enum Action<'a> {
    /// The person is not a contact.
    NewContact,
    /// The device belongs to a stored person.
    AddDevice {
        /// The selected contact.
        member: MemberReference,
        /// The stored identity state of the contact.
        state: &'a TrustState,
    },
    /// The person replaces a stored contact.
    ReplaceContact {
        /// The selected contact.
        member: MemberReference,
    },
    /// A paired device gets a new relationship.
    ChangeRelationship {
        /// The selected contact.
        member: MemberReference,
        /// The selected device.
        device: DeviceId,
    },
}

impl Action<'_> {
    /// Refuses a peer that conflicts with a stored contact.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] if the action does not permit the
    /// person, the device, a key, a route, or a listed device of the peer.
    pub fn check(&self, peer: &Party, known: &[KnownDevice]) -> Result<(), ErrorCategory> {
        if !self.selects(peer, known) || known.iter().any(|k| self.conflicts(peer, k)) {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(())
    }

    /// Refuses a peer of a remote pairing. The rules of [`Self::check`] apply.
    /// A remote pairing also cannot replace a contact, cannot touch a contact
    /// with a pairing in person (`remote-pairing.md`), and cannot change the
    /// biometric key of a stored contact, because the messenger is usually
    /// behind the same passcode (ADR-054).
    ///
    /// `contact` is [`Path::Remote`] only if no phone of the selected person, also
    /// a revoked one, has a pairing in person. It has no meaning for a new
    /// contact.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] for such a peer.
    pub fn check_remote(
        &self,
        peer: &Party,
        known: &[KnownDevice],
        contact: Path,
    ) -> Result<(), ErrorCategory> {
        self.check(peer, known)?;
        let permitted = match self {
            Self::NewContact => true,
            Self::AddDevice { .. } => contact == Path::Remote && peer.biometric().is_none(),
            Self::ReplaceContact { .. } => false,
            Self::ChangeRelationship { device, .. } => {
                contact == Path::Remote
                    && known.iter().any(|k| {
                        k.active && k.device == *device && k.biometric.as_ref() == peer.biometric()
                    })
            }
        };
        if permitted {
            Ok(())
        } else {
            Err(ErrorCategory::InvalidEvidence)
        }
    }

    const fn subject(&self) -> Option<MemberReference> {
        match self {
            Self::NewContact => None,
            Self::AddDevice { member, .. }
            | Self::ReplaceContact { member }
            | Self::ChangeRelationship { member, .. } => Some(*member),
        }
    }

    fn selects(&self, peer: &Party, known: &[KnownDevice]) -> bool {
        let person = |member| known.iter().any(|k| k.member == member);
        match self {
            Self::NewContact => true,
            Self::AddDevice { member, state } => {
                person(*member) && peer.offer().member == *member && peer.state() == *state
            }
            Self::ReplaceContact { member } => person(*member),
            Self::ChangeRelationship { member, device } => known.iter().any(|k| {
                k.active
                    && k.device == *device
                    && k.member == *member
                    && peer.offer().member == *member
                    && peer.bundle().device == *device
                    && peer.offer().bundle == k.bundle_hash
                    && peer.head().state_hash == k.state
            }),
        }
    }

    fn conflicts(&self, peer: &Party, known: &KnownDevice) -> bool {
        let changes =
            matches!(self, Self::ChangeRelationship { device, .. } if *device == known.device);
        let same_person = self.subject() == Some(known.member);
        let listed = peer
            .state()
            .devices
            .iter()
            .any(|entry| entry.device == known.device || entry.bundle == known.bundle_hash);
        let repeats = peer.bundle().device == known.device
            || peer.offer().bundle == known.bundle_hash
            || peer.shares_key(&known.bundle, known.biometric.as_ref());
        known.routes.contains(&peer.offer().route)
            || (!changes && repeats)
            || (!same_person && (listed || peer.offer().member == known.member))
    }
}

/// The rule of `pairing.md` for the `relationship_id` in the type 13 of an
/// initiator: refuses a value that this device made or accepted before, also in
/// a pairing that failed or ended, or that a contact has. An exact copy of the
/// type 13 that the exchange accepted is a resend, and the caller does not
/// check it again.
///
/// # Errors
///
/// [`ErrorCategory::InvalidEvidence`] for such a relationship.
pub fn refuse_used_relationship(
    relationship: RelationshipId,
    used: &[RelationshipId],
    known: &[KnownDevice],
) -> Result<(), ErrorCategory> {
    if used.contains(&relationship) {
        return Err(ErrorCategory::InvalidEvidence);
    }
    refuse_known_relationship(relationship, known)
}

/// Refuses a relationship that a contact already has.
///
/// # Errors
///
/// [`ErrorCategory::InvalidEvidence`] if the relationship is stored.
pub fn refuse_known_relationship(
    relationship: RelationshipId,
    known: &[KnownDevice],
) -> Result<(), ErrorCategory> {
    if known.iter().any(|k| k.relationship == relationship) {
        return Err(ErrorCategory::InvalidEvidence);
    }
    Ok(())
}
