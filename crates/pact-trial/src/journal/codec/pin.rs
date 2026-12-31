// SPDX-License-Identifier: MPL-2.0

use super::{
    Card, Layout, Live, Pin, Reader, Rejected, Result, Window, Writer, Zeroizing, clock, flag,
    status, tag,
};

use crate::{
    TrialRemoteVerification,
    journal::{Biometric, Id},
    meeting::{Met, read_biometric, write_biometric},
    remote::Wait,
};

/// The record of an active remote contact has the clock of its wait. A contact
/// of the earlier statement has no wait.
impl TrialRemoteVerification {
    fn read(r: &mut Reader<'_>) -> Result<Self> {
        match Self::read_with_wait(r)? {
            (check, None) => Ok(check),
            (_, Some(_)) => Err(Rejected),
        }
    }

    fn read_with_wait(r: &mut Reader<'_>) -> Result<(Self, Option<Wait>)> {
        let fields = r.array_in(2..=5)?;
        let check = Self {
            method: r.text(256)?.to_owned(),
            verified_millis: r.uint()?,
        };
        let wait = match fields {
            2 => None,
            5 => Some(Wait {
                elapsed: r.uint()?,
                boot: r.fixed()?,
                last: r.uint()?,
            }),
            _ => return Err(Rejected),
        };
        Ok((check, wait))
    }

    fn write(&self, w: &mut Writer, wait: Option<&Wait>) -> Result<()> {
        w.array(if wait.is_some() { 5 } else { 2 })?;
        w.text(&self.method)?;
        w.uint(self.verified_millis)?;
        if let Some(wait) = wait {
            w.uint(wait.elapsed)?;
            w.bytes(&wait.boot)?;
            w.uint(wait.last)?;
        }
        Ok(())
    }
}

/// The remote check of a contact, its wait and the check before a meeting.
type RemoteParts = (
    Option<TrialRemoteVerification>,
    Option<Wait>,
    Option<(Id, TrialRemoteVerification)>,
);

impl Pin {
    /// A contact of an earlier pairing has no values of a pairing in person. A
    /// pin with a biometric key has 10 fields, and then an empty rotation field
    /// for a contact without one.
    pub(super) fn read(r: &mut Reader<'_>, layout: Layout) -> Result<Self> {
        let (remote, wait, previous) = Self::read_remote(r, layout)?;
        let met = Self::read_met(r, layout)?;
        if met.is_some() && remote.is_some() {
            return Err(Rejected);
        }
        let fields = r.array_in(8..=10)?;
        let head = r.fixed()?;
        let id = r.fixed()?;
        let peer = r.bytes(8192)?.to_vec();
        let device = Card::read(&peer)?.device;
        let sent = Zeroizing::new(r.bytes(256)?.to_vec());
        let received = Zeroizing::new(r.bytes(256)?.to_vec());
        let revoked = flag(r)?;
        let evidence = r.bytes(8192)?.to_vec();
        let live = Self::read_live(r, revoked)?;
        let rotation_bytes: &[u8] = if fields == 8 { &[] } else { r.bytes(65_536)? };
        let rotation = if fields == 9 || !rotation_bytes.is_empty() {
            if revoked {
                return Err(Rejected);
            }
            crate::rotation::State::decode(rotation_bytes)?
        } else {
            crate::rotation::State::default()
        };
        let biometric = Self::read_keys(r, fields == 10)?;
        Ok(Self {
            remote,
            wait,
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
            biometric,
        })
    }

    fn read_keys(r: &mut Reader<'_>, present: bool) -> Result<Biometric> {
        if !present {
            return Ok(Biometric::default());
        }
        r.array(3)?;
        Ok(Biometric {
            own: read_biometric(r)?,
            peer: read_biometric(r)?,
            ignored: flag(r)?,
        })
    }

    fn fields(&self) -> u64 {
        match (self.biometric.is_empty(), self.rotation.is_empty()) {
            (false, _) => 10,
            (true, true) => 8,
            (true, false) => 9,
        }
    }

    fn write_keys(&self, w: &mut Writer) -> Result<()> {
        if self.biometric.is_empty() {
            return Ok(());
        }
        w.array(3)?;
        write_biometric(w, self.biometric.own.as_ref())?;
        write_biometric(w, self.biometric.peer.as_ref())?;
        w.uint(u64::from(self.biometric.ignored))?;
        Ok(())
    }

    fn read_remote(r: &mut Reader<'_>, layout: Layout) -> Result<RemoteParts> {
        let mut parts: RemoteParts = (None, None, None);
        if layout.version >= 4 {
            r.array(2)?;
            match r.array_in(0..=2)? {
                0 => (),
                1 => {
                    let (check, clock) = TrialRemoteVerification::read_with_wait(r)?;
                    (parts.0, parts.1) = (Some(check), clock);
                }
                2 => parts.2 = Some((r.fixed()?, TrialRemoteVerification::read(r)?)),
                _ => return Err(Rejected),
            }
        }
        Ok(parts)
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
                method.write(w, None)?;
            } else if let Some(method) = &self.remote {
                w.array(1)?;
                method.write(w, self.wait.as_ref())?;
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
        w.array(self.fields())?;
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
        } else if !self.biometric.is_empty() {
            w.bytes(&[])?;
        }
        self.write_keys(w)?;
        Ok(reserve.saturating_add(evidence))
    }
}
