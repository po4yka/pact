// SPDX-License-Identifier: MPL-2.0

//! Trial-only introduction of an admitted secondary to one consenting contact.

mod advance;
mod state;
mod wire;

use crate::{
    TrialError::{Rejected, Stale, Unavailable},
    TrialExchange, TrialManagement,
    devices::Authorization,
    error::Result,
    identity::Card,
    journal::{Id, Journal, Pin, Secret, reading},
    signer::local_time,
};
use advance::Turn;
use pact_crypto::vault::{SystemEntropy, digest};
use pact_trust::Reading;
pub(crate) use state::Introductions;
use state::Pending;
use wire::Context;
use zeroize::Zeroizing;

pub(crate) const MAX_STATE: usize = 262_144;
const MAX_PACKET: usize = 65_536;

/// One step of a private introduction. A preview never contains an outbound packet.
#[derive(uniffi::Record)]
pub struct TrialIntroduction {
    /// Name from the authenticated card.
    pub peer_name: String,
    /// Full device fingerprint.
    pub peer_id: String,
    /// Current step, from the consent request (1) to final activation (9).
    pub step: u32,
    /// Exact encrypted bytes for the next participant, empty at completion.
    pub packet: Vec<u8>,
}

impl TrialExchange {
    fn now_for_intro(&self) -> Result<Reading> {
        self.store.as_ref().ok_or(Unavailable)?;
        reading(local_time(self)?)
    }

    fn introduction_outbox(
        &self,
        change: impl FnOnce(&mut Journal) -> Result<()>,
    ) -> Result<Option<TrialIntroduction>> {
        let saved = self.run(|s| {
            let j = &mut s.journal;
            change(j)?;
            let Some(p) = &j.introductions.pending else {
                return Ok(None);
            };
            p.available(j)?;
            let recipient = if matches!(p.step, 2..=4) {
                &j.active(&p.primary)?.peer
            } else {
                &p.peer
            };
            Ok(Some((p.clone(), Card::read(recipient)?)))
        })?;
        let Some((pending, recipient)) = saved else {
            return Ok(None);
        };
        pending.check(self.now_for_intro()?)?;
        Ok(Some(pending.display(&recipient, None)))
    }
}

fn in_person<'a>(j: &'a Journal, id: &[u8]) -> Result<&'a Pin> {
    let pin = j.active(id)?;
    j.check_operation(j.local_card()?.device, pin.device, false)?;
    if pin.remote.is_some() || j.introductions.was_introduced(&pin.id) {
        return Err(Rejected);
    }
    Ok(pin)
}

#[uniffi::export]
impl TrialExchange {
    /// Ask one selected contact whether the primary may disclose its card to the secondary.
    ///
    /// # Errors
    ///
    /// Requires an admitted pair, a separate active contact, and the primary management keys.
    pub fn introduce_contact(
        &self,
        secondary_id: Vec<u8>,
        contact_id: Vec<u8>,
        signer: Box<dyn TrialManagement>,
    ) -> Result<TrialIntroduction> {
        self.introduction_outbox(move |j| {
            if let Some(p) = &j.introductions.pending {
                return if p.step == 1 && secondary_id == p.primary && contact_id == p.contact {
                    Ok(())
                } else {
                    Err(Stale)
                };
            }
            let primary = j.local_card()?;
            let secondary = Card::read(&in_person(j, &secondary_id)?.peer)?;
            let pin = in_person(j, &contact_id)?;
            let contact = Card::read(&pin.peer)?;
            if contact.device == secondary.device {
                return Err(Rejected);
            }
            let event = &j
                .links
                .iter()
                .find(|l| l.primary == primary.device && l.secondary == secondary.device)
                .ok_or(Stale)?
                .event;
            let now = self.now_for_intro()?;
            let ctx = Context {
                nonce: SystemEntropy::public_bytes()?,
                expires: now.utc.checked_add(300_000).ok_or(Stale)?,
                primary: primary.hash,
                secondary: secondary.hash,
                contact: contact.hash,
                event: digest(event),
                head: pin.head,
            };
            j.introductions.check_new(&ctx)?;
            let mut p = Pending::begin(
                ctx,
                secondary_id.try_into().map_err(|_| Rejected)?,
                contact,
                event.clone(),
                now,
            );
            p.contact = pin.id;
            let mut auth = Authorization::new(self, signer.as_ref(), &j.original)?;
            p.send(self, j, &mut auth, 1, Zeroizing::new(event.clone()))?;
            p.check(self.now_for_intro()?)?;
            j.introductions.save(p);
            Ok(())
        })?
        .ok_or(Stale)
    }

