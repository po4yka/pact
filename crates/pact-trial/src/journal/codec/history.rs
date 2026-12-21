// SPDX-License-Identifier: MPL-2.0

//! Older local rows have seven fields. Only new incoming requests add a lookup key.
//! Archives still use the original terms without any local key.

use super::{
    Pin, Reader, Rejected, Result, TrialHistory, TrialIntentKind, Writer, flag, status, tag,
};

impl TrialHistory {
    pub(super) fn read(r: &mut Reader<'_>, pins: &[Pin]) -> Result<Self> {
        let linked = r.array_in(7..=8)? == 8;
        let relationship_id = r.fixed::<32>()?.to_vec();
        let pin = pins
            .iter()
            .find(|p| {
                p.id == relationship_id.as_slice()
                    || p.previous
                        .as_ref()
                        .is_some_and(|(id, _)| id.as_slice() == relationship_id)
            })
            .ok_or(Rejected)?;
        let device_name = crate::name::check(r.text(64)?)?.as_str().to_owned();
        let incoming = flag(r)?;
        let created_millis = r.uint()?;
        let status = status(r)?;
        let (kind, payment, extra) = Self::read_terms(r)?;
        let is_payment = kind == TrialIntentKind::ClaimConfirmation;
        let remote = if pin.id == relationship_id.as_slice() {
            pin.remote.clone()
        } else {
            pin.previous.as_ref().map(|(_, check)| check.clone())
        };
        let history_ref = match (incoming, linked) {
            (true, true) => Some(r.fixed::<16>()?.to_vec()),
            (false, true) => return Err(Rejected),
            (_, false) => None,
        };
        Ok(Self {
            history_ref,
            remote,
            relationship_id,
            device_id: crate::pairing::fingerprint(pin.device.as_bytes()),
            device_name,
            incoming,
            created_millis,
            status,
            payment,
            kind,
            extra,
            is_payment,
        })
    }

    pub(super) fn write(&self, w: &mut Writer) -> Result<()> {
        w.array(if self.history_ref.is_some() { 8 } else { 7 })?;
        w.bytes(&self.relationship_id)?;
        w.text(&self.device_name)?;
        w.uint(u64::from(self.incoming))?;
        w.uint(self.created_millis)?;
        w.uint(tag(self.status)?)?;
        self.write_terms(w)?;
        if let Some(key) = &self.history_ref {
            w.bytes(key)?;
        }
        Ok(())
    }
}
