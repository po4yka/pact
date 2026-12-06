// SPDX-License-Identifier: MPL-2.0

use crate::{
    api::{ExchangeError::Rejected, Result},
    capsule,
};
use pact_codec::{Reader, Writer};
use pact_protocol::response::Payload;
use zeroize::Zeroizing;

pub(super) struct Envelope<'a> {
    pub body: &'a [u8],
    pub votes: Vec<Payload<'a>>,
}

impl<'a> Envelope<'a> {
    pub fn read(packet: &'a [u8], count: u64) -> Result<Self> {
        if packet.len() > 65536 || !(1..=55).contains(&count) {
            return Err(Rejected);
        }
        let mut r = Reader::new(packet);
        r.array(2)?;
        r.require(1)?;
        r.map(2)?;
        r.require(0)?;
        let body = r.bytes(1024)?;
        r.require(1)?;
        r.array(count)?;
        let votes = (0..count)
            .map(|_| capsule::read_fields(&mut r, false))
            .collect::<Result<_>>()?;
        r.finish()?;
        Ok(Self { body, votes })
    }

    pub fn verify(
        &self,
        permitted: &[(&crate::identity::Card, Vec<u8>)],
        threshold: usize,
    ) -> Result<()> {
        if threshold == 0 || self.votes.len() < threshold || self.votes.len() > permitted.len() {
            return Err(Rejected);
        }
        let mut devices = Vec::with_capacity(self.votes.len());
        for vote in &self.votes {
            let (device, _) = permitted
                .iter()
                .find(|(_, expected)| expected == vote.message)
                .ok_or(Rejected)?;
            if devices.contains(&device.device) {
                return Err(Rejected);
            }
            crate::pairing::management::verify_fields(device, vote)?;
            devices.push(device.device);
        }
        Ok(())
    }

    pub fn encode(&self) -> Result<Zeroizing<Vec<u8>>> {
        let mut w = Writer::default();
        w.array(2)?;
        w.uint(1)?;
        w.map(2)?;
        w.uint(0)?;
        w.bytes(self.body)?;
        w.uint(1)?;
        w.array(self.votes.len() as u64)?;
        for vote in &self.votes {
            w.map(3)?;
            w.uint(0)?;
            w.bytes(vote.message)?;
            w.uint(1)?;
            w.bytes(vote.classic)?;
            w.uint(2)?;
            w.bytes(vote.quantum)?;
        }
        Ok(Zeroizing::new(w.finish()))
    }
}
