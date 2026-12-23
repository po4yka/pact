// SPDX-License-Identifier: MPL-2.0

//! The capsule of the trial path: HPKE with X-Wing, HKDF-SHA-256, and
//! AES-256-GCM. This is a candidate of ADR-038.

use hpke::rand_core::{TryCryptoRng, TryRng};
use hpke::{
    Deserializable, Kem, OpModeR, OpModeS, Serializable, aead::AesGcm256, kdf::HkdfSha256,
    kem::XWing,
};
use pact_codec::{Reader, Writer};
use pact_crypto::{
    provider::EntropyProvider,
    vault::{SystemEntropy, digest},
};
use pact_protocol::{
    SignedRequest,
    binding::{CapsuleBinding, Route},
    response::Payload,
};
use std::convert::Infallible;
use zeroize::Zeroizing;

use crate::error::{Result, TrialError::Rejected};

pub(crate) type Private = <XWing as Kem>::PrivateKey;
pub(crate) type Public = <XWing as Kem>::PublicKey;
type Enc = <XWing as Kem>::EncappedKey;

/// The number of random bytes that one encapsulation can use.
const POOL: usize = 512;

/// A random source that holds bytes of the entropy provider. It never
/// panics: when the bytes end, it gives zeros and sets a flag, and the caller
/// rejects the operation.
struct Pool {
    bytes: Zeroizing<Vec<u8>>,
    used: usize,
    exhausted: bool,
}

impl Pool {
    fn new() -> Result<Self> {
        let mut bytes = Zeroizing::new(vec![0; POOL]);
        SystemEntropy.fill(&mut bytes)?;
        Ok(Self {
            bytes,
            used: 0,
            exhausted: false,
        })
    }
}

impl TryRng for Pool {
    type Error = Infallible;

    fn try_next_u32(&mut self) -> std::result::Result<u32, Infallible> {
        let mut word = [0; 4];
        self.try_fill_bytes(&mut word)?;
        Ok(u32::from_le_bytes(word))
    }

    fn try_next_u64(&mut self) -> std::result::Result<u64, Infallible> {
        let mut word = [0; 8];
        self.try_fill_bytes(&mut word)?;
        Ok(u64::from_le_bytes(word))
    }

    fn try_fill_bytes(&mut self, dst: &mut [u8]) -> std::result::Result<(), Infallible> {
        dst.fill(0);
        let end = self.used.saturating_add(dst.len());
        match self.bytes.get(self.used..end) {
            Some(source) => dst.copy_from_slice(source),
            None => self.exhausted = true,
        }
        self.used = end;
        Ok(())
    }
}

impl TryCryptoRng for Pool {}

/// Makes a new key pair for the receive side of the session. The seed comes
/// from the entropy provider.
pub(crate) fn generate() -> Result<Zeroizing<[u8; 32]>> {
    let mut seed = Zeroizing::new([0_u8; 32]);
    SystemEntropy.fill(seed.as_mut_slice())?;
    Ok(seed)
}

pub(crate) fn derive(seed: &[u8; 32]) -> (Private, Public) {
    XWing::derive_keypair(seed)
}

pub(crate) fn encrypt(
    key: &Public,
    info: &[u8],
    aad: &[u8],
    body: &[u8],
) -> Result<(Vec<u8>, Vec<u8>)> {
    let mut pool = Pool::new()?;
    let (enc, ct) = hpke::single_shot_seal_with_rng::<AesGcm256, HkdfSha256, XWing>(
        &OpModeS::Base,
        key,
        info,
        body,
        aad,
        &mut pool,
    )
    .map_err(|_| Rejected)?;
    if pool.exhausted {
        return Err(Rejected);
    }
    Ok((enc.to_bytes().to_vec(), ct))
}

pub(crate) fn decrypt(
    key: &Private,
    info: &[u8],
    aad: &[u8],
    enc: &[u8],
    ct: &[u8],
) -> Result<Zeroizing<Vec<u8>>> {
    let enc = Enc::from_bytes(enc).map_err(|_| Rejected)?;
    hpke::single_shot_open::<AesGcm256, HkdfSha256, XWing>(&OpModeR::Base, key, &enc, info, ct, aad)
        .map(Zeroizing::new)
        .map_err(|_| Rejected)
}

