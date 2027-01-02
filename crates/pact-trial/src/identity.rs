// SPDX-License-Identifier: MPL-2.0

//! The pinned cards and the enrollments of a pairing. This is a candidate of
//! ADR-038. The trial path has no attestation, so an enrollment has no
//! certificate chain and an identity has no confirmation key.

use crate::{
    capsule::Public,
    error::{Result, TrialError::Rejected},
    name::{self, MAX_DEVICE_NAME},
    native::TrialPublicKeys,
    pair::Identity,
};
use hpke::{Deserializable, Serializable};
use pact_codec::{Reader, Writer};
use pact_crypto::{
    signature::{CompositeVerifyingKey, MlDsa87PublicKey, P256PublicKey},
    vault::{SystemEntropy, digest},
};
use pact_protocol::{CriticalText, PinnedSigningBundle, TrustHead, binding::Endpoint};
use pact_trust::SigningKeys;
use pact_types::{
    DeviceEpoch, DeviceId, KeyBundleHash, KeyPurpose, MemberReference, RoutingReference,
    TrustStateHash, TrustStateVersion,
};
use zeroize::Zeroizing;

const MAX_CARD: usize = 8192;

/// The device ID that the signing keys give. The receive key is not in the hash,
/// because a key change keeps the device (`Card::successor`).
fn device_id(approval: &TrialPublicKeys, management: &TrialPublicKeys) -> Result<DeviceId> {
    let mut w = Writer::default();
    w.array(5)?;
    w.text("Pact/Trial/DeviceId/1")?;
    w.bytes(&management.classic)?;
    w.bytes(&management.quantum)?;
    w.bytes(&approval.classic)?;
    w.bytes(&approval.quantum)?;
    let hash = digest(&w.finish());
    Ok(DeviceId::from_bytes(*hash.first_chunk().ok_or(Rejected)?))
}

/// The card of a device: its keys, its receive key, and its device name. The
/// first offer carries it. The card hash covers the name, so both comparison
/// codes and the key of the introduction depend on it.
pub(crate) struct Card {
    pub(crate) device: DeviceId,
    pub(crate) name: CriticalText,
    pub(crate) nonce: [u8; 32],
    pub(crate) encryption: Public,
    pub(crate) hash: [u8; 64],
    pub(crate) bytes: Vec<u8>,
    signing: CompositeVerifyingKey,
    keys: TrialPublicKeys,
    pub(crate) management: TrialPublicKeys,
}

impl Card {
    pub(crate) fn make(
        keys: &TrialPublicKeys,
        management: &TrialPublicKeys,
        encryption: &Public,
        name: &CriticalText,
    ) -> Result<Vec<u8>> {
        Self::encode(
            &SystemEntropy::public_bytes::<32>()?,
            keys,
            management,
            encryption,
            name,
        )
    }

    pub(crate) fn successor(&self, encryption: &Public) -> Result<Self> {
        if *encryption == self.encryption {
            return Err(Rejected);
        }
        Self::read(&Self::encode(
            &self.nonce,
            &self.keys,
            &self.management,
            encryption,
            &self.name,
        )?)
    }

