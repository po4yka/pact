// SPDX-License-Identifier: MPL-2.0

//! The bytes of the records.

use pact_codec::{Reader, Writer};
use pact_types::{DeviceId, ErrorCategory, MemberReference};

use super::{DOMAIN, Pin, Result};
use crate::{DeviceKeyBundle, IdentityPolicy, SelfRevocation, TrustState};

pub(super) const PIN: u64 = 1;
pub(super) const EVENT: u64 = 2;
pub(super) const REVOCATION: u64 = 3;
pub(super) const DELETION: u64 = 4;
pub(super) const BEHIND: u64 = 5;

pub(super) fn optional<'a, T>(
    r: &mut Reader<'a>,
    read: impl FnOnce(&mut Reader<'a>) -> Result<T>,
) -> Result<Option<T>> {
    let mut absent = r.clone();
    if absent.null().is_ok() {
        *r = absent;
        return Ok(None);
    }
    read(r).map(Some)
}

pub(super) fn write_pin(pin: &Pin) -> Result<Vec<u8>> {
    let mut w = Writer::default();
    w.array(6)?;
    w.uint(PIN)?;
    match pin.own {
        Some(device) => w.bytes(device.as_bytes())?,
        None => w.null()?,
    }
    w.bytes(pin.member.as_bytes())?;
    w.bytes(&pin.policy.encode(DOMAIN)?)?;
    w.bytes(&pin.state.encode(DOMAIN)?)?;
    w.array(u64::try_from(pin.cores.len()).map_err(|_| ErrorCategory::MalformedInput)?)?;
    for core in &pin.cores {
        w.bytes(&core.encode()?)?;
    }
    Ok(w.finish())
}

pub(super) fn read_pin(mut r: Reader<'_>) -> Result<Pin> {
    let own = optional(&mut r, Reader::fixed)?.map(DeviceId::from_bytes);
    let member = MemberReference::from_bytes(r.fixed()?);
    let policy = IdentityPolicy::decode(DOMAIN, r.bytes(IdentityPolicy::MAX_LEN)?)?;
    let state = TrustState::decode(DOMAIN, r.bytes(TrustState::MAX_LEN)?)?;
    let mut cores = Vec::new();
    for _ in 0..r.array_in(0..=TrustState::MAX_DEVICES)? {
        cores.push(DeviceKeyBundle::decode(r.bytes(DeviceKeyBundle::MAX_LEN)?)?);
    }
    r.finish()?;
    Ok(Pin {
        own,
        member,
        policy,
        state,
        cores,
    })
}

pub(super) fn write_event(envelope: &[u8], admitted: Option<&DeviceKeyBundle>) -> Result<Vec<u8>> {
    let mut w = Writer::default();
    w.array(3)?;
    w.uint(EVENT)?;
    w.bytes(envelope)?;
    match admitted {
        Some(core) => w.bytes(&core.encode()?)?,
        None => w.null()?,
    }
    Ok(w.finish())
}

pub(super) fn write_revocation(kind: u64, revocation: &SelfRevocation) -> Result<Vec<u8>> {
    let mut w = Writer::default();
    w.array(2)?;
    w.uint(kind)?;
    w.bytes(&revocation.encode()?)?;
    Ok(w.finish())
}

pub(super) fn write_behind(member: MemberReference) -> Result<Vec<u8>> {
    let mut w = Writer::default();
    w.array(2)?;
    w.uint(BEHIND)?;
    w.bytes(member.as_bytes())?;
    Ok(w.finish())
}
