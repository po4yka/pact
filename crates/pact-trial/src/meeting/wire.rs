// SPDX-License-Identifier: MPL-2.0

//! The two kinds of pairing packet: the commitment with the items, and the
//! signed messages in capsules.

use super::items::provisional;
use crate::{
    capsule::{self, Private},
    error::{Result, TrialError::Rejected},
    identity::Card,
    journal::Secret,
};
use pact_codec::{Reader, Writer};
use pact_protocol::pairing::{Commitment, Offer, Package, Party, Role};
use pact_trust::{DeviceKeyBundle, IdentityPolicy, SigningKeys, TrustState};

const FORMAT_VERSION: u64 = 1;
/// The capsule of one pairing message: a signature of 4,691 bytes, a short
/// message and the header.
const MAX_CAPSULE: usize = 10_240;

/// Joins steps 1 and 2, or steps 3 and 4, in one scanned transfer.
pub(super) fn items(party: &Party, role: Role) -> Result<Vec<u8>> {
    let package = party.package()?;
    let mut w = Writer::default();
    w.array(7)?;
    w.uint(FORMAT_VERSION)?;
    w.bytes(&party.commitment(role)?.encode()?)?;
    w.bytes(&package.offer)?;
    w.bytes(&package.bundle)?;
    match &package.biometric {
        Some(keys) => w.bytes(keys)?,
        None => w.null()?,
    }
    w.bytes(&package.state)?;
    w.bytes(&package.policy)?;
    Ok(w.finish())
}

pub(super) fn read_items(packet: &[u8]) -> Result<(Commitment, Package)> {
    let mut r = Reader::new(packet);
    r.array(7)?;
    r.require(FORMAT_VERSION)?;
    let commitment = Commitment::decode(r.bytes(Commitment::MAX_LEN)?)?;
    let offer = r.bytes(Offer::MAX_LEN)?.to_vec();
    let bundle = r.bytes(DeviceKeyBundle::MAX_LEN)?.to_vec();
    let mut absent = r.clone();
    let biometric = if absent.null().is_ok() {
        r = absent;
        None
    } else {
        Some(r.bytes(SigningKeys::MAX_BIOMETRIC_LEN)?.to_vec())
    };
    let package = Package {
        offer,
        bundle,
        biometric,
        state: r.bytes(TrustState::MAX_LEN)?.to_vec(),
        policy: r.bytes(IdentityPolicy::MAX_LEN)?.to_vec(),
    };
    r.finish()?;
    Ok((commitment, package))
}

/// Seals each signed message in its own capsule.
pub(super) fn messages(
    sender: &Party,
    recipient: (&Card, &Party),
    signed: &[Secret],
) -> Result<Vec<u8>> {
    let route = provisional(sender, recipient.1);
    let mut w = Writer::default();
    w.array(2)?;
    w.uint(FORMAT_VERSION)?;
    w.array(u64::try_from(signed.len()).map_err(|_| Rejected)?)?;
    for content in signed {
        w.bytes(&capsule::seal(&recipient.0.encryption, &route, content)?)?;
    }
    Ok(w.finish())
}

/// Opens exactly `N` messages of the peer.
pub(super) fn read_messages<const N: usize>(
    key: &Private,
    sender: &Party,
    recipient: &Party,
    packet: &[u8],
) -> Result<[Secret; N]> {
    let route = provisional(sender, recipient);
    let mut r = Reader::new(packet);
    r.array(2)?;
    r.require(FORMAT_VERSION)?;
    r.array(u64::try_from(N).map_err(|_| Rejected)?)?;
    let mut opened = Vec::with_capacity(N);
    for _ in 0..N {
        opened.push(capsule::open(key, &route, r.bytes(MAX_CAPSULE)?)?.0);
    }
    r.finish()?;
    opened.try_into().map_err(|_| Rejected)
}
