// SPDX-License-Identifier: MPL-2.0

use super::{
    Access, Contact, Entry, INVALID, Journal, MAX_BODY, MAX_EVENTS, MAX_TRUST, Outcome, Pending,
    Result, TrustChange,
};
use pact_codec::{Reader, Writer};
use pact_types::{DeviceId, KeyBundleHash, RelationshipId, RequestId, TrustStateHash};
use zeroize::{Zeroize, Zeroizing};

fn writer() -> Writer {
    Writer::with_cleanup(Zeroize::zeroize)
}

impl Outcome {
    fn write(&self, id: RequestId, w: &mut Writer) -> Result<()> {
        w.array(if matches!(self, Self::Answer { .. }) {
            4
        } else {
            3
        })?;
        w.uint(4)?;
        w.bytes(id.as_bytes())?;
        match self {
            Self::Cancelled => w.uint(1),
            Self::Expired => w.uint(2),
            Self::Answer { approved, reply } => {
                w.uint(if *approved { 3 } else { 4 })?;
                w.bytes(reply)
            }
        }
    }
}

impl Entry {
    fn write(&self, w: &mut Writer) -> Result<()> {
        match self {
            Self::Pair(c) => {
                w.array(6)?;
                w.uint(1)?;
                w.bytes(c.relationship.as_bytes())?;
                w.bytes(c.device.as_bytes())?;
                w.bytes(c.pin.as_bytes())?;
                w.text(&c.label)?;
                w.bytes(c.head.as_bytes())
            }
            Self::Change(c) => {
                w.array(5)?;
                w.uint(2)?;
                w.bytes(c.relationship.as_bytes())?;
                w.bytes(c.previous.as_bytes())?;
                w.bytes(c.head.as_bytes())?;
                w.uint(match c.access {
                    Access::Active => 1,
                    Access::Suspended => 2,
                    Access::Revoked => 3,
                })
            }
            Self::Begin(p) => {
                w.array(7)?;
                w.uint(3)?;
                w.bytes(p.relationship.as_bytes())?;
                w.bytes(p.head.as_bytes())?;
                w.bytes(p.id.as_bytes())?;
                w.uint(u64::from(p.incoming))?;
                w.uint(p.deadline)?;
                w.bytes(&p.request)
            }
            Self::Finish(id, result) => result.write(*id, w),
            Self::Trust(record) => {
                w.array(2)?;
                w.uint(5)?;
                w.bytes(record)
            }
        }
    }

    pub(crate) fn encoded(&self) -> Result<Zeroizing<Vec<u8>>> {
        let mut w = writer();
        self.write(&mut w)?;
        Ok(Zeroizing::new(w.finish()))
    }

    fn read(r: &mut Reader<'_>) -> Result<Self> {
        let count = r.array_in(2..=7)?;
        match (r.uint()?, count) {
            (1, 6) => Ok(Self::Pair(Contact {
                relationship: RelationshipId::from_bytes(r.fixed()?),
                device: DeviceId::from_bytes(r.fixed()?),
                pin: KeyBundleHash::from_bytes(r.fixed()?),
                label: Zeroizing::new(r.text(128)?.to_owned()),
                head: TrustStateHash::from_bytes(r.fixed()?),
            })),
            (2, 5) => Ok(Self::Change(TrustChange {
                relationship: RelationshipId::from_bytes(r.fixed()?),
                previous: TrustStateHash::from_bytes(r.fixed()?),
                head: TrustStateHash::from_bytes(r.fixed()?),
                access: match r.uint()? {
                    1 => Access::Active,
                    2 => Access::Suspended,
                    3 => Access::Revoked,
                    _ => return Err(INVALID),
                },
            })),
            (3, 7) => Ok(Self::Begin(Pending {
                relationship: RelationshipId::from_bytes(r.fixed()?),
                head: TrustStateHash::from_bytes(r.fixed()?),
                id: RequestId::from_bytes(r.fixed()?),
                incoming: match r.uint()? {
                    0 => false,
                    1 => true,
                    _ => return Err(INVALID),
                },
                deadline: r.uint()?,
                request: Zeroizing::new(r.bytes(MAX_BODY)?.to_vec()),
            })),
            (4, n) => {
                let id = RequestId::from_bytes(r.fixed()?);
                let outcome = match (n, r.uint()?) {
                    (3, 1) => Outcome::Cancelled,
                    (3, 2) => Outcome::Expired,
                    (4, code @ (3 | 4)) => Outcome::Answer {
                        approved: code == 3,
                        reply: Zeroizing::new(r.bytes(MAX_BODY)?.to_vec()),
                    },
                    _ => return Err(INVALID),
                };
                Ok(Self::Finish(id, outcome))
            }
            (5, 2) => Ok(Self::Trust(Zeroizing::new(r.bytes(MAX_TRUST)?.to_vec()))),
            _ => Err(INVALID),
        }
    }
}

impl Journal {
    pub(crate) fn encode(&self) -> Result<Zeroizing<Vec<u8>>> {
        let mut w = writer();
        let closed = self.extended();
        w.array(if self.timed() {
            4
        } else if closed {
            3
        } else {
            2
        })?;
        w.uint(if self.timed() {
            4
        } else if self.compacted() {
            3
        } else if closed {
            2
        } else {
            1
        })?;
        if closed {
            w.bytes(&self.closed_through.to_be_bytes())?;
        }
        w.array(u64::try_from(self.events.len()).map_err(|_| INVALID)?)?;
        for event in &self.events {
            event.write(&mut w)?;
        }
        if self.timed() {
            self.write_clocks(&mut w)?;
        }
        Ok(Zeroizing::new(w.finish()))
    }

    pub(crate) fn decode(bytes: &[u8]) -> Result<Self> {
        let mut r = Reader::new(bytes);
        let width = r.array_in(2..=4)?;
        let version = r.uint()?;
        let cutoff = match (width, version) {
            (2, 1) => None,
            (3, 2) => Some(u64::from_be_bytes(r.fixed()?)),
            (3, 3) | (4, 4) => Some(u64::from_be_bytes(r.fixed()?)).filter(|time| *time != 0),
            _ => return Err(INVALID),
        };
        let count = r.array_in(0..=MAX_EVENTS)?;
        let mut state = Self::default();
        for _ in 0..count {
            state.insert(Entry::read(&mut r)?, version >= 3)?;
        }
        if version == 4 {
            state.read_clocks(&mut r)?;
        }
        r.finish()?;
        if let Some(deadline) = cutoff {
            if !state.operations().any(|op| {
                op.pending.deadline == deadline
                    && op.pending.incoming
                    && matches!(op.outcome, Some(Outcome::Answer { .. }))
            }) || state
                .operations()
                .any(|op| op.is_pending() && op.pending.deadline <= deadline)
            {
                return Err(INVALID);
            }
            state.closed_through = deadline;
        }
        if version != 4 && state.compacted() != (version == 3) {
            return Err(INVALID);
        }
        state.validate_bodies()?;
        state.capacity()?;
        Ok(state)
    }
}
