// SPDX-License-Identifier: MPL-2.0

//! The commitment in the QR code, the offer, and the items that go with it.

use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_trust::{DeviceKeyBundle, Domain, IdentityPolicy, TrustState};
use pact_types::{ErrorCategory, KeyBundleHash, MemberReference, PairingId, RoutingReference};

use super::Role;
use crate::{CriticalText, TrustHead};

const FORMAT_VERSION: u64 = 1;
const OFFER_FIELDS: u64 = 7;

/// The content of the scanned QR code of one device (steps 1 and 3).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Commitment {
    /// The role of the device that shows the code.
    pub role: Role,
    /// The pairing.
    pub pairing: PairingId,
    /// The hash of the offer of that device.
    pub offer_hash: [u8; 64],
}

impl Commitment {
    /// The largest size of an encoded commitment in bytes.
    pub const MAX_LEN: usize = 128;

    /// Encodes the commitment.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn encode(&self) -> Result<Vec<u8>, ErrorCategory> {
        let mut w = Writer::default();
        w.array(4)?;
        w.uint(FORMAT_VERSION)?;
        w.uint(self.role.value())?;
        w.bytes(self.pairing.as_bytes())?;
        w.bytes(&self.offer_hash)?;
        Ok(w.finish())
    }

    /// Decodes a commitment. The bytes prove nothing alone: the user must scan
    /// the other phone directly.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry.
    pub fn decode(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut r = Reader::new(bytes);
        r.array(4)?;
        r.require(FORMAT_VERSION)?;
        let role = Role::from_value(r.uint()?)?;
        let pairing = PairingId::from_bytes(r.fixed()?);
        let offer_hash = r.fixed()?;
        r.finish()?;
        Ok(Self {
            role,
            pairing,
            offer_hash,
        })
    }
}

/// The offer of one device.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Offer {
    /// The pairing. The initiator makes it and the responder copies it.
    pub pairing: PairingId,
    /// A fresh value for each pairing.
    pub nonce: [u8; 32],
    /// The person. This value is a claim of the peer.
    pub member: MemberReference,
    /// The provisional route for capsules to this device.
    pub route: RoutingReference,
    /// The bundle hash of this device.
    pub bundle: KeyBundleHash,
    /// The name of this device, at most [`Self::MAX_NAME_LEN`] bytes.
    pub name: CriticalText,
}

impl Offer {
    /// The largest size of a device name in bytes.
    pub const MAX_NAME_LEN: usize = 64;
    /// The largest size of an encoded offer in bytes.
    pub const MAX_LEN: usize = 384;

    /// Encodes the offer with its label.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the name is too long.
    pub fn encode(&self, domain: Domain) -> Result<Vec<u8>, ErrorCategory> {
        if self.name.as_str().len() > Self::MAX_NAME_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut w = Writer::default();
        w.array(OFFER_FIELDS)?;
        w.text(domain.offer())?;
        w.bytes(self.pairing.as_bytes())?;
        w.bytes(&self.nonce)?;
        w.bytes(self.member.as_bytes())?;
        w.bytes(self.route.as_bytes())?;
        w.bytes(self.bundle.as_bytes())?;
        w.text(self.name.as_str())?;
        Ok(w.finish())
    }

    /// Decodes an offer. The bytes are not authenticated.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry.
    pub fn decode(domain: Domain, bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut r = Reader::new(bytes);
        r.array(OFFER_FIELDS)?;
        if r.text(domain.offer().len())? != domain.offer() {
            return Err(ErrorCategory::MalformedInput);
        }
        let offer = Self {
            pairing: PairingId::from_bytes(r.fixed()?),
            nonce: r.fixed()?,
            member: MemberReference::from_bytes(r.fixed()?),
            route: RoutingReference::from_bytes(r.fixed()?),
            bundle: KeyBundleHash::from_bytes(r.fixed()?),
            name: CriticalText::new(r.text(Self::MAX_NAME_LEN)?.to_owned())?,
        };
        r.finish()?;
        Ok(offer)
    }
}

/// The exact bytes of the four items of steps 2 and 4.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Package {
    /// The offer.
    pub offer: Vec<u8>,
    /// The bundle core.
    pub bundle: Vec<u8>,
    /// The identity state.
    pub state: Vec<u8>,
    /// The identity policy.
    pub policy: Vec<u8>,
}

