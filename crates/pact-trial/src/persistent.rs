// SPDX-License-Identifier: MPL-2.0

//! The candidate persistent exchange and the commit boundary.

use crate::{
    TrialContact,
    TrialError::{InternalFailure, OutcomeUnknown, Rejected, Stale},
    TrialExchange, TrialHistory, TrialNative, TrialPeerKey, TrialResume, TrialStatus, TrialStore,
    error::Result,
    exchange::guard,
    identity::Card,
    journal::{Journal, Pin, reading},
    meeting,
    pairing::{Pairing, fingerprint},
    session::{Operation, Session},
    signer::local_time,
};
use pact_crypto::vault::digest;
use pact_protocol::binding::LocalTime;
use pact_types::{MonotonicTime, UtcTime};
use std::time::Duration;
use zeroize::Zeroizing;

impl TrialExchange {
    pub(crate) fn check_snapshot(&self, original: &[u8]) -> Result<()> {
        self.check()?;
        if let Some(store) = &self.store
            && Zeroizing::new(store.load()?).as_slice() != original
        {
            return Err(Stale);
        }
        self.check()
    }

    fn flush(&self, journal: &mut Journal, committed: &mut bool) -> Result<()> {
        let Some(store) = &self.store else {
            return Ok(());
        };
        self.check()?;
        let next = journal.encode()?;
        if next != journal.original {
            let _publication = self.publication.lock().map_err(|_| InternalFailure)?;
            self.check()?;
            store.commit(journal.original.to_vec(), next.to_vec())?;
            *committed = true;
            journal.original = next;
        }
        self.check()?;
        if Zeroizing::new(store.load()?) != journal.original {
            return Err(OutcomeUnknown);
        }
        self.check()
    }

    /// Update the clocks before the operation. A successful clock update alone
    /// does not mean the user action reached the store. Without a change, the
    /// first check already read the same bytes, so there is no second read.
    pub(crate) fn transact<T>(
        &self,
        s: &mut Session,
        committed: &mut bool,
        operation: impl FnOnce(&mut Session) -> Result<T>,
    ) -> Result<T> {
        if self.store.is_some() {
            self.check_snapshot(&s.journal.original)?;
            let now = reading(local_time(self)?)?;
            s.refresh(now)?;
            if s.journal.encode()? != s.journal.original {
                self.flush(&mut s.journal, committed)?;
            }
            *committed = false;
        }
        s.pairing.used_previous = false;
        let previous = s.selected_window();
        let output = operation(s)?;
        if s.pairing.used_previous {
            s.check_previous(reading(local_time(self)?)?)?;
        }
        let mut delivery = match s.operation {
            Operation::Done => previous,
            _ => s.selected_window(),
        };
        if let Some(window) = &mut delivery {
            let now = reading(local_time(self)?)?;
            *window = window.advance(now).ok_or(Stale)?;
            s.journal.expire(now);
        }
        self.flush(&mut s.journal, committed)?;
        if let Some(window) = delivery {
            let now = reading(local_time(self)?)?;
            if window.advance(now).is_none() {
                s.journal.expire(now);
                self.flush(&mut s.journal, committed)?;
                return Err(Stale);
            }
        }
        if s.pairing.used_previous {
            s.check_previous(reading(local_time(self)?)?)?;
        }
        Ok(output)
    }
}

impl Session {
    fn selected_window(&self) -> Option<crate::deferred::Window> {
        let id = self.pairing.ready().ok()?.relationship.as_bytes();
        Some(self.journal.active(id).ok()?.live.as_ref()?.window)
    }

    pub(crate) fn deselect(&mut self) {
        self.pairing = Pairing::default();
        self.operation = Operation::None;
    }

    pub(crate) fn restore(&mut self, e: &TrialExchange, id: &[u8]) -> Result<TrialResume> {
        self.deselect();
        let profile = self.journal.profile.as_ref().ok_or(Stale)?;
        self.pairing.attach(
            profile,
            &e.callback(|n| n.keys())?,
            &e.callback(|n| n.management_keys())?,
        )?;
        let pin = self.journal.active(id)?;
        self.pairing.restore(pin)?;
        self.pairing.bind_link(&self.journal)?;
        let mut resume = TrialResume {
            contact: self.contact().ok_or(Rejected)?,
            pending: false,
            outgoing: None,
            review: None,
            reply: None,
        };
        let Some(live) = &pin.live else {
            return Ok(resume);
        };
        let start = start_time(live);
        let now = local_time(e)?;
        if live.window.advance(reading(now)?).is_none() {
            return Err(Stale);
        }
        match live.status {
            TrialStatus::Pending | TrialStatus::Reviewing => {
                let outbound = live.status == TrialStatus::Pending;
                let mut request = self.restore_request(e, &live.content, outbound, start)?;
                if !live.window.matches(&request.get().request)? {
                    return Err(Rejected);
                }
                request.check_deadline(now)?;
                self.pairing.used_previous = pin.rotation.retired_operation(&live.content);
                if outbound {
                    self.operation = Operation::Pending(Box::new(request));
                    resume.pending = true;
                    if !self.pairing.used_previous {
                        resume.outgoing = Some(live.packet.clone());
                    }
                } else {
                    resume.review = Some(self.prepare(e, request, now)?);
                }
            }
            TrialStatus::Approved | TrialStatus::Declined => {
                resume.reply = Some(live.packet.clone());
            }
            _ => return Err(Rejected),
        }
        Ok(resume)
    }
}