    pub(crate) fn encode(
        nonce: &[u8; 32],
        keys: &TrialPublicKeys,
        management: &TrialPublicKeys,
        encryption: &Public,
        name: &CriticalText,
    ) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(8)?;
        w.bytes(device_id(keys, management)?.as_bytes())?;
        w.bytes(nonce)?;
        w.bytes(&keys.classic)?;
        w.bytes(&keys.quantum)?;
        w.bytes(&encryption.to_bytes())?;
        w.bytes(&management.classic)?;
        w.bytes(&management.quantum)?;
        w.text(name.as_str())?;
        Ok(w.finish())
    }

    pub(crate) fn shares_signing_key(&self, peer: &Self) -> bool {
        [&self.keys, &self.management].iter().any(|a| {
            [&peer.keys, &peer.management]
                .iter()
                .any(|b| a.classic == b.classic || a.quantum == b.quantum)
        })
    }

    /// Reads a card. The device ID must be the one that the signing keys give,
    /// so a card with other keys cannot show the fingerprint of this device.
    pub(crate) fn read(input: &[u8]) -> Result<Self> {
        let card = Self::parse(input)?;
        if card.device != device_id(&card.keys, &card.management)? {
            return Err(Rejected);
        }
        Ok(card)
    }

    /// Reads a stored card of an earlier build, which has a random device ID,
    /// and gives it the ID of its keys. Do not use it for a card from a peer.
    pub(crate) fn upgrade(input: &[u8]) -> Result<Self> {
        let old = Self::parse(input)?;
        Self::read(&Self::encode(
            &old.nonce,
            &old.keys,
            &old.management,
            &old.encryption,
            &old.name,
        )?)
    }

    fn parse(input: &[u8]) -> Result<Self> {
        if input.len() > MAX_CARD {
            return Err(Rejected);
        }
        let mut r = Reader::new(input);
        r.array(8)?;
        let device = DeviceId::from_bytes(r.fixed()?);
        let nonce = r.fixed()?;
        let classic = r.bytes(65)?;
        let quantum = r.bytes(2592)?;
        let signing = CompositeVerifyingKey::new(
            P256PublicKey::from_bytes(classic)?,
            MlDsa87PublicKey::from_bytes(quantum)?,
        );
        let encryption = Public::from_bytes(r.bytes(1216)?).map_err(|_| Rejected)?;
        let management = TrialPublicKeys {
            classic: r.bytes(65)?.to_vec(),
            quantum: r.bytes(2592)?.to_vec(),
        };
        if classic == management.classic || quantum == management.quantum {
            return Err(Rejected);
        }
        P256PublicKey::from_bytes(&management.classic)?;
        MlDsa87PublicKey::from_bytes(&management.quantum)?;
        let name = name::check(r.text(MAX_DEVICE_NAME)?)?;
        r.finish()?;
        Ok(Self {
            bytes: input.to_vec(),
            management,
            name,
            device,
            nonce,
            encryption,
            signing,
            keys: TrialPublicKeys {
                classic: classic.to_vec(),
                quantum: quantum.to_vec(),
            },
            hash: digest(input),
        })
    }

    pub(crate) fn keys_match(&self, keys: &TrialPublicKeys, management: &TrialPublicKeys) -> bool {
        self.keys == *keys && self.management == *management
    }

    pub(crate) fn authority(&self) -> Result<pact_trust::DeviceAuthority> {
        let bundle = self.bundle()?;
        Ok(pact_trust::DeviceAuthority {
            signing: signing_hash(&self.management, bundle, 1)?,
            keys: CompositeVerifyingKey::new(
                P256PublicKey::from_bytes(&self.management.classic)?,
                MlDsa87PublicKey::from_bytes(&self.management.quantum)?,
            ),
        })
    }

    pub(crate) const fn approval_keys(&self) -> &TrialPublicKeys {
        &self.keys
    }

    /// The person. The registry of the pairing calls this value `member`.
    pub(crate) const fn member(&self) -> MemberReference {
        MemberReference::from_bytes(self.nonce)
    }

    pub(crate) fn approval_bundle_hash(&self) -> Result<KeyBundleHash> {
        signing_hash(&self.keys, self.bundle()?, 2)
    }

    pub(crate) const fn approval_verifier(&self) -> &CompositeVerifyingKey {
        &self.signing
    }

    pub(crate) fn bundle(&self) -> Result<KeyBundleHash> {
        let mut w = Writer::default();
        w.array(2)?;
        w.text("Pact/Trial/DeviceKeyBundle/1")?;
        w.array(2)?;
        w.bytes(&self.hash)?;
        w.null()?;
        Ok(KeyBundleHash::from_bytes(digest(&w.finish())))
    }

    pub(crate) fn pin(&self, enrollment: &Enrollment, head: [u8; 64]) -> Result<Identity> {
        let bundle = self.bundle()?;
        let signer_hash = signing_hash(&self.keys, bundle, 2)?;
        Ok(Identity {
            endpoint: Endpoint {
                device: self.device,
                epoch: DeviceEpoch::new(1),
            },
            member: self.member(),
            bundle,
            signer_hash,
            signer: PinnedSigningBundle::trial(
                self.device,
                signer_hash,
                KeyPurpose::ApprovalSigning,
                self.signing.clone(),
            ),
            generation: enrollment.generation,
            reference: enrollment.route,
            response: enrollment.response,
            head: TrustHead {
                version: TrustStateVersion::new(1).ok_or(Rejected)?,
                state_hash: TrustStateHash::from_bytes(head),
            },
        })
    }
}

