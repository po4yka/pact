// SPDX-License-Identifier: MPL-2.0

use crate::{
    api::{ExchangeError::Rejected, PublicKeys, Result},
    capsule::Public,
    pair::Identity,
};
use hpke::{Deserializable, Serializable};
use pact_codec::{Reader, Writer};
use pact_crypto::{
    signature::{CompositeVerifyingKey, MlDsa87PublicKey, P256PublicKey},
    vault::{SystemEntropy, digest},
};
use pact_protocol::{PinnedSigningBundle, TrustHead, binding::Endpoint};
use pact_types::{
    DeviceEpoch, DeviceId, KeyBundleHash, KeyPurpose, MemberReference, RoutingReference,
    TrustStateHash, TrustStateVersion,
};
use zeroize::Zeroizing;

pub(crate) struct Card {
    pub device: DeviceId,
    pub nonce: [u8; 32],
    pub encryption: Public,
    pub hash: [u8; 64],
    signing: CompositeVerifyingKey,
    keys: PublicKeys,
    pub management: PublicKeys,
}

impl Card {
    pub fn make(
        keys: &PublicKeys,
        management: &PublicKeys,
        encryption: &Public,
    ) -> Result<Vec<u8>> {
        Self::encode(
            SystemEntropy::public_bytes()?,
            SystemEntropy::public_bytes()?,
            keys,
            management,
            encryption,
        )
    }

    pub(crate) fn matches_keys(&self, keys: &PublicKeys, management: &PublicKeys) -> bool {
        self.keys.classic == keys.classic
            && self.keys.quantum == keys.quantum
            && self.management.classic == management.classic
            && self.management.quantum == management.quantum
    }

    pub(crate) fn approval_verifier(&self) -> &CompositeVerifyingKey {
        &self.signing
    }

    pub(crate) fn approval_bundle_hash(&self) -> Result<KeyBundleHash> {
        signing_hash(&self.keys, self.bundle(None)?.0, 2)
    }

    pub fn shares_signing_key(&self, peer: &Self) -> bool {
        [&self.keys, &self.management].iter().any(|a| {
            [&peer.keys, &peer.management]
                .iter()
                .any(|b| a.classic == b.classic || a.quantum == b.quantum)
        })
    }

    pub fn successor(&self, public: &Public) -> Result<Self> {
        if self.encryption == *public {
            return Err(Rejected);
        }
        Self::read(&Self::encode(
            *self.device.as_bytes(),
            self.nonce,
            &self.keys,
            &self.management,
            public,
        )?)
    }

