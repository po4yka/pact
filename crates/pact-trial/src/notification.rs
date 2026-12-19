// SPDX-License-Identifier: MPL-2.0

use crate::{
    TrialError::Stale, TrialExchange, TrialStatus, error::Result, identity::Card, journal::Journal,
    pairing::fingerprint,
};
use pact_crypto::portable;
use zeroize::Zeroizing;

/// A private code for a direct scan. Only the independent tag can leave Pact for `CloudKit`.
#[derive(uniffi::Record)]
pub struct TrialNotificationInvitation {
    /// Show this code only to the paired device.
    pub code: String,
    /// Query the public database for this tag.
    pub tag: String,
}

fn prefix(journal: &Journal, relationship: &[u8], receiving: bool) -> Result<String> {
    let pin = journal.active(relationship)?;
    let local = Card::read(&journal.profile.as_ref().ok_or(Stale)?.card)?;
    let lower = local.device.as_bytes() < pin.device.as_bytes();
    let side = u8::from(lower == receiving);
    let channel = fingerprint(&pin.id).replace(' ', "");
    Ok(format!("pact-alert1:{side}:{channel}:"))
}

#[uniffi::export]
impl TrialExchange {
    /// Creates an unrelated random tag for one direction of one verified relationship.
    ///
    /// # Errors
    /// Rejects an inactive pairing, a locked store or unavailable system entropy.
    pub fn notification_invitation(
        &self,
        relationship_id: Vec<u8>,
    ) -> Result<TrialNotificationInvitation> {
        self.run(move |session| {
            let start = prefix(&session.journal, &relationship_id, true)?;
            let tag = portable::present(&portable::generate()?)?;
            Ok(TrialNotificationInvitation {
                code: start + &tag,
                tag,
            })
        })
    }

    /// Checks a peer's in-person code at setup and again before a push.
    /// At delivery the exact committed request must still be pending.
    ///
    /// # Errors
    /// Rejects a locked session, inconsistent storage or a clock failure.
    pub fn notification_tag(
        &self,
        relationship_id: Vec<u8>,
        code: String,
        pending_packet: Option<Vec<u8>>,
    ) -> Result<Option<String>> {
        let code = Zeroizing::new(code);
        self.run(move |session| {
            let journal = &session.journal;
            let Ok(pin) = journal.active(&relationship_id) else {
                return Ok(None);
            };
            if let Some(packet) = pending_packet
                && !pin.live.as_ref().is_some_and(|live| {
                    live.status == TrialStatus::Pending && live.packet == packet
                })
            {
                return Ok(None);
            }
            let start = prefix(journal, &relationship_id, false)?;
            let Some(tag) = code.strip_prefix(&start) else {
                return Ok(None);
            };
            if tag.len() != 64 || portable::parse(tag.to_owned()).is_err() {
                return Ok(None);
            }
            Ok(Some(tag.to_owned()))
        })
    }
}
