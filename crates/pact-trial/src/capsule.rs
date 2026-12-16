// SPDX-License-Identifier: MPL-2.0

//! The capsule of the trial path: HPKE with X-Wing, HKDF-SHA-256, and
//! AES-256-GCM. This is a candidate of ADR-038.

use hpke::{
    Deserializable, Kem, OpModeR, OpModeS, Serializable, aead::AesGcm256, kdf::HkdfSha256,
    kem::XWing,
};
use pact_codec::Writer;
use pact_crypto::vault::{SystemEntropy, digest};
use pact_protocol::{SignedRequest, binding::Route};
use zeroize::Zeroizing;

use crate::error::{Result, TrialError::Rejected};

pub(crate) type Private = <XWing as Kem>::PrivateKey;
pub(crate) type Public = <XWing as Kem>::PublicKey;
type Enc = <XWing as Kem>::EncappedKey;

/// Makes a new key pair for the receive side of the session.
pub(crate) fn generate() -> (Private, Public) {
    XWing::gen_keypair()
}

pub(crate) fn encrypt(
    key: &Public,
    info: &[u8],
    aad: &[u8],
    body: &[u8],
) -> Result<(Vec<u8>, Vec<u8>)> {
    let (enc, ct) = hpke::single_shot_seal::<AesGcm256, HkdfSha256, XWing>(
        &OpModeS::Base,
        key,
        info,
        body,
        aad,
    )
    .map_err(|_| Rejected)?;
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
    w.text("Pact/HPKE/1")?;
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
pub(crate) fn open(key: &Private, route: &Route, bytes: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
    let capsule = pact_codec::Capsule::read(bytes)?;
    if capsule.binding != route.capsule
        || capsule.ciphertext.len() > SignedRequest::MAX_PAYLOAD_LEN + 2 + 16
    {
        return Err(Rejected);
    }
    decrypt(
        key,
        &info(route)?,
        capsule.header,
        capsule.enc,
        capsule.ciphertext,
    )
}