/// The routing references that a device gives to its peer.
pub(crate) struct Enrollment {
    pub(crate) bytes: Zeroizing<Vec<u8>>,
    pub(crate) generation: u64,
    pub(crate) response: RoutingReference,
    pub(crate) route: RoutingReference,
    pub(crate) nonce: [u8; 32],
    pub(crate) hash: Zeroizing<[u8; 64]>,
}

impl Enrollment {
    pub(crate) fn make(generation: u64) -> Result<Zeroizing<Vec<u8>>> {
        Self::encode(
            RoutingReference::from_bytes(SystemEntropy::public_bytes()?),
            RoutingReference::from_bytes(SystemEntropy::public_bytes()?),
            generation,
            &SystemEntropy::public_bytes()?,
        )
    }

    pub(crate) fn encode(
        route: RoutingReference,
        response: RoutingReference,
        generation: u64,
        nonce: &[u8; 32],
    ) -> Result<Zeroizing<Vec<u8>>> {
        let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
        w.array(4)?;
        w.bytes(route.as_bytes())?;
        w.bytes(response.as_bytes())?;
        w.uint(generation)?;
        w.bytes(nonce)?;
        Ok(Zeroizing::new(w.finish()))
    }

    pub(crate) fn read(input: &[u8]) -> Result<Self> {
        let mut r = Reader::new(input);
        r.array(4)?;
        let route = RoutingReference::from_bytes(r.fixed()?);
        let response = RoutingReference::from_bytes(r.fixed()?);
        let generation = r.uint()?;
        if generation == 0 || route == response {
            return Err(Rejected);
        }
        let nonce = r.fixed()?;
        r.finish()?;
        Ok(Self {
            bytes: Zeroizing::new(input.to_vec()),
            nonce,
            route,
            response,
            generation,
            hash: Zeroizing::new(digest(input)),
        })
    }
}

fn signing_hash(
    keys: &TrialPublicKeys,
    bundle: KeyBundleHash,
    usage: u64,
) -> Result<KeyBundleHash> {
    let mut w = Writer::default();
    w.array(4)?;
    w.text("Pact/Trial/SigningBundle/1")?;
    w.bytes(bundle.as_bytes())?;
    w.uint(usage)?;
    w.array(5)?;
    w.uint(1)?;
    w.bytes(&keys.classic)?;
    w.bytes(&keys.quantum)?;
    w.uint(usage)?;
    w.uint(1)?;
    Ok(KeyBundleHash::from_bytes(digest(&w.finish())))
}

/// The content of one side of a remote pairing: its card, or with a biometric
/// key (ADR-054) the card and the key bundle. The transcript binds both.
pub(crate) fn side(card: &[u8], biometric: Option<&SigningKeys>) -> Result<Vec<u8>> {
    let Some(keys) = biometric else {
        return Ok(card.to_vec());
    };
    let mut w = Writer::default();
    w.array(2)?;
    w.bytes(card)?;
    w.bytes(&keys.encode_biometric()?)?;
    Ok(w.finish())
}

/// The card and the biometric key of [`side`]. A card is an array of 8 items.
pub(crate) fn read_side(content: &[u8]) -> Result<(&[u8], Option<SigningKeys>)> {
    let mut r = Reader::new(content);
    if r.array(2).is_err() {
        return Ok((content, None));
    }
    let card = r.bytes(8192)?;
    let keys = SigningKeys::decode_biometric(r.bytes(SigningKeys::MAX_BIOMETRIC_LEN)?)?;
    r.finish()?;
    Ok((card, Some(keys)))
}