    /// Show the authenticated participant and incoming step without signing or adding a contact.
    ///
    /// # Errors
    ///
    /// Rejects packets for other roles, stale exchanges and invalid proofs.
    pub fn preview_introduction(
        &self,
        primary_id: Vec<u8>,
        packet: Vec<u8>,
    ) -> Result<TrialIntroduction> {
        self.run(move |s| {
            let j = &s.journal;
            if let Some(p) = retry(j, &primary_id, &packet)? {
                return Ok(p.display(&Card::read(&p.peer)?, Some(previous(p.step)?)));
            }
            let turn = Turn::parse(self, j, &primary_id, &packet, self.now_for_intro()?)?;
            Ok(turn.p.display(&Card::read(&turn.p.peer)?, Some(turn.step)))
        })
    }

    /// Accept the exact reviewed packet. Use the primary's relationship on each
    /// endpoint and the secondary's relationship on the primary.
    ///
    /// # Errors
    ///
    /// Rejects mismatches, expiry, revoked devices, failed authorization and stale storage.
    pub fn advance_introduction(
        &self,
        primary_id: Vec<u8>,
        packet: Vec<u8>,
        signer: Box<dyn TrialManagement>,
    ) -> Result<TrialIntroduction> {
        self.introduction_outbox(move |j| {
            if retry(j, &primary_id, &packet)?.is_some() {
                return Ok(());
            }
            let turn = Turn::parse(self, j, &primary_id, &packet, self.now_for_intro()?)?;
            let mut auth = Authorization::new(self, signer.as_ref(), &j.original)?;
            let mut p = turn.respond(self, j, &mut auth)?;
            if p.step == 7 {
                j.introductions
                    .reserved
                    .insert(p.context.contact, p.sent.clone());
            }
            if matches!(p.step, 8 | 9) {
                let pair = p.direct_pair(self, j)?;
                if p.step == 8 && p.recovery_pin(j)?.is_some() {
                    if pair.ready()?.relationship.as_bytes() != &p.contact {
                        return Err(Rejected);
                    }
                } else {
                    j.add(&pair)?;
                }
                if p.step == 9 {
                    j.introductions.reserved.remove(&p.context.contact);
                }
                if p.step == 8 {
                    j.save_link(p.event.clone(), false)?;
                }
                p.contact = *pair.ready()?.relationship.as_bytes();
                j.introductions.provenance.insert(p.contact);
                p.sent = Secret::default();
                p.received = Secret::default();
                p.challenge = [0; 64];
            }
            p.check(self.now_for_intro()?)?;
            j.introductions.save(p);
            Ok(())
        })?
        .ok_or(Stale)
    }

    /// Return the committed encrypted packet for redelivery on the same boot.
    ///
    /// # Errors
    ///
    /// Fails on a changed journal or invalidated relationship.
    pub fn current_introduction(&self) -> Result<Option<TrialIntroduction>> {
        self.introduction_outbox(|_| Ok(()))
    }

    /// Discard pending data and the outbox. Existing pins stay unchanged.
    ///
    /// # Errors
    ///
    /// Fails when the device cannot save the change.
    pub fn cancel_introduction(&self) -> Result<()> {
        self.run(|s| {
            s.journal.introductions.pending = None;
            Ok(())
        })
    }

    /// Return active relationship IDs established through a broker.
    ///
    /// # Errors
    ///
    /// Fails if the journal is stale or inaccessible.
    pub fn introduced_contacts(&self) -> Result<Vec<Vec<u8>>> {
        self.run(|s| {
            let j = &s.journal;
            Ok(j.introductions
                .provenance
                .iter()
                .filter(|id| j.active(id.as_slice()).is_ok())
                .map(|id| id.to_vec())
                .collect())
        })
    }
}

fn retry<'a>(j: &'a Journal, id: &[u8], packet: &[u8]) -> Result<Option<&'a Pending>> {
    if packet.is_empty() || packet.len() > MAX_PACKET {
        return Err(Rejected);
    }
    let found = j
        .introductions
        .pending
        .as_ref()
        .filter(|p| p.primary == id && p.step != 1 && p.previous == digest(packet));
    if let Some(p) = found {
        p.available(j)?;
    }
    Ok(found)
}
fn previous(step: u32) -> Result<u32> {
    step.checked_sub(1).ok_or(Rejected)
}
