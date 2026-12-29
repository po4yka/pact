// SPDX-License-Identifier: MPL-2.0

use super::{
    Card, Layout, Live, Pin, Reader, Rejected, Result, Window, Writer, Zeroizing, clock, flag,
    status, tag,
};

use crate::{TrialRemoteVerification, meeting::Met};

impl TrialRemoteVerification {
    fn read(r: &mut Reader<'_>) -> Result<Self> {
        r.array(2)?;
        Ok(Self {
            method: r.text(256)?.to_owned(),
            verified_millis: r.uint()?,
        })
    }

    fn write(&self, w: &mut Writer) -> Result<()> {
        w.array(2)?;
        w.text(&self.method)?;
        w.uint(self.verified_millis)?;
        Ok(())
    }
}

impl Pin {
    /// A contact of an earlier pairing has no values of a pairing in person.
    pub(super) fn read(r: &mut Reader<'_>, layout: Layout) -> Result<Self> {
        let mut remote = None;
        let mut previous = None;
        if layout.version >= 4 {
            r.array(2)?;
            match r.array_in(0..=2)? {
                0 => (),
                1 => remote = Some(TrialRemoteVerification::read(r)?),
                2 => previous = Some((r.fixed()?, TrialRemoteVerification::read(r)?)),
                _ => return Err(Rejected),
            }
        }
        let met = Self::read_met(r, layout)?;
        if met.is_some() && remote.is_some() {
            return Err(Rejected);
        }
        let rotated = r.array_in(8..=9)? == 9;
        let head = r.fixed()?;
        let id = r.fixed()?;
        let peer = r.bytes(8192)?.to_vec();
        let device = Card::read(&peer)?.device;
        let sent = Zeroizing::new(r.bytes(256)?.to_vec());
        let received = Zeroizing::new(r.bytes(256)?.to_vec());
        let revoked = flag(r)?;
        let evidence = r.bytes(8192)?.to_vec();
        let live = Self::read_live(r, revoked)?;
        let rotation = if rotated {
            if revoked {
                return Err(Rejected);
            }
            crate::rotation::State::decode(r.bytes(65_536)?)?
        } else {
            crate::rotation::State::default()
        };
        Ok(Self {
            remote,
            previous,
            met,
            device,
            id,
            peer,
            head,
            sent,
            received,
            revoked,
            evidence,
            rotation,
            live,
        })
    }

    fn read_met(r: &mut Reader<'_>, layout: Layout) -> Result<Option<Met>> {
        if layout.in_person {
            Met::read(r)
        } else {
            Ok(None)
        }
    }

    fn read_live(r: &mut Reader<'_>, revoked: bool) -> Result<Option<Live>> {
        Ok(match r.array_in(0..=11)? {
            0 => None,
            fields @ (9 | 11) if !revoked => Some(Live {
                window: Window::read(r, fields == 11)?,
                content: Zeroizing::new(r.bytes(65_538)?.to_vec()),
                packet: r.bytes(70_000)?.to_vec(),
                status: status(r)?,
            }),
            _ => return Err(Rejected),
        })
    }

    /// Keep space for the clock readings, a local revocation row and the signed
    /// event. The 254 bytes cover a row with a 64-byte name, the live and
    /// device clocks, and growth of their CBOR headers. After local revocation
    /// only the event needs more space. Its 8192-byte payload adds two bytes
    /// to the empty CBOR string header.
    pub(super) fn write(&self, w: &mut Writer, version: u64) -> Result<usize> {
        if version >= 4 {
            w.array(2)?;
            if let Some((id, method)) = &self.previous {
                w.array(2)?;
                w.bytes(id)?;
                method.write(w)?;
            } else if let Some(method) = &self.remote {
                w.array(1)?;
                method.write(w)?;
            } else {
                w.array(0)?;
            }
        }
        Met::write(self.met.as_ref(), w)?;
        let evidence = if self.evidence.is_empty() {
            8192 + 2
        } else {
            0
        };
        let mut reserve = if self.revoked { 0usize } else { 254 };
        w.array(if self.rotation.is_empty() { 8 } else { 9 })?;
        w.bytes(&self.head)?;
        w.bytes(&self.id)?;
        w.bytes(&self.peer)?;
        w.bytes(&self.sent)?;
        w.bytes(&self.received)?;
        w.uint(u64::from(self.revoked))?;
        w.bytes(&self.evidence)?;
        if let Some(live) = &self.live {
            reserve = reserve.saturating_sub(live.window.write(w)?);
            w.bytes(&live.content)?;
            w.bytes(&live.packet)?;
            w.uint(tag(live.status)?)?;
        } else {
            w.array(0)?;
        }
        if !self.rotation.is_empty() {
            reserve = reserve.saturating_sub(clock::write_rotation(w, &self.rotation)?);
            reserve = reserve.saturating_add(self.rotation.closure_reserve());
        }
        Ok(reserve.saturating_add(evidence))
    }
}
