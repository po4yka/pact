// SPDX-License-Identifier: MPL-2.0

//! The recovery key archive of docs/VAULT-AND-ARCHIVE.md. Imported data never enters the pin set.

mod envelope;
mod records;
mod replacement;
pub use replacement::TrialReplacement;

use crate::{
    TrialError::{Cancelled, InternalFailure, OutcomeUnknown, Rejected, Stale},
    TrialExchange, TrialHistory, capsule,
    error::Result,
    exchange::guard,
    identity::Card,
    journal::{Journal, Profile, reading},
    name,
    signer::local_time,
};
use pact_crypto::{portable, secret::SecretBytes};
use records::Records;
use std::sync::{
    Arc, Mutex,
    atomic::{AtomicBool, Ordering},
};
use zeroize::{Zeroize, Zeroizing};

#[cfg(test)]
pub(crate) use envelope::seal as seal_test_records;

/// An unverified entry that requires fresh in-person pairing.
#[derive(uniffi::Record)]
pub struct TrialRecoveredContact {
    /// Historical device fingerprint. It cannot select a route.
    pub device_id: String,
    /// Name as it appeared on the archived device.
    pub device_name: String,
    /// Whether the device had been blocked before export.
    pub revoked: bool,
}

/// Historical evidence separate from this installation's active contacts.
#[derive(uniffi::Record)]
pub struct TrialRecovery {
    /// Restored contact descriptions.
    pub contacts: Vec<TrialRecoveredContact>,
    /// Completed operations without relationship identifiers.
    pub history: Vec<TrialHistory>,
    /// The archived feedback setting, if present.
    pub haptics: Option<bool>,
}

pub(crate) fn validate(bytes: &[u8]) -> Result<()> {
    Records::read(bytes).map(drop)
}

/// A sealed archive with a single-use recovery key held by Rust.
#[derive(uniffi::Object)]
pub struct TrialArchive {
    file: Vec<u8>,
    key: Mutex<Option<SecretBytes>>,
    closed: Arc<AtomicBool>,
}

#[uniffi::export]
impl TrialArchive {
    /// Returns only the authenticated ciphertext and public header.
    ///
    /// # Errors
    /// A closed session cannot start another save.
    pub fn file(&self) -> Result<Vec<u8>> {
        guard(|| {
            if self.closed.load(Ordering::Acquire) {
                return Err(Cancelled);
            }
            Ok(self.file.clone())
        })
    }

    /// Shows the key once, separately from the file. Never log the returned text.
    ///
    /// # Errors
    /// Rejects a closed exchange or a repeated read.
    pub fn take_recovery_key(&self) -> Result<String> {
        guard(|| {
            let key = self
                .key
                .lock()
                .map_err(|_| InternalFailure)?
                .take()
                .ok_or(Stale)?;
            if self.closed.load(Ordering::Acquire) {
                return Err(Cancelled);
            }
            Ok(portable::present(&key)?)
        })
    }
}

/// Validates the entire envelope before a key prompt. No data is accepted here.
///
/// # Errors
/// Refuses password mode, unknown versions, unsupported algorithms or malformed files.
#[uniffi::export]
pub fn trial_check_archive(file: Vec<u8>) -> Result<()> {
    guard(move || envelope::Envelope::read(&file).map(drop))
}

fn restored(journal: &Journal) -> Result<Records> {
    if journal.restored.is_empty() {
        Ok(Records::default())
    } else {
        Records::read(&journal.restored)
    }
}

/// Purge expired terms even when the owner never visits the recovery screen.
pub(crate) fn expire(journal: &mut Journal, now: u64) -> Result<()> {
    if !journal.restored.is_empty() {
        let mut data = restored(journal)?;
        if data.expire(now) {
            journal.restored.zeroize();
            journal.restored = data.encode()?;
        }
    }
    Ok(())
}