impl Pin {
    /// The hash of the first identity state of the peer. A contact without a
    /// pairing in person has the hash of its transcript.
    fn first_state(&self, peer: &Card) -> Result<Vec<u8>> {
        if self.met.is_none() {
            return Ok(self.head.to_vec());
        }
        let state = meeting::identity_state(&meeting::core(peer)?)?;
        Ok(state.hash(meeting::DOMAIN)?.as_bytes().to_vec())
    }

    pub(crate) fn contact(&self, journal: &Journal) -> Result<TrialContact> {
        let head = journal.link_head(self.device)?;
        let peer = Card::read(&self.peer)?;
        Ok(TrialContact {
            biometric_key: TrialPeerKey::from(&self.biometric),
            local_alias: journal.aliases.get(&self.id).cloned(),
            remote: self.remote.clone(),
            device_id: fingerprint(peer.device.as_bytes()),
            device_name: peer.name.as_str().to_owned(),
            relationship_id: self.id.to_vec(),
            trust_version: head.map_or(1, |h| h.version.get()),
            trust_hash: match head {
                Some(head) => head.state_hash.as_bytes().to_vec(),
                None => self.first_state(&peer)?,
            },
        })
    }
}

#[uniffi::export]
impl TrialExchange {
    /// Opens an authenticated store and checks the native signing keys.
    ///
    /// # Errors
    ///
    /// Rejects a malformed snapshot, unavailable clock, or a changed local identity.
    #[uniffi::constructor]
    pub fn persistent(
        native: Box<dyn TrialNative>,
        authorization_prompts: u8,
        store: Box<dyn TrialStore>,
    ) -> Result<Self> {
        guard(move || {
            let mut exchange = Self::new(native, authorization_prompts)?;
            let boot = store.boot_id()?;
            if boot.is_empty() || boot.len() > 256 {
                return Err(Rejected);
            }
            exchange.boot = *digest(boot.as_bytes()).first_chunk().ok_or(Rejected)?;
            let mut journal = Journal::read(Zeroizing::new(store.load()?))?;
            if let Some(profile) = &journal.profile {
                let keys = exchange.callback(|n| n.keys())?;
                let management = exchange.callback(|n| n.management_keys())?;
                Pairing::default().attach(profile, &keys, &management)?;
                if journal.outdated {
                    journal = crate::archive::retire(journal, &keys, &management)?;
                }
            }
            let session = exchange
                .session
                .get_mut()
                .map_err(|_| InternalFailure)?
                .as_mut()
                .ok_or(Stale)?;
            session.first_approval = journal.approved;
            session.journal = journal;
            exchange.store = Some(store);
            Ok(exchange)
        })
    }

    /// Whether this device has an identity for a portable self-revocation.
    /// Local distrust of the last contact does not retire the local identity.
    ///
    /// # Errors
    ///
    /// Fails on lock or stale storage.
    pub fn has_identity(&self) -> Result<bool> {
        self.run(|s| Ok(s.journal.profile.is_some()))
    }

    /// Lists previously verified active devices.
    ///
    /// # Errors
    ///
    /// Fails on lock, stale storage or invalid pins.
    pub fn contacts(&self) -> Result<Vec<TrialContact>> {
        self.run(|s| {
            s.journal
                .pins
                .iter()
                .filter(|p| !p.revoked)
                .map(|p| p.contact(&s.journal))
                .collect()
        })
    }

    /// Changes a private display label. Pass no label to remove it.
    ///
    /// # Errors
    ///
    /// Rejects unknown and revoked contacts, invalid names and failed commits.
    pub fn set_contact_alias(&self, relationship_id: Vec<u8>, alias: Option<String>) -> Result<()> {
        self.run(move |s| {
            let id = s.journal.active(&relationship_id)?.id;
            if let Some(text) = alias {
                crate::name::check(&text)?;
                s.journal.aliases.insert(id, text);
            } else {
                s.journal.aliases.remove(&id);
            }
            Ok(())
        })
    }

