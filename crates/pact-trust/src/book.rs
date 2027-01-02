// SPDX-License-Identifier: MPL-2.0

//! All trust that a release device stores: its own identity, each contact and the waiting self-revocations (`protocol/schemas/trust.md`). It does no input or output. The caller stores the record of each change in order, and [`TrustBook::replay`] makes the same book from the records.

use pact_codec::Reader;
use pact_types::{DeviceId, ErrorCategory, KeyBundleHash, MemberReference, TrustStateHash};

use crate::{
    DeviceKeyBundle, Domain, Envelope, Identity, IdentityPolicy, Outcome, Proposal, SelfRevocation,
    Standing, TrustState, WaitingRevocations,
};

mod record;

use record::{
    BEHIND, DELETION, EVENT, PIN, REVOCATION, optional, read_pin, write_behind, write_event,
    write_pin, write_revocation,
};

const DOMAIN: Domain = Domain::PRODUCTION;
/// The head of the content `[1, trust-event-envelope]` of an opened capsule.
const CAPSULE_EVENT: &[u8] = &[0x82, 1];

type Result<T> = core::result::Result<T, ErrorCategory>;

/// What a pairing proved about a person, or what this device knows about its own identity.
#[derive(Clone, Debug)]
pub struct Pin {
    /// This device, if the identity is its own.
    pub own: Option<DeviceId>,
    /// The person.
    pub member: MemberReference,
    /// The identity policy.
    pub policy: IdentityPolicy,
    /// The identity state.
    pub state: TrustState,
    /// The cores of devices that the state lists.
    pub cores: Vec<DeviceKeyBundle>,
}

/// The part of the store that the trust events of one contact can use.
#[derive(Clone, Copy, Debug)]
pub struct Share {
    /// The total length of the envelopes.
    pub bytes: usize,
    /// The entries: one for each event, and one for its change of each paired device.
    pub entries: usize,
}

/// What a trust event or a self-revocation did.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Received {
    /// The stored trust changed.
    Applied,
    /// The stored trust has this change already.
    Duplicate,
    /// Two events have the same preceding state. Nothing ends this condition.
    Conflict,
    /// The device cannot verify the event before it has the core of an endorsing device. Nothing changed.
    Unverifiable,
    /// No identity has the device of this self-revocation. The book keeps it and changes no trust.
    Waiting,
    /// As [`Self::Waiting`], but the list is full. The book does not keep the self-revocation.
    WaitingListFull,
    /// The input is valid, but its record has no space in the store. The store does not keep it. If it takes trust away, or if the contact used its [`Share`], the store suspends or ends the relationships that it concerns.
    NoSpace,
}

impl From<Outcome> for Received {
    fn from(outcome: Outcome) -> Self {
        match outcome {
            Outcome::Applied => Self::Applied,
            Outcome::Duplicate => Self::Duplicate,
            Outcome::Conflict => Self::Conflict,
            Outcome::Unverifiable => Self::Unverifiable,
        }
    }
}

/// The stored trust of one device. The mark of a self-revocation is on the bundle. If the policy of one person permits it, it has an effect for each person who claims that device.
#[derive(Clone, Debug, Default)]
pub struct TrustBook {
    own: Option<(MemberReference, DeviceId)>,
    identities: Vec<Identity>,
    /// The cores that a pairing proved, and the cores that the own identity started with. The evidence of an admission proves no encryption key to a contact, so an admitted core is not here before its device pairs.
    paired: Vec<(MemberReference, DeviceKeyBundle)>,
    waiting: WaitingRevocations,
}

