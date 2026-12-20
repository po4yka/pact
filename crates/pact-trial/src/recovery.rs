// SPDX-License-Identifier: MPL-2.0

use crate::{TrialError::Rejected, TrialExchange, TrialStatus, error::Result};

/// A destination in the unlocked trial. It does not authorize an operation.
#[derive(Clone, Copy, PartialEq, Eq, Debug, uniffi::Enum)]
pub enum TrialRecoveryKind {
    /// Review the saved incoming request.
    Review,
    /// Only a response can use the old route.
    AwaitReply,
    /// Check the original request before another handoff.
    ResendRequest,
    /// Check the original signed answer before another handoff.
    ResendReply,
    /// Resume the current remote invitation.
    RemotePairing,
    /// Inspect a pending key generation or challenge.
    Rotation,
    /// Resume the introduction procedure.
    Introduction,
}

/// A recovery hint without terms, packets, keys or authority.
#[derive(uniffi::Record)]
pub struct TrialRecoveryTask {
    /// Pinned relationship. Empty for a directory-wide task.
    pub relationship_id: Vec<u8>,
    /// What to inspect after another check of the current state.
    pub kind: TrialRecoveryKind,
}

#[uniffi::export]
impl TrialExchange {
    /// Lists only live work after the normal clock and storage checks.
    /// The caller must reselect the relationship before any transfer.
    ///
    /// # Errors
    /// Fails on a lock, a stale journal or an invalid operation.
    pub fn recovery_tasks(&self) -> Result<Vec<TrialRecoveryTask>> {
        use TrialRecoveryKind as Kind;
        self.run(|s| {
            let journal = &mut s.journal;
            let mut tasks = Vec::new();
            let mut add = |kind, id: &[u8]| {
                tasks.push(TrialRecoveryTask {
                    relationship_id: id.to_vec(),
                    kind,
                });
            };
            if crate::remote::resumable(self, journal)? {
                add(Kind::RemotePairing, &[]);
            }
            if journal.introductions.pending_clock().is_some() {
                add(Kind::Introduction, &[]);
            }
            for pin in journal.pins.iter().filter(|p| !p.revoked) {
                if pin.rotation.blocked() {
                    add(Kind::Rotation, &pin.id);
                    continue;
                }
                let Some(live) = &pin.live else { continue };
                let kind = match live.status {
                    TrialStatus::Pending if pin.rotation.retired_operation(&live.content) => {
                        Kind::AwaitReply
                    }
                    TrialStatus::Pending => Kind::ResendRequest,
                    TrialStatus::Reviewing => Kind::Review,
                    TrialStatus::Approved | TrialStatus::Declined => Kind::ResendReply,
                    _ => return Err(Rejected),
                };
                add(kind, &pin.id);
            }
            Ok(tasks)
        })
    }
}
