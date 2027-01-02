// SPDX-License-Identifier: MPL-2.0

//! Remote contact checks in persistent trial sessions. No carrier grants trust.

mod flow;
mod wait;
mod wire;

pub use wait::TrialRequestAccess;
pub(crate) use wait::Wait;

use crate::{
    TrialError::{Rejected, Stale},
    TrialExchange, TrialManagement,
    deferred::clock_moved,
    devices::proof::Authorization,
    error::Result,
    identity::{Card, read_side, side},
    journal::{Id, Journal, Secret, reading},
    name,
    pairing::{Pairing, fingerprint},
    signer::local_time,
};
use pact_crypto::vault::{SystemEntropy, digest};
use wire::{ANSWER, DAY, ENDORSED, File, OFFER, Pending, read, witnesses};

/// An explicit step. Only Sign and Endorse can prompt for signatures.
#[derive(Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum TrialRemoteAction {
    /// Resume the current invitation.
    Resume,
    /// Issue a new invitation.
    Create,
    /// Import an invitation, answer, introduction, or signed receipt.
    Open,
    /// Compare the complete peer code from an independently checked channel.
    Compare,
    /// Preview both local pins before endorsing them.
    Preview,
    /// Endorse exactly the reviewed file.
    Endorse,
    /// Use the selected in-person witness.
    Delegate,
    /// Confirm the displayed peer and sign the transcript.
    Sign,
    /// Forget the pending session, leaving saved contacts intact.
    Close,
    /// Remember the local delivery and verification choices.
    Plan,
    /// The recipient explicitly advances from reply delivery to verification.
    ReplySent,
}

/// The local record of a completed remote check. It grants no other privileges.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct TrialRemoteVerification {
    /// User-selected channel or the name and fingerprint of the witness.
    pub method: String,
    /// Local time of acceptance of the peer receipt in UTC milliseconds.
    pub verified_millis: u64,
}

/// Only committed public data. The codes are directional.
#[derive(Default, uniffi::Record)]
pub struct TrialRemoteView {
    /// Empty, offer, reply, first, introduction, second, confirm, receipt, saved, preview, endorsed or expired.
    pub stage: String,
    /// Local routing hints. Never sent on the wire or used as authentication.
    pub delivery: String,
    /// Planned independent chat or the witness path.
    pub verification: String,
    /// Eligible local relationships. The core checks eligibility again on import.
    pub witnesses: Vec<Vec<u8>>,
    /// Display name and fingerprint, or both verified contacts in a witness preview.
    pub peer: String,
    /// Current packet for the other participant.
    pub packet: Vec<u8>,
    /// Request for an independent witness.
    pub reference: Vec<u8>,
    /// Send this text only through a separate verified channel.
    pub code: String,
    /// User-declared channel or verified witness fingerprint.
    pub method: String,
    /// Absolute UTC deadline in milliseconds.
    pub expires: u64,
}

pub(crate) fn involves(snapshot: &[u8], peer: &[u8], id: &[u8]) -> Result<bool> {
    let p = Pending::load(snapshot)?;
    let bytes = if p.initiator { &p.answer } else { &p.offer };
    Ok(
        p.witness == id
            || (!bytes.is_empty() && read_side(read(bytes, p.last)?.content)?.0 == peer),
    )
}

fn now(e: &TrialExchange) -> Result<u64> {
    Ok(reading(local_time(e)?)?.utc)
}

fn attach(e: &TrialExchange, j: &Journal) -> Result<Pairing> {
    let mut pair = Pairing::default();
    pair.attach(
        j.profile.as_ref().ok_or(Stale)?,
        &e.callback(|n| n.keys())?,
        &e.callback(|n| n.management_keys())?,
    )?;
    Ok(pair)
}

fn device(e: &TrialExchange, j: &mut Journal, device_name: &str) -> Result<Vec<u8>> {
    Pairing::default().offer(e, &name::check(device_name)?, &mut j.profile)
}

fn start(
    e: &TrialExchange,
    j: &mut Journal,
    input: &[u8],
    device_name: &str,
    time: u64,
) -> Result<Pending> {
    let mut p = Pending {
        last: time,
        ..Pending::default()
    };
    let card = device(e, j, device_name)?;
    let local = side(&card, e.own_biometric()?.as_ref())?;
    if input.is_empty() {
        p.initiator = true;
        p.offer = File {
            kind: OFFER,
            id: SystemEntropy::public_bytes()?,
            expires: time.checked_add(DAY).ok_or(Stale)?,
            parent: &[],
            content: &local,
        }
        .encode()?;
    } else {
        let f = read(input, time)?;
        if f.kind != OFFER || !f.parent.is_empty() {
            return Err(Rejected);
        }
        p.offer = input.to_vec();
        p.answer = File {
            kind: ANSWER,
            id: SystemEntropy::public_bytes()?,
            expires: f.expires,
            parent: &digest(input),
            content: &local,
        }
        .encode()?;
    }
    let offer = read(&p.offer, time)?;
    if !j.seen.insert((offer.id, offer.id)) {
        return Err(Stale);
    }
    Ok(p)
}

fn witness_view(
    j: &Journal,
    packet: &[u8],
    time: u64,
    auth: Option<&mut Authorization<'_>>,
) -> Result<TrialRemoteView> {
    let peer = witnesses(j, packet, time)?;
    let request = read(packet, time)?;
    let mut view = TrialRemoteView {
        peer,
        expires: request.expires,
        stage: "preview".into(),
        ..TrialRemoteView::default()
    };
    if let Some(auth) = auth {
        let card = Card::read(&j.profile.as_ref().ok_or(Stale)?.card)?;
        let signed = auth.sign(packet, true)?;
        wire::check_signature(&card, &signed, packet, true)?;
        view.packet = File {
            kind: ENDORSED,
            id: request.id,
            expires: request.expires,
            parent: &card.hash,
            content: &signed,
        }
        .encode()?;
        view.stage = "endorsed".into();
    }
    Ok(view)
}