    fn encode(
        device: [u8; 32],
        nonce: [u8; 32],
        keys: &PublicKeys,
        management: &PublicKeys,
        encryption: &Public,
    ) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(7)?;
        w.bytes(&device)?;
        w.bytes(&nonce)?;
        w.bytes(&keys.classic)?;
        w.bytes(&keys.quantum)?;
        w.bytes(&encryption.to_bytes())?;
        w.bytes(&management.classic)?;
        w.bytes(&management.quantum)?;
        Ok(w.finish())
    }
    pub fn read(input: &[u8]) -> Result<Self> {
        if input.len() > 8192 {
            return Err(Rejected);
        }
        let mut r = Reader::new(input);
        r.array(7)?;
        let device = DeviceId::from_bytes(r.fixed()?);
        let nonce = r.fixed()?;
        let classic = r.bytes(65)?;
        let quantum = r.bytes(2592)?;
        let signing = CompositeVerifyingKey::new(
            P256PublicKey::from_bytes(classic)?,
            MlDsa87PublicKey::from_bytes(quantum)?,
        );
        let encryption = Public::from_bytes(r.bytes(1216)?).map_err(|_| Rejected)?;
        let management = PublicKeys {
            classic: r.bytes(65)?.to_vec(),
            quantum: r.bytes(2592)?.to_vec(),
        };
        if classic == management.classic || quantum == management.quantum {
            return Err(Rejected);
        }
        P256PublicKey::from_bytes(&management.classic)?;
        MlDsa87PublicKey::from_bytes(&management.quantum)?;
        r.finish()?;
        Ok(Self {
            management,
            device,
            nonce,
            encryption,
            signing,
            keys: PublicKeys {
                classic: classic.to_vec(),
                quantum: quantum.to_vec(),
            },
            hash: digest(input),
        })
    }

    pub fn bundle(&self, public: Option<&[u8]>) -> Result<(KeyBundleHash, KeyBundleHash)> {
        let mut w = Writer::default();
        w.array(2)?;
        w.text("Pact/Trial/DeviceKeyBundle/1")?;
        w.array(2)?;
        w.bytes(&self.hash)?;
        match public {
            Some(key) => w.bytes(key)?,
            None => w.null()?,
        }
        let bundle = KeyBundleHash::from_bytes(digest(&w.finish()));
        Ok((bundle, signing_hash(&self.management, bundle, 1)?))
    }

    pub fn pin(&self, enrollment: &Enrollment, head: [u8; 64]) -> Result<Identity> {
        let public = enrollment.chain.first().map(Vec::as_slice);
        let confirmation = public.map(P256PublicKey::from_bytes).transpose()?;
        let (bundle, management_hash) = self.bundle(public)?;
        let signer_hash = signing_hash(&self.keys, bundle, 2)?;
        Ok(Identity {
            endpoint: Endpoint {
                device: self.device,
                epoch: DeviceEpoch::new(1),
            },
            member: MemberReference::from_bytes(self.nonce),
            bundle,
            signer_hash,
            signer: PinnedSigningBundle::trial(
                self.device,
                signer_hash,
                KeyPurpose::ApprovalSigning,
                self.signing.clone(),
            ),
            management_hash,
            generation: enrollment.generation,
            reference: enrollment.route,
            response: enrollment.response,
            head: TrustHead {
                version: TrustStateVersion::new(1).ok_or(Rejected)?,
                state_hash: TrustStateHash::from_bytes(head),
            },
            confirmation,
        })
    }
}

pub(crate) struct Enrollment {
    pub generation: u64,
    pub response: RoutingReference,
    pub route: RoutingReference,
    pub chain: Vec<Vec<u8>>,
    pub hash: Zeroizing<[u8; 64]>,
}

impl Enrollment {
    pub fn make(chain: &[Vec<u8>], generation: u64) -> Result<Zeroizing<Vec<u8>>> {
        if chain.len() > 9 || chain.iter().any(|b| b.len() > 8192) {
            return Err(Rejected);
        }
        let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
        w.array((chain.len() + 4).try_into().map_err(|_| Rejected)?)?;
        w.bytes(&SystemEntropy::public_bytes::<32>()?)?;
        w.bytes(&SystemEntropy::public_bytes::<32>()?)?;
        w.uint(generation)?;
        for cert in chain {
            w.bytes(cert)?;
        }
        use pact_crypto::provider::EntropyProvider;
        let mut secret = Zeroizing::new([0_u8; 32]);
        SystemEntropy.fill(secret.as_mut())?;
        w.bytes(secret.as_ref())?;
        Ok(Zeroizing::new(w.finish()))
    }

    pub fn read(input: &[u8]) -> Result<Self> {
        let mut r = Reader::new(input);
        let count = r.array_up_to(13)?.checked_sub(4).ok_or(Rejected)?;
        let route = RoutingReference::from_bytes(r.fixed()?);
        let response = RoutingReference::from_bytes(r.fixed()?);
        let generation = r.uint()?;
        if count == 1 || count == 2 || generation == 0 || route == response {
            return Err(Rejected);
        }
        let mut chain = Vec::new();
        for _ in 0..count {
            chain.push(r.bytes(8192)?.to_vec());
        }
        if let Some(key) = chain.first() {
            P256PublicKey::from_bytes(key)?;
        }
        if r.bytes(32)?.len() != 32 {
            return Err(Rejected);
        }
        r.finish()?;
        Ok(Self {
            route,
            response,
            generation,
            chain,
            hash: Zeroizing::new(digest(input)),
        })
    }
}

fn signing_hash(keys: &PublicKeys, bundle: KeyBundleHash, usage: u64) -> Result<KeyBundleHash> {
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