    /// Stops the expectation of the biometric key of a contact (ADR-054). An
    /// approval with the ordinary key then needs no attention. This sends
    /// nothing, and the next pairing sets the expectation again.
    ///
    /// # Errors
    ///
    /// Rejects unknown and revoked contacts, a contact without a biometric key
    /// and failed commits.
    pub fn stop_expecting_biometric_key(&self, relationship_id: Vec<u8>) -> Result<()> {
        self.run(move |s| {
            let id = s.journal.active(&relationship_id)?.id;
            let pin = s.journal.pins.iter_mut().find(|pin| pin.id == id);
            let pin = pin.filter(|pin| pin.biometric.peer.is_some());
            pin.ok_or(Rejected)?.biometric.ignored = true;
            Ok(())
        })
    }

    /// Selects a contact and restores the committed request or reply.
    ///
    /// # Errors
    ///
    /// Rejects an unknown or revoked contact, or inconsistent state.
    pub fn select(&self, relationship_id: Vec<u8>) -> Result<TrialResume> {
        self.run(move |s| s.restore(self, &relationship_id))
    }

    /// Returns the exact bytes that the selected contact can still receive: the
    /// pending request or the committed reply. Returns nothing after the
    /// deadline, a cancellation or a key change. A transfer in parts uses this
    /// between the parts.
    ///
    /// # Errors
    ///
    /// Fails on a lock or stale storage.
    pub fn handoff(&self) -> Result<Option<Vec<u8>>> {
        self.run(|s| {
            let Ok(pair) = s.pairing.ready() else {
                return Ok(None);
            };
            let pin = s.journal.active(pair.relationship.as_bytes())?;
            Ok(pin.live.as_ref().and_then(|live| {
                let current = match live.status {
                    TrialStatus::Pending => !pin.rotation.retired_operation(&live.content),
                    TrialStatus::Approved | TrialStatus::Declined => true,
                    _ => false,
                };
                current.then(|| live.packet.clone())
            }))
        })
    }

    /// Leaves the selected contact. Its pending operation stays in the journal.
    ///
    /// # Errors
    ///
    /// Fails when the exchange cannot access the store.
    pub fn begin_pairing(&self) -> Result<()> {
        self.run(|s| {
            s.deselect();
            Ok(())
        })
    }

    /// Cancels the selected operation locally. A delayed response cannot reopen it.
    ///
    /// # Errors
    ///
    /// Fails if there is no pending request or review.
    pub fn cancel_pending(&self) -> Result<()> {
        self.run(|s| {
            let id = s.pairing.ready()?.relationship.as_bytes();
            s.journal.finish(id, TrialStatus::Cancelled, None)?;
            s.operation = Operation::None;
            Ok(())
        })
    }

    /// Returns newest first, with the exact display terms during retention.
    ///
    /// # Errors
    ///
    /// Fails on a lock or invalid state.
    pub fn history(&self) -> Result<Vec<TrialHistory>> {
        self.run(|s| s.journal.history())
    }

    /// Deletes completed history. Keeps the replay index, open operations and revoked pins.
    ///
    /// # Errors
    ///
    /// Fails if the change cannot be committed.
    pub fn clear_history(&self) -> Result<()> {
        self.run(|s| {
            s.journal.rows.retain(|r| r.status.open());
            Ok(())
        })
    }
}

impl Session {
    fn refresh(&mut self, now: pact_trust::Reading) -> Result<()> {
        if let Ok(pair) = self.pairing.ready()
            && self
                .journal
                .active(pair.relationship.as_bytes())?
                .rotation
                .blocked()
        {
            self.deselect();
        }
        self.journal.expire(now);
        self.journal.tick_rotation(now)?;
        crate::archive::expire(&mut self.journal, now.utc)?;
        if let Ok(pair) = self.pairing.ready()
            && self
                .journal
                .active(pair.relationship.as_bytes())?
                .live
                .is_none()
        {
            self.operation = Operation::None;
        }
        Ok(())
    }
}

impl Journal {
    pub(crate) fn history(&self) -> Result<Vec<TrialHistory>> {
        self.rows
            .iter()
            .rev()
            .cloned()
            .map(|mut row| {
                row.display_terms()?;
                Ok(row)
            })
            .collect()
    }
}

fn start_time(live: &crate::journal::Live) -> LocalTime {
    LocalTime {
        utc: UtcTime::from_unix_epoch(Duration::from_millis(live.window.start.utc)),
        elapsed: MonotonicTime::from_origin(Duration::from_millis(live.window.start.elapsed)),
        boot: Some(live.window.start.boot),
    }
}