struct Command<'a> {
    action: TrialRemoteAction,
    input: &'a [u8],
    text: &'a str,
    witness: &'a [u8],
    signer: &'a dyn TrialManagement,
}

#[uniffi::export]
impl TrialExchange {
    /// Directory hint without exporting any packet or changing a pending exchange.
    ///
    /// # Errors
    /// A locked or unreadable journal cannot supply progress.
    pub fn remote_stage(&self) -> Result<String> {
        self.run(|s| stage(self, &s.journal))
    }

    /// Applies one user action to the encrypted journal. The witness id is local.
    ///
    /// # Errors
    /// Rejects an expired, reflected, mismatched or out-of-order packet, unknown
    /// channel, stale witness, failed authorization or failed publication.
    pub fn remote_pair(
        &self,
        action: TrialRemoteAction,
        input: Vec<u8>,
        text: String,
        witness: Vec<u8>,
        signer: Box<dyn TrialManagement>,
    ) -> Result<TrialRemoteView> {
        use TrialRemoteAction as Act;
        self.run(move |s| {
            if self.store.is_none() || input.len() > 32768 || text.len() > 256 || witness.len() > 32
            {
                return Err(Rejected);
            }
            let time = now(self)?;
            let j = &mut s.journal;
            if matches!(action, Act::Preview | Act::Endorse) {
                let mut auth = Authorization::new(self, signer.as_ref(), &j.original)?;
                let view = witness_view(
                    j,
                    &input,
                    time,
                    (action == Act::Endorse).then_some(&mut auth),
                )?;
                if now(self)? >= view.expires {
                    return Err(Stale);
                }
                return Ok(view);
            }
            if action == Act::Close {
                j.remote = Secret::default();
                return Ok(TrialRemoteView::default());
            }
            let command = Command {
                action,
                input: &input,
                text: &text,
                witness: &witness,
                signer: signer.as_ref(),
            };
            command.apply(self, j, time)
        })
    }
}

impl Command<'_> {
    fn apply(mut self, e: &TrialExchange, j: &mut Journal, time: u64) -> Result<TrialRemoteView> {
        use TrialRemoteAction as Act;
        let Self {
            action,
            input,
            text,
            ..
        } = self;
        let mut pending = if j.remote.is_empty() {
            match action {
                Act::Resume => return Ok(TrialRemoteView::default()),
                Act::Create if input.is_empty() => start(e, j, &[], text, time)?,
                Act::Open if !input.is_empty() => start(e, j, input, text, time)?,
                _ => return Err(Stale),
            }
        } else {
            let p = Pending::load(&j.remote)?;
            if time < p.last || read(&p.offer, time).is_err() {
                j.remote = Secret::default();
                return Ok(TrialRemoteView {
                    stage: "expired".into(),
                    ..TrialRemoteView::default()
                });
            }
            if action == Act::Create {
                return Err(Stale);
            }
            p
        };
        if j.remote.is_empty() {
            self.action = Act::Resume;
        }
        if matches!(action, Act::Plan | Act::ReplySent) {
            pending.choose(action, text, input)?;
            self.action = Act::Resume;
        }
        let mut view = pending.process(e, j, &self, time)?;
        view.add_local_choices(&pending, j)?;
        pending.last = now(e)?;
        if pending.last < time || pending.last >= view.expires {
            return Err(Stale);
        }
        j.remote = pending.store()?;
        Ok(view)
    }
}

impl TrialRemoteView {
    fn add_local_choices(&mut self, pending: &Pending, j: &Journal) -> Result<()> {
        self.delivery.clone_from(&pending.delivery);
        self.verification.clone_from(&pending.verification);
        if !pending.delivery.is_empty() {
            self.stage = pending.screen().into();
        }
        if self.stage == "first" || self.stage == "plan" {
            let local = j.local_card()?.device;
            self.witnesses = j
                .pins
                .iter()
                .filter(|p| {
                    !p.revoked
                        && p.remote.is_none()
                        && !j.introductions.was_introduced(&p.id)
                        && j.check_operation(local, p.device, false).is_ok()
                })
                .map(|p| p.id.to_vec())
                .collect();
        }
        Ok(())
    }
}

pub(crate) fn stage(exchange: &TrialExchange, journal: &Journal) -> Result<String> {
    if journal.remote.is_empty() {
        return Ok(String::new());
    }
    let pending = Pending::load(&journal.remote)?;
    let time = now(exchange)?;
    if time < pending.last || read(&pending.offer, time).is_err() {
        return Ok("expired".into());
    }
    Ok(pending.screen().into())
}

pub(crate) fn resumable(exchange: &TrialExchange, journal: &mut Journal) -> Result<bool> {
    if journal.remote.is_empty() {
        return Ok(false);
    }
    let mut pending = Pending::load(&journal.remote)?;
    if pending.finished {
        return Ok(false);
    }
    let time = now(exchange)?;
    if time < pending.last || read(&pending.offer, time).is_err() {
        journal.remote = Secret::default();
        return Ok(false);
    }
    if clock_moved(pending.last, time) {
        pending.last = time;
        journal.remote = pending.store()?;
    }
    Ok(true)
}