impl TrustBook {
    /// Makes the book from its records. Each signature is verified again.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] if a record does not make the change that it made before.
    pub fn replay<'a>(records: impl IntoIterator<Item = &'a [u8]>) -> Result<Self> {
        let mut book = Self::default();
        for record in records {
            if book.repeat(record) != Ok(Some(record.to_vec())) {
                return Err(ErrorCategory::InvalidEvidence);
            }
        }
        Ok(book)
    }

    fn repeat(&mut self, record: &[u8]) -> Result<Option<Vec<u8>>> {
        let mut r = Reader::new(record);
        match (r.array_in(2..=6)?, r.uint()?) {
            (6, PIN) => self.pin(read_pin(r)?),
            (3, EVENT) => {
                let envelope = r.bytes(Envelope::MAX_LEN)?;
                let core = optional(&mut r, |r| {
                    DeviceKeyBundle::decode(r.bytes(DeviceKeyBundle::MAX_LEN)?)
                })?;
                r.finish()?;
                self.accept(envelope, |_, _, _| {
                    core.ok_or(ErrorCategory::InvalidEvidence)
                })
                .map(|(_, record)| record)
            }
            (2, kind @ (REVOCATION | DELETION)) => {
                let bytes = r.bytes(SelfRevocation::MAX_LEN)?;
                r.finish()?;
                let revocation = SelfRevocation::decode(DOMAIN, bytes)?;
                if kind == DELETION {
                    return self.delete_waiting(&revocation);
                }
                self.revoke(revocation).map(|(_, record)| record)
            }
            (2, BEHIND) => {
                let member = MemberReference::from_bytes(r.fixed()?);
                r.finish()?;
                self.set_behind(member)
            }
            _ => Err(ErrorCategory::MalformedInput),
        }
    }

    /// Stores an identity, or the core of a further paired device of a stored identity. Each waiting self-revocation of these cores applies at once. Returns the record, or none if the book has these cores.
    ///
    /// # Errors
    ///
    /// An error changes nothing.
    ///
    /// - [`ErrorCategory::StaleState`] if the book has a different state of this person, or a different own identity.
    /// - [`ErrorCategory::InvalidEvidence`] if the device of another person is in the state or has a key of these cores, if another person has a self-revocation mark for one of them, or if the core of this device is absent.
    /// - The errors of [`Identity::new`].
    pub fn pin(&mut self, pin: Pin) -> Result<Option<Vec<u8>>> {
        let record = write_pin(&pin)?;
        let own = pin.own.map(|device| (pin.member, device));
        self.check_persons(&pin)?;
        let mut next = self.clone();
        let stored = next
            .identities
            .iter_mut()
            .find(|identity| identity.member() == pin.member);
        if let Some(identity) = stored {
            if own != self.own.filter(|(member, _)| *member == pin.member)
                || pin.state != *identity.state()
                || pin.policy != identity.policy()
            {
                return Err(ErrorCategory::StaleState);
            }
            for core in &pin.cores {
                identity.add_core(core.clone(), &mut next.waiting)?;
            }
        } else {
            if self.own.is_some() && own.is_some() {
                return Err(ErrorCategory::StaleState);
            }
            next.identities.push(Identity::new(
                DOMAIN,
                pin.member,
                pin.policy,
                pin.state,
                pin.cores.clone(),
                &mut next.waiting,
            )?);
            next.own = self.own.or(own);
        }
        let known = next.paired.len();
        for core in pin.cores {
            let paired = (pin.member, core);
            if !next.paired.contains(&paired) {
                next.paired.push(paired);
            }
        }
        if next.paired.len() == known && next.identities.len() == self.identities.len() {
            return Ok(None);
        }
        *self = next;
        Ok(Some(record))
    }

    /// Refuses a paired device of another person, a device that another person marked, and an own identity without the core of this device.
    fn check_persons(&self, pin: &Pin) -> Result<()> {
        let other_person = self.paired.iter().any(|(member, known)| {
            *member != pin.member
                && (pin.state.device(known.device).is_some()
                    || pin.cores.iter().any(|core| core.shares_key(known)))
        });
        let no_own_core = pin
            .own
            .is_some_and(|own| !pin.cores.iter().any(|core| core.device == own));
        let marks = self.marks_of_others(pin.member);
        let marked = pin
            .cores
            .iter()
            .any(|core| marks.iter().any(|mark| core.hash(DOMAIN) == Ok(*mark)));
        if other_person || no_own_core || marked {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(())
    }

    fn marks_of_others(&self, member: MemberReference) -> Vec<KeyBundleHash> {
        self.identities
            .iter()
            .filter(|identity| identity.member() != member)
            .flat_map(|identity| identity.marks().iter().copied())
            .collect()
    }

    /// Takes the bytes of an open event envelope, the opened content of a capsule with a trust event, or the open form of a self-revocation. Returns the record if the caller must store one. `admit` checks the evidence of an admission: it gets the person, the paired cores of all other persons and the proposal, and returns the core of the new device.
    ///
    /// # Errors
    ///
    /// An error changes nothing.
    ///
    /// - [`ErrorCategory::MalformedInput`] if the bytes have no form of the registry.
    /// - [`ErrorCategory::StaleState`] if no identity has the preceding state of the event.
    /// - [`ErrorCategory::InvalidEvidence`] if a check fails.
    /// - The errors of `admit`.
    pub fn receive(
        &mut self,
        input: &[u8],
        admit: impl FnOnce(
            MemberReference,
            &[DeviceKeyBundle],
            &Proposal<'_>,
        ) -> Result<DeviceKeyBundle>,
    ) -> Result<(Received, Option<Vec<u8>>)> {
        if let Ok(revocation) = SelfRevocation::decode(DOMAIN, input) {
            return self.revoke(revocation);
        }
        self.accept(input.strip_prefix(CAPSULE_EVENT).unwrap_or(input), admit)
    }

    fn accept(
        &mut self,
        envelope: &[u8],
        admit: impl FnOnce(
            MemberReference,
            &[DeviceKeyBundle],
            &Proposal<'_>,
        ) -> Result<DeviceKeyBundle>,
    ) -> Result<(Received, Option<Vec<u8>>)> {
        let event = Envelope::decode(envelope)?.event;
        let member = self
            .identities
            .iter()
            .find(|identity| identity.knows(&event))
            .ok_or(ErrorCategory::StaleState)?
            .member();
        let marks = self.marks_of_others(member);
        let others: Vec<_> = self
            .paired
            .iter()
            .filter(|(other, _)| *other != member)
            .map(|(_, core)| core.clone())
            .collect();
        let identity = self
            .identities
            .iter_mut()
            .find(|identity| identity.member() == member)
            .ok_or(ErrorCategory::InternalFailure)?;
        let known_conflict = identity.is_conflicted();
        let mut admitted = None;
        let outcome = identity.accept(envelope, &mut self.waiting, |proposal| {
            if marks.contains(&proposal.event.affected) {
                return Err(ErrorCategory::InvalidEvidence);
            }
            let core = admit(member, &others, proposal)?;
            admitted = Some(core.clone());
            Ok(core)
        })?;
        let changed = match outcome {
            Outcome::Applied => true,
            Outcome::Conflict => !known_conflict,
            Outcome::Duplicate | Outcome::Unverifiable => false,
        };
        let record = changed
            .then(|| write_event(envelope, admitted.as_ref()))
            .transpose()?;
        Ok((outcome.into(), record))
    }

    fn revoke(&mut self, revocation: SelfRevocation) -> Result<(Received, Option<Vec<u8>>)> {
        let record = write_revocation(REVOCATION, &revocation)?;
        let (mut known, mut marked, mut refused) = (false, None, None);
        for identity in &mut self.identities {
            let marks = identity.marks().len();
            match identity.revoke_self(&revocation) {
                Ok(true) => known = true,
                Ok(false) => {}
                Err(error) => refused = Some(error),
            }
            if identity.marks().len() != marks {
                marked = identity.marks().last().copied();
            }
        }
        if let Some(bundle) = marked {
            for identity in &mut self.identities {
                identity.mark(bundle);
            }
            return Ok((Received::Applied, Some(record)));
        }
        if known {
            return Ok((Received::Duplicate, None));
        }
        if let Some(error) = refused {
            return Err(error);
        }
        if self.waiting.entries().contains(&revocation) {
            return Ok((Received::Waiting, None));
        }
        Ok(if self.waiting.keep(revocation) {
            (Received::Waiting, Some(record))
        } else {
            (Received::WaitingListFull, None)
        })
    }

    /// Deletes a waiting self-revocation that the user selected. Returns no record if it does not wait.
    ///
    /// # Errors
    ///
    /// The errors of [`SelfRevocation::encode`].
    pub fn delete_waiting(&mut self, revocation: &SelfRevocation) -> Result<Option<Vec<u8>>> {
        if !self.waiting.entries().contains(revocation) {
            return Ok(None);
        }
        let record = write_revocation(DELETION, revocation)?;
        self.waiting.remove(revocation);
        Ok(Some(record))
    }

    /// The self-revocations of devices that no identity has.
    #[must_use]
    pub fn waiting(&self) -> &[SelfRevocation] {
        self.waiting.entries()
    }

    /// The own identity and this device.
    #[must_use]
    pub fn own(&self) -> Option<(&Identity, DeviceId)> {
        let (member, device) = self.own?;
        let identity = self
            .identities
            .iter()
            .find(|identity| identity.member() == member)?;
        Some((identity, device))
    }

    /// The identity of the contact with a paired device, whether or not it trusts the device.
    #[must_use]
    pub fn contact(&self, bundle: KeyBundleHash) -> Option<&Identity> {
        let (member, _) = self
            .paired
            .iter()
            .find(|(_, core)| core.hash(DOMAIN) == Ok(bundle))?;
        self.identities
            .iter()
            .find(|identity| identity.member() == *member && !self.is_own(*member))
    }

    /// The trust head of the contact with a paired device, and how far the relationship with this device goes. It goes no further than the trust in the own device. Without such a contact there is no head, and only the trust in the own device counts.
    ///
    /// # Errors
    ///
    /// The errors of [`TrustState::hash`].
    pub fn relationship(&self, peer: KeyBundleHash) -> Result<(Option<TrustStateHash>, Standing)> {
        let own = self.own_standing();
        self.contact(peer).map_or(Ok((None, own)), |contact| {
            let head = contact.state().hash(DOMAIN)?;
            Ok((Some(head), contact.standing(peer).max(own)))
        })
    }

    /// How far the own identity trusts this device. Without an own identity, nothing limits a relationship.
    fn own_standing(&self) -> Standing {
        self.own().map_or(Standing::Trusted, |(identity, device)| {
            identity
                .state()
                .device(device)
                .map_or(Standing::Revoked, |entry| identity.standing(entry.bundle))
        })
    }

    /// Whether an event that an earlier book does not have takes a contact above its share.
    #[must_use]
    pub fn exceeds(&self, earlier: &Self, share: Share) -> bool {
        earlier
            .identities
            .iter()
            .zip(&self.identities)
            .any(|(old, new)| self.above(old, new, share))
    }

    fn above(&self, old: &Identity, new: &Identity, share: Share) -> bool {
        let member = new.member();
        let devices = self.paired.iter().filter(|(paired, _)| *paired == member);
        let entries = new
            .events()
            .saturating_mul(devices.count().saturating_add(1));
        !self.is_own(member)
            && new.events() > old.events()
            && (new.size() > share.bytes || entries > share.entries)
    }

    /// Records that the store cannot keep the event that makes `next` from this book. The result has a record for each person who is then [behind](Identity::is_behind): a contact if the event takes trust away or is above the share, and the own identity if the event takes trust or a permission away from this device. Each other event gives no record, because its absence is the same as a late delivery.
    ///
    /// # Errors
    ///
    /// The errors of the encoding.
    pub fn fall_behind(
        &mut self,
        next: &Self,
        share: Share,
    ) -> Result<Vec<(MemberReference, Vec<u8>)>> {
        let own = next.own_standing() > self.own_standing()
            || self
                .own()
                .zip(next.own())
                .is_some_and(|((old, device), (new, _))| old.reduces(device, new));
        let members: Vec<_> = self
            .identities
            .iter()
            .zip(&next.identities)
            .filter(|(old, new)| {
                if self.is_own(old.member()) {
                    own
                } else {
                    old.loses(new) || next.above(old, new, share)
                }
            })
            .map(|(old, _)| old.member())
            .collect();
        let mut records = Vec::new();
        for member in members {
            if let Some(record) = self.set_behind(member)? {
                records.push((member, record));
            }
        }
        Ok(records)
    }

    fn set_behind(&mut self, member: MemberReference) -> Result<Option<Vec<u8>>> {
        let identity = self
            .identities
            .iter_mut()
            .find(|identity| identity.member() == member)
            .ok_or(ErrorCategory::InvalidEvidence)?;
        identity
            .fall_behind()
            .then(|| write_behind(member))
            .transpose()
    }

    fn is_own(&self, member: MemberReference) -> bool {
        self.own.is_some_and(|(own, _)| own == member)
    }
}
