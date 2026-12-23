// SPDX-License-Identifier: MPL-2.0

use crate::{
    api::{
        Exchange,
        ExchangeError::{Rejected, Stale},
        Result, guard,
    },
    capsule,
    identity::Card,
};
use hpke::{Deserializable, Serializable};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::{SystemEntropy, digest};
use pact_types::ErrorCategory;
use std::sync::atomic::Ordering;
use zeroize::Zeroizing;

mod admission_event;
mod broker;
mod deadline;
mod direct;
mod setup;
mod state;
mod wire;
pub use state::{AdmissionAction, AdmissionRole, AdmissionStep, AdmissionView};
use state::{AdmissionAction as Action, AdmissionRole as Role, Delivery, State};
use wire::Pin;
const MAX: usize = 70_000;
fn fresh() -> Result<[u8; 32]> {
    Ok(SystemEntropy::public_bytes()?)
}

pub(crate) struct Snapshot {
    pub(crate) boot: pact_vault::BootTime,
    pub(crate) before: u64,
    bytes: Zeroizing<Vec<u8>>,
}

struct Flight<'a> {
    exchange: &'a Exchange,
    hash: [u8; 64],
}

impl Drop for Flight<'_> {
    fn drop(&mut self) {
        if let Ok(mut flight) = self.exchange.admission_flight.lock() {
            *flight = None;
        }
    }
}

impl Exchange {
    fn admission_command<T>(&self, run: impl FnOnce() -> Result<T>) -> Result<T> {
        guard(|| self.vault.with_admission_command(run))
    }

    fn begin_admission_flight(&self, expected: [u8; 64]) -> Result<Flight<'_>> {
        let mut flight = self.admission_flight.lock().map_err(|_| Rejected)?;
        if flight.is_some() {
            return Err(Stale);
        }
        *flight = Some((expected, self.admission_serial.load(Ordering::Acquire)));
        Ok(Flight {
            exchange: self,
            hash: expected,
        })
    }

    pub(crate) fn check_admission_flight(&self) -> Result<Option<Snapshot>> {
        let flight = *self.admission_flight.lock().map_err(|_| Rejected)?;
        if let Some((expected, serial)) = flight {
            if serial != self.admission_serial.load(Ordering::Acquire) {
                return Err(Stale);
            }
            let (boot, state) = self.vault.read_admission()?;
            if digest(&state) != expected || serial != self.admission_serial.load(Ordering::Acquire)
            {
                return Err(Stale);
            }
            return Ok(Some(Snapshot {
                boot,
                before: boot.millis,
                bytes: state,
            }));
        }
        Ok(None)
    }
    fn admission_state(&self) -> Result<(State, [u8; 64])> {
        self.check()?;
        let (_, bytes) = self.vault.read_admission()?;
        Ok((State::read(&bytes)?, digest(&bytes)))
    }
    fn authorized_admission(&self) -> Result<(State, [u8; 64])> {
        let (state, hash) = self.admission_state()?;
        let card = digest(&state.cards[state.role as usize]);
        if *self.admission_card.lock().map_err(|_| Rejected)? != Some(card) {
            return Err(Stale);
        }
        Ok((state, hash))
    }
    fn write_admission(
        &self,
        state: &State,
        previous: Option<[u8; 64]>,
        pins: &[Pin],
    ) -> Result<[u8; 64]> {
        let entries: Vec<_> = pins
            .iter()
            .map(|p| (p.route, p.side, p.key.as_slice()))
            .collect();
        self.check()?;
        let bytes = state.encode()?;
        self.vault.commit_admission(
            state.generation,
            digest(&state.cards[state.role as usize]),
            previous,
            &bytes,
            &entries,
        )?;
        Ok(digest(&bytes))
    }
}

