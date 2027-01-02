// SPDX-License-Identifier: MPL-2.0

//! The trust store of the release: it verifies pairings, trust events and self-revocations (`protocol/schemas/trust.md`) and commits them in the encrypted journal.
//!
//! Each function reads the stored trust, decides and commits in one transaction of the vault. The same transaction changes the access of each contact, so that the journal refuses a request or an answer that the trust does not permit. After a restart, [`read`] makes the same trust from the stored bytes.
//!
//! No function opens a capsule. The caller gives the clear content that `Vault::receive` returned.

use pact_trust::{
    DeviceKeyBundle, Domain, Envelope, Identity, Pin, Received, SelfRevocation, Share, Standing,
    TrustBook,
};
use pact_types::{Endpoint, ErrorCategory, KeyBundleHash, RelationshipId, TrustStateHash};
use pact_vault::{
    Vault,
    journal::{Access, Contact, Entry, Journal, TrustChange},
};
use zeroize::Zeroizing;

use crate::{Intent, admission, binding::Responder, pairing::Party};

const DOMAIN: Domain = Domain::PRODUCTION;
/// The head of an opened capsule adds two bytes to the envelope.
const MAX_INPUT: usize = Envelope::MAX_LEN + 2;
/// One contact cannot take the space of the others. The bytes do not include the cores of admitted devices and the trust changes.
const MAX_CONTACT: Share = Share {
    bytes: 300_000,
    entries: 128,
};

type Result<T> = core::result::Result<T, ErrorCategory>;

/// Makes the stored trust from the journal. It verifies each stored signature again.
///
/// # Errors
///
/// [`ErrorCategory::StorageFailure`] if a stored record is not valid.
pub fn read(journal: &Journal) -> Result<TrustBook> {
    TrustBook::replay(journal.trust_records()).map_err(|_| ErrorCategory::StorageFailure)
}

/// Stores the own identity. A repeated call with the same values changes nothing.
///
/// # Errors
///
/// [`ErrorCategory::MalformedInput`] if the identity does not name this device, and the errors of [`TrustBook::pin`] and [`Vault::update_trust`].
pub fn store_own(vault: &Vault, identity: Pin, now: u64) -> Result<()> {
    let device = identity.own.ok_or(ErrorCategory::MalformedInput)?;
    vault.update_trust(device.as_bytes(), now, |journal| {
        let mut book = read(journal)?;
        let record = book.pin(identity)?;
        Ok(vec![(entries(journal, &book, record, None)?, ())])
    })
}

/// Stores a contact, or a further device of a stored contact. The caller MUST complete the pairing with this peer first. A waiting self-revocation of the device applies before the relationship can carry a request. A repeated call with the same values changes nothing.
///
/// # Errors
///
/// [`ErrorCategory::MalformedInput`] for a peer of a different label domain, and the errors of [`TrustBook::pin`] and [`Vault::update_trust`].
pub fn store_contact(
    vault: &Vault,
    peer: &Party,
    relationship: RelationshipId,
    label: &str,
    now: u64,
) -> Result<()> {
    if peer.domain() != DOMAIN {
        return Err(ErrorCategory::MalformedInput);
    }
    let pin = Pin {
        own: None,
        member: peer.offer().member,
        policy: peer.policy(),
        state: peer.state().clone(),
        cores: vec![peer.bundle().clone()],
    };
    let contact = Contact {
        relationship,
        device: peer.bundle().device,
        pin: peer.offer().bundle,
        label: Zeroizing::new(label.to_owned()),
        head: peer.head().state_hash,
    };
    vault.update_trust(peer.offer().bundle.as_bytes(), now, |journal| {
        let mut book = read(journal)?;
        let record = book.pin(pin)?;
        let stored = journal.contacts().any(|known| {
            let known = known.contact;
            (known.relationship, known.device, known.pin, &known.label)
                == (
                    contact.relationship,
                    contact.device,
                    contact.pin,
                    &contact.label,
                )
        });
        let contact = (!stored).then_some(contact);
        Ok(vec![(entries(journal, &book, record, contact)?, ())])
    })
}

/// Takes the bytes of an open trust event or of an open self-revocation, or the clear content of a capsule with a trust event. It verifies them completely and commits the result for the contact or for the own identity. The user must see each result except [`Received::Applied`] and [`Received::Duplicate`] as a trust that is not complete.
///
/// The result is [`Received::NoSpace`] if the journal or the share of the contact has no space for the record. An input that takes trust away, or that is above the share, then still suspends or ends each relationship that it concerns. Another input changes nothing. The caller must give the same bytes again when the journal has space, because each later event of this person is stale until then.
///
/// # Errors
///
/// The errors of [`TrustBook::receive`], [`pact_trust::Identity::accept`] and [`Vault::update_trust`]. An error changes no trust.
pub fn receive(vault: &Vault, input: &[u8], now: u64) -> Result<Received> {
    receive_within(vault, input, now, MAX_CONTACT)
}