/// One device of a pairing: its offer and the items that the offer binds.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Party {
    domain: Domain,
    pub(super) offer: Offer,
    bundle: DeviceKeyBundle,
    state: TrustState,
    policy: IdentityPolicy,
    head: TrustHead,
}

impl Party {
    /// Joins the four items and checks that they belong together.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::InvalidEvidence`] if the bundle does not have the
    ///   hash in the offer, if the state does not contain the policy hash, or
    ///   if the state does not list the device with its bundle and a
    ///   permission.
    /// - [`ErrorCategory::MalformedInput`] if the device ID of the bundle is
    ///   not the one that its keys give in `domain` (`key-bundle.md`).
    pub fn new(
        domain: Domain,
        offer: Offer,
        bundle: DeviceKeyBundle,
        state: TrustState,
        policy: IdentityPolicy,
    ) -> Result<Self, ErrorCategory> {
        offer.encode(domain)?;
        let listed = state
            .device(bundle.device)
            .is_some_and(|entry| entry.bundle == offer.bundle && entry.is_active());
        if bundle.hash(domain)? != offer.bundle || policy.hash(domain)? != state.policy || !listed {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let head = TrustHead {
            version: state.version,
            state_hash: state.hash(domain)?,
        };
        Ok(Self {
            domain,
            offer,
            bundle,
            state,
            policy,
            head,
        })
    }

    /// Accepts the items of the peer for a scanned commitment. The items stay
    /// unauthenticated until the signed messages are verified.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::InvalidEvidence`] if the offer does not have the
    ///   committed hash or pairing, and the errors of [`Self::new`].
    /// - [`ErrorCategory::MalformedInput`] if an item violates its registry.
    pub fn receive(
        domain: Domain,
        commitment: &Commitment,
        package: &Package,
    ) -> Result<Self, ErrorCategory> {
        if digest(&package.offer) != commitment.offer_hash {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let offer = Offer::decode(domain, &package.offer)?;
        if offer.pairing != commitment.pairing {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Self::new(
            domain,
            offer,
            DeviceKeyBundle::decode(&package.bundle)?,
            TrustState::decode(domain, &package.state)?,
            IdentityPolicy::decode(domain, &package.policy)?,
        )
    }

    /// The four items for the peer.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn package(&self) -> Result<Package, ErrorCategory> {
        Ok(Package {
            offer: self.offer.encode(self.domain)?,
            bundle: self.bundle.encode()?,
            state: self.state.encode(self.domain)?,
            policy: self.policy.encode(self.domain)?,
        })
    }

    /// The commitment for the QR code of this device.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn commitment(&self, role: Role) -> Result<Commitment, ErrorCategory> {
        Ok(Commitment {
            role,
            pairing: self.offer.pairing,
            offer_hash: digest(&self.offer.encode(self.domain)?),
        })
    }

    /// The label domain of the items.
    #[must_use]
    pub const fn domain(&self) -> Domain {
        self.domain
    }

    /// The offer.
    #[must_use]
    pub const fn offer(&self) -> &Offer {
        &self.offer
    }

    /// The bundle core.
    #[must_use]
    pub const fn bundle(&self) -> &DeviceKeyBundle {
        &self.bundle
    }

    /// The identity state.
    #[must_use]
    pub const fn state(&self) -> &TrustState {
        &self.state
    }

    /// The identity policy.
    #[must_use]
    pub const fn policy(&self) -> IdentityPolicy {
        self.policy
    }

    /// The trust head: the version and the hash of the identity state.
    #[must_use]
    pub const fn head(&self) -> TrustHead {
        self.head
    }

    /// Refuses a peer of another pairing and a peer that repeats a value of
    /// this device.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] for such a peer.
    pub fn refuse_repeated(&self, peer: &Self) -> Result<(), ErrorCategory> {
        let listed = self.state.devices.iter().any(|own| {
            peer.state
                .devices
                .iter()
                .any(|entry| entry.device == own.device || entry.bundle == own.bundle)
        });
        if self.domain != peer.domain
            || self.offer.pairing != peer.offer.pairing
            || self.offer.nonce == peer.offer.nonce
            || self.offer.member == peer.offer.member
            || self.offer.route == peer.offer.route
            || listed
            || self.bundle.shares_key(&peer.bundle)
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(())
    }
}