/// Replaces a journal with contacts of an earlier pairing. No contact, key
/// route or signature stays active, but a blocked device stays blocked.
/// The contacts and decisions become restored data. The next transaction
/// commits the result over the old bytes.
pub(crate) fn retire(
    mut old: Journal,
    keys: &crate::TrialPublicKeys,
    management: &crate::TrialPublicKeys,
) -> Result<Journal> {
    for row in old.rows.iter_mut().filter(|row| row.status.open()) {
        row.status = crate::TrialStatus::Cancelled;
    }
    let card = Card::read(&old.profile.as_ref().ok_or(Rejected)?.card)?;
    let mut records = restored(&old)?;
    records.retire(&old)?;
    let mut pins = std::mem::take(&mut old.pins);
    pins.retain(|pin| pin.revoked);
    for pin in &mut pins {
        pin.evidence.clear();
    }
    let reserved = pins
        .len()
        .saturating_add(1)
        .saturating_mul(24_000)
        .saturating_add(old.used.len().saturating_mul(34));
    let seed = capsule::generate()?;
    let (_, public) = capsule::derive(&seed);
    Ok(Journal {
        profile: Some(Profile {
            card: Card::make(keys, management, &public, &card.name)?,
            seed,
        }),
        pins,
        approved: old.approved,
        restored: records.fit(crate::journal::LIMIT.saturating_sub(reserved))?,
        original: std::mem::take(&mut old.original),
        used: std::mem::take(&mut old.used),
        ..Journal::default()
    })
}

#[uniffi::export]
impl TrialExchange {
    /// Exports completed history, settings and contact descriptions after explicit consent.
    ///
    /// # Errors
    /// Fails on invalid state, size limits, entropy failure, lock or a stale journal.
    pub fn export_archive(&self, haptics: bool) -> Result<TrialArchive> {
        self.run(|s| {
            if self.store.is_none() || s.journal.profile.is_none() {
                return Err(Stale);
            }
            let mut records = restored(&s.journal)?;
            records.include(&s.journal, haptics)?;
            records.expire(reading(local_time(self)?)?.utc);
            let plaintext = records.encode()?;
            if plaintext.len() > crate::journal::LIMIT.saturating_sub(8192) {
                return Err(crate::TrialError::Unavailable);
            }
            let key = portable::generate()?;
            Ok(TrialArchive {
                file: envelope::seal(&key, &plaintext)?,
                key: Mutex::new(Some(key)),
                closed: Arc::clone(&self.closed),
            })
        })
    }

    /// Restores all records together under a newly created local identity.
    /// The original device cannot authorize actions on this installation.
    ///
    /// # Errors
    /// Rejects an existing identity, wrong key, invalid records or failed commit.
    pub fn restore_archive(
        &self,
        file: Vec<u8>,
        recovery_key: String,
        device_name: String,
    ) -> Result<TrialRecovery> {
        let recovery_key = Zeroizing::new(recovery_key);
        self.run(move |s| {
            if self.store.is_none() || s.journal.profile.is_some() || !s.journal.original.is_empty()
            {
                return Err(Stale);
            }
            let envelope = envelope::Envelope::read(&file)?;
            let mut key_text = recovery_key;
            let key = portable::parse(std::mem::take(&mut *key_text))?;
            let mut records = Records::read(&envelope.open(&key)?)?;
            let name = name::normalize(&device_name).ok_or(Rejected)?;
            s.offer(self, &name::check(&name)?)?;
            s.deselect();
            records.expire(reading(local_time(self)?)?.utc);
            s.journal.restored = records.encode()?;
            replacement::check_replacement(&s.journal)?;
            Ok(())
        })?;
        self.recovered_data().map_err(|_| OutcomeUnknown)
    }

    /// Reads historical data without selecting a contact or granting authority.
    ///
    /// # Errors
    /// Fails on storage, clock or session errors.
    pub fn recovered_data(&self) -> Result<TrialRecovery> {
        self.run(|s| {
            expire(&mut s.journal, reading(local_time(self)?)?.utc)?;
            restored(&s.journal)?.display()
        })
    }

    /// Removes all imported records and leaves paired contacts intact.
    ///
    /// # Errors
    /// Fails on storage, clock or session errors.
    pub fn clear_recovered_data(&self) -> Result<()> {
        self.run(|s| {
            s.journal.restored.zeroize();
            Ok(())
        })
    }
}