fn receive_within(vault: &Vault, input: &[u8], now: u64, share: Share) -> Result<Received> {
    if input.len() > MAX_INPUT {
        return Err(ErrorCategory::MalformedInput);
    }
    vault.update_trust(input, now, |journal| {
        let stored = read(journal)?;
        let mut book = stored.clone();
        let (received, record) = book.receive(input, |member, others, proposal| {
            let other_person = |core: &DeviceKeyBundle| {
                others
                    .iter()
                    .any(|known| known.device == core.device || known.shares_key(core))
            };
            admission::check(DOMAIN, member, proposal, other_person).map(|(_, core)| core)
        })?;
        let mut updates = Vec::new();
        if !book.exceeds(&stored, share) {
            updates.push((entries(journal, &book, record, None)?, received));
        }
        let restrictions = restrictions(journal, stored, &book, share)?;
        updates.extend(restrictions.map(|update| (update, Received::NoSpace)));
        Ok(updates)
    })
}

/// Deletes a waiting self-revocation that the user selected from [`TrustBook::waiting`]. Returns false if it does not wait.
///
/// # Errors
///
/// The errors of [`Vault::update_trust`].
pub fn delete_waiting(vault: &Vault, revocation: &SelfRevocation, now: u64) -> Result<bool> {
    vault.update_trust(&revocation.encode()?, now, |journal| {
        let mut book = read(journal)?;
        let record = book.delete_waiting(revocation)?;
        let deleted = record.is_some();
        Ok(vec![(entries(journal, &book, record, None)?, deleted)])
    })
}

/// This device as the responder of a request. The epoch and the responder set hash come from the own stored bundle and never from the request.
///
/// # Errors
///
/// - [`ErrorCategory::StaleState`] if the own identity is not stored.
/// - [`ErrorCategory::InvalidEvidence`] if the own identity does not trust this device or does not permit it to approve this intent.
pub fn responder(book: &TrustBook, intent: &Intent) -> Result<Responder> {
    let (identity, device) = book.own().ok_or(ErrorCategory::StaleState)?;
    let (entry, core) = identity
        .state()
        .device(device)
        .and_then(|entry| identity.trusted(entry.bundle))
        .filter(|(entry, _)| entry.approval.permits(intent.type_value()))
        .ok_or(ErrorCategory::InvalidEvidence)?;
    let endpoint = Endpoint {
        device,
        epoch: core.epoch,
    };
    Responder::new(identity.member(), endpoint, entry.bundle)
}

/// The new trust record and contact, and the change of each contact whose trust head or access is not that of the book. The access never becomes less strict.
fn entries(
    journal: &Journal,
    book: &TrustBook,
    record: Option<Vec<u8>>,
    contact: Option<Contact>,
) -> Result<Vec<Entry>> {
    let mut contacts = relationships(journal);
    contacts.extend(
        contact
            .iter()
            .map(|new| (new.relationship, new.pin, new.head, Access::Active)),
    );
    let mut entries: Vec<_> = record
        .map(|record| Entry::Trust(Zeroizing::new(record)))
        .into_iter()
        .chain(contact.map(Entry::Pair))
        .collect();
    for (relationship, pin, previous, current) in contacts {
        let (head, standing) = book.relationship(pin)?;
        let head = head.unwrap_or(previous);
        let access = access(standing).max(current);
        if (head, access) != (previous, current) {
            entries.push(Entry::Change(TrustChange {
                relationship,
                previous,
                head,
                access,
            }));
        }
    }
    Ok(entries)
}

/// Two updates for an event whose record has no space, or that is above the share. The stored trust does not follow the event, so each relationship that it concerns is at most suspended, and a short record marks each person. The second update has only the marks with a reserve, which are those of a person with an active relationship that changes. Thus it always has space.
fn restrictions(
    journal: &Journal,
    mut stored: TrustBook,
    book: &TrustBook,
    share: Share,
) -> Result<[Vec<Entry>; 2]> {
    let marks = stored.fall_behind(book, share)?;
    let own = stored.own().map(|(identity, _)| identity.member());
    let mut reserved = Vec::new();
    let mut changes = Vec::new();
    for (relationship, pin, head, current) in relationships(journal) {
        let standing = stored.relationship(pin)?.1.max(book.relationship(pin)?.1);
        let access = access(standing);
        if access > current {
            changes.push((relationship, head, access));
            if current == Access::Active {
                reserved.extend(own);
                reserved.extend(stored.contact(pin).map(Identity::member));
            }
        }
    }
    let update = |each: bool| {
        let marks = marks
            .iter()
            .filter(|(member, _)| each || reserved.contains(member))
            .map(|(_, record)| Entry::Trust(Zeroizing::new(record.clone())));
        marks.chain(changes.iter().map(change)).collect()
    };
    Ok([update(true), update(false)])
}

fn change(&(relationship, head, access): &(RelationshipId, TrustStateHash, Access)) -> Entry {
    Entry::Change(TrustChange {
        relationship,
        previous: head,
        head,
        access,
    })
}

/// Each relationship that is not revoked, with the pin, the head and the access.
fn relationships(
    journal: &Journal,
) -> Vec<(RelationshipId, KeyBundleHash, TrustStateHash, Access)> {
    journal
        .contacts()
        .filter(|state| state.access != Access::Revoked)
        .map(|state| {
            let contact = state.contact;
            (contact.relationship, contact.pin, state.head, state.access)
        })
        .collect()
}

const fn access(standing: Standing) -> Access {
    match standing {
        Standing::Trusted => Access::Active,
        Standing::Suspended => Access::Suspended,
        Standing::Revoked => Access::Revoked,
    }
}

#[cfg(test)]
mod tests;
