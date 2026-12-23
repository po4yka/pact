// SPDX-License-Identifier: MPL-2.0

//! One primary and one independently pinned secondary. A signature never
//! appoints its own authority. The accepted link supplies the policy.

use super::{Link, Permission, Rejected, Result};
use crate::{capsule, devices::Authorization, identity::Card, journal::Journal};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::{SystemEntropy, digest};
use pact_types::DeviceId;

pub(super) const MAX_VERSION: u64 = 66;
pub(super) const MAX_PACKET: usize = 8192;
type Hash = [u8; 64];

pub(super) struct Policy {
    pub primary: Card,
    pub secondary: Card,
    pub hash: Hash,
}

impl Policy {
    pub(super) fn new(journal: &Journal, link: &Link) -> Result<Self> {
        let primary = journal.device(&link.primary)?;
        let secondary = journal.device(&link.secondary)?;
        let mut w = Writer::default();
        w.array(4)?;
        w.text("Pact/Trial/PrimaryPolicy/1")?;
        w.bytes(&digest(&link.event))?;
        w.bytes(primary.bundle()?.as_bytes())?;
        w.bytes(secondary.bundle()?.as_bytes())?;
        Ok(Self {
            primary,
            secondary,
            hash: digest(&w.finish()),
        })
    }

    pub(super) fn state(
        &self,
        version: u64,
        id: &[u8; 32],
        permission: Permission,
    ) -> Result<Hash> {
        let mut w = Writer::default();
        w.array(2)?;
        w.text("Pact/Trial/TrustState/1")?;
        w.array(4)?;
        w.uint(version)?;
        w.bytes(&self.hash)?;
        w.bytes(id)?;
        w.array(2)?;
        for (card, rights) in [(&self.primary, 1), (&self.secondary, permission.value())] {
            w.array(3)?;
            w.bytes(card.device.as_bytes())?;
            w.bytes(card.bundle()?.as_bytes())?;
            w.uint(rights)?;
        }
        Ok(digest(&w.finish()))
    }

    pub(super) fn initial(&self) -> Result<Hash> {
        self.state(2, &[0; 32], Permission::Linked)
    }
}

pub(crate) struct Event {
    pub version: u64,
    pub previous: Hash,
    pub state: Hash,
    pub permission: Permission,
    pub packet: Vec<u8>,
}

struct Body {
    version: u64,
    previous: Hash,
    permission: Permission,
    id: [u8; 32],
}

impl Body {
    fn encode(&self, p: &Policy) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(2)?;
        w.text("Pact/Trial/TrustEvent/1")?;
        w.array(9)?;
        w.uint(if self.permission == Permission::Revoked {
            3
        } else {
            1
        })?;
        w.uint(0)?;
        w.bytes(&self.previous)?;
        w.uint(self.version)?;
        w.bytes(&self.id)?;
        w.bytes(p.secondary.bundle()?.as_bytes())?;
        w.uint(self.permission.value())?;
        w.bytes(&p.hash)?;
        w.null()?;
        Ok(w.finish())
    }

    fn read(bytes: &[u8], p: &Policy) -> Result<Self> {
        let mut r = Reader::new(bytes);
        r.array(2)?;
        r.text(32)?;
        r.array(9)?;
        r.uint()?;
        r.require(0)?;
        let previous = r.fixed()?;
        let version = r.uint()?;
        let id = r.fixed()?;
        r.fixed::<64>()?;
        let permission = match r.uint()? {
            1 => Permission::Full,
            2 => Permission::Checks,
            3 => Permission::Revoked,
            _ => return Err(Rejected),
        };
        let body = Self {
            version,
            previous,
            permission,
            id,
        };
        if !(3..=MAX_VERSION).contains(&version)
            || (version == MAX_VERSION && permission != Permission::Revoked)
            || id == [0; 32]
            || body.encode(p)? != bytes
        {
            return Err(Rejected);
        }
        Ok(body)
    }

    fn endorsement(&self, p: &Policy) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(11)?;
        w.text("Pact/Trial/SignedObject/1")?;
        for n in [1, 1, 4, 1] {
            w.uint(n)?;
        }
        w.bytes(p.primary.authority()?.signing.as_bytes())?;
        w.bytes(p.primary.device.as_bytes())?;
        w.bytes(&[0; 32])?;
        w.bytes(&[0; 32])?;
        w.array(2)?;
        w.uint(self.version.checked_sub(1).ok_or(Rejected)?)?;
        w.bytes(&self.previous)?;
        w.array(2)?;
        w.uint(1)?;
        w.bytes(&digest(&self.encode(p)?))?;
        Ok(w.finish())
    }
}

impl Event {
    pub(super) fn sign(
        p: &Policy,
        auth: &mut Authorization<'_>,
        version: u64,
        previous: Hash,
        permission: Permission,
    ) -> Result<Vec<u8>> {
        if version > MAX_VERSION || (version == MAX_VERSION && permission != Permission::Revoked) {
            return Err(Rejected);
        }
        let body = Body {
            version,
            previous,
            permission,
            id: SystemEntropy::public_bytes()?,
        };
        let signature = auth.sign(&body.endorsement(p)?, true)?;
        let mut w = Writer::default();
        w.array(5)?;
        w.text("Pact/Trial/DeviceChange/1")?;
        w.bytes(p.primary.device.as_bytes())?;
        w.bytes(p.secondary.device.as_bytes())?;
        w.bytes(&body.encode(p)?)?;
        w.bytes(&signature)?;
        Ok(w.finish())
    }

    pub(super) fn read(journal: &Journal, packet: Vec<u8>) -> Result<(usize, Self)> {
        if packet.len() > MAX_PACKET {
            return Err(Rejected);
        }
        let mut r = Reader::new(&packet);
        r.array(5)?;
        if r.text(32)? != "Pact/Trial/DeviceChange/1" {
            return Err(Rejected);
        }
        let primary = DeviceId::from_bytes(r.fixed()?);
        let secondary = DeviceId::from_bytes(r.fixed()?);
        let (idx, link) = journal
            .links
            .iter()
            .enumerate()
            .find(|(_, l)| l.primary == primary && l.secondary == secondary)
            .ok_or(Rejected)?;
        let p = Policy::new(journal, link)?;
        let body = Body::read(r.bytes(512)?, &p)?;
        let sig = capsule::parse(r.bytes(MAX_PACKET)?)?;
        r.finish()?;
        if sig.evidence.is_some() || sig.message != body.endorsement(&p)? {
            return Err(Rejected);
        }
        p.primary
            .authority()?
            .keys
            .verify(sig.message, sig.classic, sig.quantum)?;
        Ok((
            idx,
            Self {
                version: body.version,
                previous: body.previous,
                state: p.state(body.version, &body.id, body.permission)?,
                permission: body.permission,
                packet,
            },
        ))
    }
}
