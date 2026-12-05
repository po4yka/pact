// SPDX-License-Identifier: MPL-2.0

use hpke::{
    Deserializable, Kem, OpModeR, OpModeS, Serializable, aead::AesGcm256, kdf::HkdfSha256,
    kem::XWing,
};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::{SystemEntropy, digest};
use pact_protocol::{SignedRequest, binding::Route, response::Payload};
use zeroize::Zeroizing;

use crate::api::{ExchangeError::Rejected, Result, Signatures};

pub(crate) type Private = <XWing as Kem>::PrivateKey;
pub(crate) type Public = <XWing as Kem>::PublicKey;
type Enc = <XWing as Kem>::EncappedKey;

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

pub(crate) fn open(key: &Private, route: &Route, bytes: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
    if bytes.len() > 262_144 || route.capsule.profile != 2 {
        return Err(Rejected);
    }
    let mut r = Reader::new(bytes);
    r.map(3)?;
    r.require(0)?;
    r.map(4)?;
    for field in [0, 1, 1, 2, 2] {
        r.require(field)?;
    }
    let id = r.fixed()?;
    r.require(3)?;
    if &r.fixed::<32>()? != route.capsule.reference.as_bytes() {
        return Err(Rejected);
    }
    r.require(1)?;
    let enc = r.bytes(1120)?;
    r.require(2)?;
    let ct = r.bytes(SignedRequest::MAX_PAYLOAD_LEN + 2 + 16)?;
    r.finish()?;
    let mut aad = Writer::default();
    header(&mut aad, route, &id)?;
    decrypt(key, &info(route)?, &aad.finish(), enc, ct)
}

pub(crate) fn signed(
    message: &[u8],
    signatures: &Signatures,
    proof: Option<&[u8]>,
) -> Result<Vec<u8>> {
    let signature = p256::ecdsa::Signature::from_der(&signatures.classic).map_err(|_| Rejected)?;
    let mut w = Writer::default();
    w.array(2)?;
    w.uint(0)?;
    w.map(if proof.is_some() { 4 } else { 3 })?;
    w.uint(0)?;
    w.bytes(message)?;
    w.uint(1)?;
    w.bytes(&signature.normalize_s().to_bytes())?;
    w.uint(2)?;
    w.bytes(&signatures.quantum)?;
    if let Some(proof) = proof {
        w.uint(3)?;
        w.bytes(proof)?;
    }
    Ok(w.finish())
}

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
