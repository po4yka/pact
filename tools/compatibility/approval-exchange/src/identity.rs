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
}

impl Card {
    pub fn make(keys: &PublicKeys, encryption: &Public) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(5)?;
        w.bytes(&SystemEntropy::public_bytes::<32>()?)?;
        w.bytes(&SystemEntropy::public_bytes::<32>()?)?;
        w.bytes(&keys.classic)?;
        w.bytes(&keys.quantum)?;
        w.bytes(&encryption.to_bytes())?;
        Ok(w.finish())
    }
    pub fn read(input: &[u8]) -> Result<Self> {
        if input.len() > 4096 {
            return Err(Rejected);
        }
        let mut r = Reader::new(input);
        r.array(5)?;
        let device = DeviceId::from_bytes(r.fixed()?);
        let nonce = r.fixed()?;
        let classic = r.bytes(65)?;
        let quantum = r.bytes(2592)?;
        let signing = CompositeVerifyingKey::new(
            P256PublicKey::from_bytes(classic)?,
            MlDsa87PublicKey::from_bytes(quantum)?,
        );
        let encryption = Public::from_bytes(r.bytes(1216)?).map_err(|_| Rejected)?;
        r.finish()?;
        Ok(Self {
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

    pub fn pin(&self, enrollment: &Enrollment, head: [u8; 64]) -> Result<Identity> {
        let public = enrollment.chain.first().map(Vec::as_slice);
        let confirmation = public.map(P256PublicKey::from_bytes).transpose()?;
        let mut w = Writer::default();
        w.array(2)?;
        w.text("Pact/DeviceKeyBundle/1")?;
        w.array(2)?;
        w.bytes(&self.hash)?;
        match public {
            Some(key) => w.bytes(key)?,
            None => w.null()?,
        }
        let bundle = KeyBundleHash::from_bytes(digest(&w.finish()));
        let mut w = Writer::default();
        w.array(4)?;
        w.text("Pact/SigningBundle/1")?;
        w.bytes(bundle.as_bytes())?;
        w.uint(2)?;
        w.array(5)?;
        w.uint(1)?;
        w.bytes(&self.keys.classic)?;
        w.bytes(&self.keys.quantum)?;
        w.uint(2)?;
        w.uint(1)?;
        let signer_hash = KeyBundleHash::from_bytes(digest(&w.finish()));
        Ok(Identity {
            endpoint: Endpoint {
                device: self.device,
                epoch: DeviceEpoch::new(1),
            },
            member: MemberReference::from_bytes(self.nonce),
            bundle,
            signer_hash,
            signer: PinnedSigningBundle::new(
                self.device,
                signer_hash,
                KeyPurpose::ApprovalSigning,
                self.signing.clone(),
            ),
            reference: enrollment.route,
            head: TrustHead {
                version: TrustStateVersion::new(1).ok_or(Rejected)?,
                state_hash: TrustStateHash::from_bytes(head),
            },
            confirmation,
        })
    }
}

pub(crate) struct Enrollment {
    pub route: RoutingReference,
    pub chain: Vec<Vec<u8>>,
    pub hash: Zeroizing<[u8; 64]>,
}

impl Enrollment {
    pub fn make(chain: &[Vec<u8>]) -> Result<Zeroizing<Vec<u8>>> {
        if chain.len() > 9 || chain.iter().any(|b| b.len() > 8192) {
            return Err(Rejected);
        }
        let mut w = Writer::default();
        w.array((chain.len() + 2).try_into().map_err(|_| Rejected)?)?;
        w.bytes(&SystemEntropy::public_bytes::<32>()?)?;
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
        let count = r.array_up_to(11)?.checked_sub(2).ok_or(Rejected)?;
        let route = RoutingReference::from_bytes(r.fixed()?);
        if count == 1 || count == 2 {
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
            chain,
            hash: Zeroizing::new(digest(input)),
        })
    }
}