#[uniffi::export]
impl Exchange {
    pub fn admission_start(&self, role: AdmissionRole) -> Result<AdmissionView> {
        self.admission_command(|| {
            self.check()?;
            let (generation, public) = self.vault.start_trial()?;
            let card = Card::make(
                &self.callback(|n| n.keys())?,
                &self.callback(|n| n.management_keys())?,
                &capsule::Public::from_bytes(&public).map_err(|_| Rejected)?,
            )?;
            let mut state = State::new(role, generation, card);
            state.output = state.card_file()?;
            self.write_admission(&state, None, &[])?;
            let view = self.admission_state()?.0.view()?;
            *self.admission_card.lock().map_err(|_| Rejected)? =
                Some(digest(&state.cards[state.role as usize]));
            Ok(view)
        })
    }
    pub fn admission_resume(&self) -> Result<AdmissionView> {
        self.admission_command(|| {
            let bound = *self.admission_card.lock().map_err(|_| Rejected)?;
            self.check()?;
            self.vault.open_admission_vault(false)?;
            let (mut s, old) = self.admission_state()?;
            let mut flight = self.begin_admission_flight(old)?;
            let local = s.local()?;
            if bound.is_some_and(|previous| previous != local.hash) {
                return Err(Stale);
            }
            flight.check_deadline(&mut s)?;
            let keys = self.callback(|n| n.keys())?;
            flight.check_deadline(&mut s)?;
            let management = self.callback(|n| n.management_keys())?;
            flight.check_deadline(&mut s)?;
            if !local.matches_keys(&keys, &management) {
                return Err(Stale);
            }
            let (generation, key) = self.vault.recipient_public()?;
            if generation != s.generation || local.encryption.to_bytes().as_slice() != key {
                return Err(Stale);
            }
            flight.revalidate(&mut s)?;
            let view = s.view()?;
            *self.admission_card.lock().map_err(|_| Rejected)? = Some(local.hash);
            Ok(view)
        })
    }
    pub fn admission_submit(
        &self,
        action: AdmissionAction,
        input: Vec<u8>,
    ) -> Result<AdmissionView> {
        self.admission_command(|| {
            if input.len() > MAX
                || (matches!(
                    action,
                    Action::ReadCard | Action::ReadSetup | Action::Receive | Action::Retry
                ) == input.is_empty())
            {
                return Err(Rejected);
            }
            let (mut s, old) = self.authorized_admission()?;
            let mut flight = self.begin_admission_flight(old)?;
            flight.check_deadline(&mut s)?;
            let hash = digest(&input);
            if !input.is_empty()
                && let Some(prior) = s.history.iter().find(|d| {
                    (d.action == action as u64 || (action == Action::Retry && !d.packet.is_empty()))
                        && d.input == hash
                })
            {
                s.output = prior.packet.clone();
                return flight.store(&mut s, &[]);
            }
            if !s.actions().contains(&action) {
                return Err(Stale);
            }
            let preceding = s.step;
            s.output.clear();
            let pins = match action {
                Action::ReadCard
                | Action::ConfirmPeer
                | Action::ReadSetup
                | Action::ConfirmLink => s.setup(self, action, &input)?,
                _ if matches!(
                    s.step,
                    AdmissionStep::Direct
                        | AdmissionStep::Active
                        | AdmissionStep::Waiting
                        | AdmissionStep::Review
                ) =>
                {
                    s.direct(&mut flight, action, &input)?
                }
                _ => s.broker(self, action, &input)?,
            };
            if input.is_empty()
                && !s.output.is_empty()
                && matches!(
                    (preceding, action),
                    (AdmissionStep::First, Action::ConfirmPeer)
                        | (AdmissionStep::Second, Action::ConfirmLink)
                        | (AdmissionStep::AskConsent, Action::Consent)
                        | (AdmissionStep::Admission, Action::Admit)
                        | (AdmissionStep::Review, Action::Verify | Action::Decline)
                )
                && let Some(prior) = s.history.last_mut()
            {
                prior.packet.clone_from(&s.output);
            }
            if !input.is_empty() {
                if s.history.len() >= 24 {
                    return Err(Stale);
                }
                s.history.push(Delivery {
                    input: hash,
                    action: action as u64,
                    packet: s.output.clone(),
                });
            }
            flight.store(&mut s, &pins)
        })
    }
    pub fn admission_packet(&self) -> Result<Vec<u8>> {
        self.admission_command(|| {
            let (mut s, old) = self.authorized_admission()?;
            let mut flight = self.begin_admission_flight(old)?;
            flight.check_deadline(&mut s)?;
            if s.output.is_empty() {
                return Err(Stale);
            }
            Ok(s.output)
        })
    }
    pub fn admission_handoff(&self, packet: Vec<u8>) -> Result<()> {
        guard(|| {
            if packet.is_empty() || packet.len() > MAX || packet != self.admission_packet()? {
                return Err(Stale);
            }
            self.check()
        })
    }
    pub fn admission_cancel(&self) -> Result<()> {
        guard(|| {
            self.admission_serial.fetch_add(1, Ordering::AcqRel);
            self.check()?;
            self.vault.open_admission_vault(true)?;
            let bound = *self.admission_card.lock().map_err(|_| Rejected)?;
            let target = match bound {
                Some(card) => Some(card),
                None => self.vault.admission_identity()?,
            };
            self.vault.cancel_admission(target)?;
            self.lock();
            Ok(())
        })
    }
}