fn info(route: &Route) -> Result<[u8; 64]> {
    let mut w = Writer::default();
    w.array(4)?;
    w.text("Pact/Trial/HPKE/1")?;
    w.uint(2)?;
    w.bytes(route.bundle.as_bytes())?;
    w.uint(route.generation)?;
    Ok(digest(&w.finish()))
}

fn header(w: &mut Writer, route: &Route, id: &[u8; 32]) -> Result<()> {
    w.map(4)?;
    w.uint(0)?;
    w.uint(1)?;
    w.uint(1)?;
    w.uint(2)?;
    w.uint(2)?;
    w.bytes(id)?;
    w.uint(3)?;
    w.bytes(route.capsule.reference.as_bytes())?;
    Ok(())
}

/// Seals the content for the receiver of the route.
pub(crate) fn seal(key: &Public, route: &Route, content: &[u8]) -> Result<Vec<u8>> {
    let id = SystemEntropy::public_bytes()?;
    let mut aad = Writer::default();
    header(&mut aad, route, &id)?;
    let (enc, ct) = encrypt(key, &info(route)?, &aad.finish(), content)?;
    let mut w = Writer::default();
    w.map(3)?;
    w.uint(0)?;
    header(&mut w, route, &id)?;
    w.uint(1)?;
    w.bytes(&enc)?;
    w.uint(2)?;
    w.bytes(&ct)?;
    Ok(w.finish())
}

/// Opens a capsule that is addressed to the route.
pub(crate) fn open(
    key: &Private,
    route: &Route,
    bytes: &[u8],
) -> Result<(Zeroizing<Vec<u8>>, CapsuleBinding)> {
    let capsule = pact_codec::Capsule::read(bytes)?;
    if capsule.binding != route.capsule
        || capsule.ciphertext.len() > SignedRequest::MAX_PAYLOAD_LEN + 2 + 16
    {
        return Err(Rejected);
    }
    let clear = decrypt(
        key,
        &info(route)?,
        capsule.header,
        capsule.enc,
        capsule.ciphertext,
    )?;
    Ok((clear, capsule.binding))
}

/// Converts a DER ECDSA signature to the raw low-S form of the protocol.
pub(crate) fn raw_signature(der: &[u8]) -> Result<[u8; 64]> {
    let signature = p256::ecdsa::Signature::from_der(der).map_err(|_| Rejected)?;
    Ok(signature.normalize_s().to_bytes().into())
}

/// Encodes the signed content of a request or a reply.
pub(crate) fn signed(
    message: &[u8],
    classic: &[u8],
    quantum: &[u8],
    proof: Option<&[u8]>,
) -> Result<Vec<u8>> {
    let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
    w.array(2)?;
    w.uint(0)?;
    w.map(if proof.is_some() { 4 } else { 3 })?;
    w.uint(0)?;
    w.bytes(message)?;
    w.uint(1)?;
    w.bytes(classic)?;
    w.uint(2)?;
    w.bytes(quantum)?;
    if let Some(proof) = proof {
        w.uint(3)?;
        w.bytes(proof)?;
    }
    Ok(w.finish())
}

/// Reads the signed content of a request or a reply.
pub(crate) fn parse(bytes: &[u8]) -> Result<Payload<'_>> {
    if bytes.len() > SignedRequest::MAX_PAYLOAD_LEN + 2 {
        return Err(Rejected);
    }
    let mut r = Reader::new(bytes);
    r.array(2)?;
    r.require(0)?;
    let proof = bytes.get(2) == Some(&0xa4);
    r.map(if proof { 4 } else { 3 })?;
    r.require(0)?;
    let message = r.bytes(SignedRequest::MAX_LEN)?;
    r.require(1)?;
    let classic = r.bytes(64)?;
    r.require(2)?;
    let quantum = r.bytes(4627)?;
    let evidence = if proof {
        r.require(3)?;
        Some(r.bytes(4174)?)
    } else {
        None
    };
    r.finish()?;
    Ok(Payload {
        message,
        classic,
        quantum,
        evidence,
    })
}
