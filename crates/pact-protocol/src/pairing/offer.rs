// SPDX-License-Identifier: MPL-2.0

//! The commitment in the QR code, the offer, and the items that go with it.

use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_trust::{DeviceKeyBundle, Domain, IdentityPolicy, SigningKeys, TrustState};
use pact_types::{ErrorCategory, KeyBundleHash, MemberReference, PairingId, RoutingReference};

use super::{Path, Role};
use crate::{CriticalText, TrustHead};

const FORMAT_VERSION: u64 = 1;
const OFFER_FIELDS: u64 = 8;

/// The commitment of one device to its offer (steps 1 and 3): in person the
/// content of the scanned QR code, and on the remote path the content of the
/// text.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Commitment {
    /// The role of the device that made the commitment.
    pub role: Role,
    /// The pairing.
    pub pairing: PairingId,
    /// The hash of the offer of that device.
    pub offer_hash: [u8; 64],
}

impl Commitment {
    /// The largest size of an encoded commitment in bytes.
    pub const MAX_LEN: usize = 128;

    /// Encodes the commitment for the QR code of the pairing in person.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn encode(&self) -> Result<Vec<u8>, ErrorCategory> {
        self.encode_on(Path::InPerson)
    }

    pub(super) fn encode_on(&self, path: Path) -> Result<Vec<u8>, ErrorCategory> {
        let mut w = Writer::default();
        w.array(4)?;
        w.uint(FORMAT_VERSION)?;
        w.uint(path.code(self.role))?;
        w.bytes(self.pairing.as_bytes())?;
        w.bytes(&self.offer_hash)?;
        Ok(w.finish())
    }

    /// Decodes a commitment of the pairing in person. The bytes prove nothing
    /// alone: the user must scan the other phone directly.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry or
    /// have the code of another path.
    pub fn decode(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        Self::decode_on(Path::InPerson, bytes)
    }

    pub(super) fn decode_on(path: Path, bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut r = Reader::new(bytes);
        r.array(4)?;
        r.require(FORMAT_VERSION)?;
        let code = r.uint()?;
        let role = [Role::Initiator, Role::Responder]
            .into_iter()
            .find(|role| path.code(*role) == code)
            .ok_or(ErrorCategory::MalformedInput)?;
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
    /// The hash of the biometric bundle of this device for this relationship,
    /// or none (ADR-054).
    pub biometric: Option<KeyBundleHash>,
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
        write_optional_hash(&mut w, self.biometric)?;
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
            biometric: optional(&mut r, |r| Ok(KeyBundleHash::from_bytes(r.fixed()?)))?,
        };
        r.finish()?;
        Ok(offer)
    }
}

pub(super) fn write_optional_hash(
    w: &mut Writer,
    hash: Option<KeyBundleHash>,
) -> Result<(), ErrorCategory> {
    match hash {
        Some(hash) => w.bytes(hash.as_bytes()),
        None => w.null(),
    }
}

/// Reads null, or one value with `read`.
pub(super) fn optional<'a, T>(
    r: &mut Reader<'a>,
    read: impl FnOnce(&mut Reader<'a>) -> Result<T, ErrorCategory>,
) -> Result<Option<T>, ErrorCategory> {
    let mut absent = r.clone();
    if absent.null().is_ok() {
        *r = absent;
        return Ok(None);
    }
    read(r).map(Some)
}

/// The exact bytes of the items of steps 2 and 4.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Package {
    /// The offer.
    pub offer: Vec<u8>,
    /// The bundle core.
    pub bundle: Vec<u8>,
    /// The biometric bundle, or none (ADR-054).
    pub biometric: Option<Vec<u8>>,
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
    biometric: Option<SigningKeys>,
    state: TrustState,
    policy: IdentityPolicy,
    head: TrustHead,
}

impl Party {
    /// Joins the items and checks that they belong together.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::InvalidEvidence`] if the bundle or the biometric keys
    ///   do not have the hash in the offer, if the state does not contain the policy hash, or
    ///   if the state does not list the device with its bundle and a
    ///   permission.
    /// - [`ErrorCategory::MalformedInput`] if the device ID of the bundle is
    ///   not the one that its keys give in `domain` (`key-bundle.md`), or if a
    ///   biometric key also has another purpose.
    pub fn new(
        domain: Domain,
        offer: Offer,
        bundle: DeviceKeyBundle,
        biometric: Option<SigningKeys>,
        state: TrustState,
        policy: IdentityPolicy,
    ) -> Result<Self, ErrorCategory> {
        offer.encode(domain)?;
        let listed = state
            .device(bundle.device)
            .is_some_and(|entry| entry.bundle == offer.bundle && entry.is_active());
        let biometric_hash = biometric
            .as_ref()
            .map(|keys| bundle.biometric_hash(domain, keys))
            .transpose()?;
        if bundle.hash(domain)? != offer.bundle
            || biometric_hash != offer.biometric
            || policy.hash(domain)? != state.policy
            || !listed
        {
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
            biometric,
            state,
            policy,
            head,
        })
    }

    /// Accepts the items of the peer for its commitment. The items stay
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
            package
                .biometric
                .as_deref()
                .map(SigningKeys::decode_biometric)
                .transpose()?,
            TrustState::decode(domain, &package.state)?,
            IdentityPolicy::decode(domain, &package.policy)?,
        )
    }

    /// The items for the peer.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn package(&self) -> Result<Package, ErrorCategory> {
        Ok(Package {
            offer: self.offer.encode(self.domain)?,
            bundle: self.bundle.encode()?,
            biometric: self
                .biometric
                .as_ref()
                .map(SigningKeys::encode_biometric)
                .transpose()?,
            state: self.state.encode(self.domain)?,
            policy: self.policy.encode(self.domain)?,
        })
    }

    /// The commitment of this device, for its QR code or its text.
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

    /// The biometric keys of this device for this relationship.
    #[must_use]
    pub const fn biometric(&self) -> Option<&SigningKeys> {
        self.biometric.as_ref()
    }

    /// Whether one public key of this device is also a key of `bundle` or one
    /// of `biometric`, for any purpose.
    pub(super) fn shares_key(
        &self,
        bundle: &DeviceKeyBundle,
        biometric: Option<&SigningKeys>,
    ) -> bool {
        self.bundle.shares_key(bundle)
            || biometric.is_some_and(|keys| self.bundle.contains(keys))
            || self.biometric().is_some_and(|own| {
                bundle.contains(own) || biometric.is_some_and(|keys| own.shares(keys))
            })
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
            || self.shares_key(&peer.bundle, peer.biometric())
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(())
    }
}
