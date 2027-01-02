// SPDX-License-Identifier: MPL-2.0

//! What a device stores about one identity, and the transitions of its trust state (`docs/ARCHITECTURE.md` §11.2 and §11.9).

use pact_types::{DeviceId, ErrorCategory, KeyBundleHash, KeyPurpose, MemberReference};

use crate::signed::Endorsement;
use crate::{
    DeviceEntry, DeviceKeyBundle, Domain, Envelope, EventKind, IdentityPolicy, SelfRevocation,
    Signed, TrustEvent, TrustState, WaitingRevocations, endorsement_input,
};

/// Where a verified event leads.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Outcome {
    /// The state changed.
    Applied,
    /// This event changed the state before. Nothing changes. The signatures of this envelope are not verified, so do not store or forward it.
    Duplicate,
    /// A different event has the same preceding state. Sensitive actions are suspended. After the first conflict, each well-formed envelope gives this result without a check.
    Conflict,
    /// The event passes each check that this record can do, but an endorsement is from a device with management permission whose core this record does not have, with a key that the record does not know. Nothing changes.
    Unverifiable,
}

/// How far the record trusts one device, from full trust to none.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub enum Standing {
    /// The device has a permission. The caller checks the one that it needs.
    Trusted,
    /// The identity has a conflict.
    Suspended,
    /// The device has no permission or has a self-revocation mark. Nothing gives it trust again.
    Revoked,
}

/// An admission for the check of its evidence. Its endorsements are valid, except one for which the record has no core.
#[derive(Clone, Copy, Debug)]
pub struct Proposal<'a> {
    /// The state that the event names.
    pub preceding: &'a TrustState,
    /// The event.
    pub event: &'a TrustEvent,
    /// The bundle hashes of the endorsing devices that count.
    pub endorsers: &'a [KeyBundleHash],
    /// The exact evidence bytes. Their hash is the binding of the event.
    pub evidence: &'a [u8],
}

/// The trust in one identity: its accepted states, the cores of its devices and the local marks. It does no input or output.
#[derive(Clone, Debug)]
pub struct Identity {
    domain: Domain,
    member: MemberReference,
    policy: IdentityPolicy,
    state: TrustState,
    /// Each earlier state with the hash of the event that came after it.
    history: Vec<(TrustState, [u8; 64])>,
    cores: Vec<DeviceKeyBundle>,
    /// The bundle hashes with an accepted self-revocation.
    marks: Vec<KeyBundleHash>,
    conflict: bool,
    /// The store could not keep an event that takes trust away.
    behind: bool,
    /// The bytes of the envelopes that changed this record.
    size: usize,
}

impl Identity {
    /// Starts the record from items that this device verified in a pairing or in an admission. Each waiting self-revocation of these cores applies at once.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] if the state does not contain the policy hash or does not list a core, and the errors of [`TrustState::encode`]. A call that fails keeps each waiting entry.
    pub fn new(
        domain: Domain,
        member: MemberReference,
        policy: IdentityPolicy,
        state: TrustState,
        cores: Vec<DeviceKeyBundle>,
        waiting: &mut WaitingRevocations,
    ) -> Result<Self, ErrorCategory> {
        state.encode(domain)?;
        if state.policy != policy.hash(domain)? {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let mut identity = Self {
            domain,
            member,
            policy,
            state,
            history: Vec::new(),
            cores: Vec::new(),
            marks: Vec::new(),
            conflict: false,
            behind: false,
            size: 0,
        };
        let mut rest = waiting.clone();
        for core in cores {
            identity.add_core(core, &mut rest)?;
        }
        *waiting = rest;
        Ok(identity)
    }

    /// Stores the core of a listed device that a pairing proved. Each waiting self-revocation of this core applies at once.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] if the current state does not list the core, and the errors of [`DeviceKeyBundle::hash`].
    pub fn add_core(
        &mut self,
        core: DeviceKeyBundle,
        waiting: &mut WaitingRevocations,
    ) -> Result<(), ErrorCategory> {
        let bundle = core.hash(self.domain)?;
        if self.state.device(core.device).map(|entry| entry.bundle) != Some(bundle) {
            return Err(ErrorCategory::InvalidEvidence);
        }
        if !self.cores.contains(&core) {
            self.cores.push(core);
        }
        waiting.apply(self);
        Ok(())
    }

    /// The label domain.
    #[must_use]
    pub const fn domain(&self) -> Domain {
        self.domain
    }

    /// The person.
    #[must_use]
    pub const fn member(&self) -> MemberReference {
        self.member
    }

    /// The identity policy.
    #[must_use]
    pub const fn policy(&self) -> IdentityPolicy {
        self.policy
    }

    /// The current state.
    #[must_use]
    pub const fn state(&self) -> &TrustState {
        &self.state
    }

    /// Whether two events had the same preceding state. No event of version 1 ends a conflict.
    #[must_use]
    pub const fn is_conflicted(&self) -> bool {
        self.conflict
    }

    /// Returns the entry and the core of a device only while this record trusts it: the device has a permission in the current state and no self-revocation mark, and the identity has no conflict and is not [behind](Self::is_behind). The entry has the permissions, and the caller MUST check the one that it needs. A revocation also ends the biometric key (ADR-054). That key is not in the core: the caller MUST use the biometric keys of a device only while this function returns the device.
    #[must_use]
    pub fn trusted(&self, bundle: KeyBundleHash) -> Option<(&DeviceEntry, &DeviceKeyBundle)> {
        if self.standing(bundle) != Standing::Trusted {
            return None;
        }
        let entry = self
            .state
            .devices
            .iter()
            .find(|entry| entry.bundle == bundle)?;
        Some((entry, self.core(entry)?))
    }

    /// How far this record trusts a device. A device that the state does not list has no trust.
    #[must_use]
    pub fn standing(&self, bundle: KeyBundleHash) -> Standing {
        let active = self
            .state
            .devices
            .iter()
            .any(|entry| entry.bundle == bundle && entry.is_active());
        if !active || self.marks.contains(&bundle) {
            Standing::Revoked
        } else if self.conflict || self.behind {
            Standing::Suspended
        } else {
            Standing::Trusted
        }
    }

    /// Whether the store could not keep an event of this identity that takes trust away. Nothing ends this condition.
    #[must_use]
    pub const fn is_behind(&self) -> bool {
        self.behind
    }

    /// Sets the condition of [`Self::is_behind`]. Returns false if the record has it.
    pub(crate) const fn fall_behind(&mut self) -> bool {
        !std::mem::replace(&mut self.behind, true)
    }

    /// The total length of the envelopes that changed this record.
    pub(crate) const fn size(&self) -> usize {
        self.size
    }

    /// The number of the envelopes that changed this record.
    pub(crate) fn events(&self) -> usize {
        self.history
            .len()
            .saturating_add(usize::from(self.conflict))
    }

    /// Whether a later record of this identity takes trust away: a conflict, a mark on a device that is not revoked, or a permission that a device does not have any more.
    pub(crate) fn loses(&self, later: &Self) -> bool {
        later.conflict != self.conflict
            || later
                .marks
                .iter()
                .any(|mark| self.standing(*mark) != Standing::Revoked)
            || self
                .state
                .devices
                .iter()
                .any(|entry| self.reduces(entry.device, later))
    }

    /// Whether a device has a permission that it does not have in a later record of this identity.
    pub(crate) fn reduces(&self, device: DeviceId, later: &Self) -> bool {
        self.state.device(device).is_some_and(|old| {
            later.state.device(device).is_none_or(|new| {
                (old.management && !new.management) || !new.approval.covers(old.approval)
            })
        })
    }

    /// The bundle hashes with an accepted self-revocation.
    #[must_use]
    pub fn marks(&self) -> &[KeyBundleHash] {
        &self.marks
    }

    /// The stored cores, also of revoked devices.
    #[must_use]
    pub fn cores(&self) -> &[DeviceKeyBundle] {
        &self.cores
    }

    /// Whether this record has the preceding state of an event.
    #[must_use]
    pub fn knows(&self, event: &TrustEvent) -> bool {
        self.preceding(event).is_ok()
    }

    /// The devices that have a self-revocation mark and still have a permission in the state.
    pub fn marked(&self) -> impl Iterator<Item = &DeviceEntry> {
        self.state
            .devices
            .iter()
            .filter(|entry| entry.is_active() && self.marks.contains(&entry.bundle))
    }

    /// Verifies a trust event envelope and applies it. `admit` checks the evidence of an admission and returns the core of the new device. It is not called for another event.
    ///
    /// # Errors
    ///
    /// Each error changes nothing.
    ///
    /// - [`ErrorCategory::MalformedInput`] if the envelope violates its format or a registry.
    /// - [`ErrorCategory::StaleState`] if this record does not have the preceding state of the event.
    /// - [`ErrorCategory::InvalidEvidence`] if an endorsement or a transition is not permitted.
    /// - The errors of `admit`.
    pub fn accept(
        &mut self,
        envelope: &[u8],
        waiting: &mut WaitingRevocations,
        admit: impl FnOnce(&Proposal<'_>) -> Result<DeviceKeyBundle, ErrorCategory>,
    ) -> Result<Outcome, ErrorCategory> {
        let size = self.size.saturating_add(envelope.len());
        let envelope = Envelope::decode(envelope)?;
        let hash = envelope.event.hash(self.domain)?;
        if self.conflict {
            return Ok(Outcome::Conflict);
        }
        let (preceding, successor) = self.preceding(&envelope.event)?;
        if successor == Some(hash) {
            return Ok(Outcome::Duplicate);
        }
        let (endorsers, verified) = self.endorsers(preceding, &envelope.endorsements, &hash)?;
        let proposal = Proposal {
            preceding,
            event: &envelope.event,
            endorsers: &endorsers,
            evidence: envelope.evidence.as_deref().unwrap_or_default(),
        };
        let (next, core) = self.transition(&proposal, admit)?;
        if !verified {
            return Ok(Outcome::Unverifiable);
        }
        if successor.is_some() {
            self.conflict = true;
            self.size = size;
            return Ok(Outcome::Conflict);
        }
        let before = std::mem::replace(&mut self.state, next);
        self.history.push((before, hash));
        self.size = size;
        if let Some(core) = core {
            self.cores.push(core);
            waiting.apply(self);
        }
        Ok(Outcome::Applied)
    }

    /// Accepts a self-revocation of a device whose core this record stores, also in a conflict. It changes no state version. Returns false if the record does not know the bundle.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] if the event is not valid for the stored core, or if the policy does not list this path.
    pub fn revoke_self(&mut self, revocation: &SelfRevocation) -> Result<bool, ErrorCategory> {
        let Some(core) = self
            .cores
            .iter()
            .find(|core| revocation.names(self.domain, core))
        else {
            return Ok(false);
        };
        let bundle = revocation.verify(self.domain, core)?;
        if !self.policy.self_revocation {
            return Err(ErrorCategory::InvalidEvidence);
        }
        if !self.marks.contains(&bundle) {
            self.marks.push(bundle);
        }
        Ok(true)
    }

    /// Marks a stored core whose self-revocation another identity with the same device accepted.
    pub(crate) fn mark(&mut self, bundle: KeyBundleHash) {
        let stored = self
            .cores
            .iter()
            .any(|core| core.hash(self.domain) == Ok(bundle));
        if stored && !self.marks.contains(&bundle) {
            self.marks.push(bundle);
        }
    }

    /// The stored core of a listed device, whether or not the record trusts it.
    #[must_use]
    pub fn core(&self, entry: &DeviceEntry) -> Option<&DeviceKeyBundle> {
        self.cores
            .iter()
            .find(|core| core.device == entry.device && core.hash(self.domain) == Ok(entry.bundle))
    }

    /// The state that the event names, and the hash of the event that this record already applied to it.
    fn preceding(
        &self,
        event: &TrustEvent,
    ) -> Result<(&TrustState, Option<[u8; 64]>), ErrorCategory> {
        let named = |state: &TrustState| {
            state.version.get().checked_add(1) == Some(event.version.get())
                && state.hash(self.domain) == Ok(event.previous)
        };
        if named(&self.state) {
            return Ok((&self.state, None));
        }
        self.history
            .iter()
            .find(|(state, _)| named(state))
            .map(|(state, applied)| (state, Some(*applied)))
            .ok_or(ErrorCategory::StaleState)
    }

    /// Verifies each endorsement against the permissions before the event, and returns the bundle hashes of the devices that count. A marked device does not count. The flag is false if the record has no core to verify one of the endorsements. Such a device also counts, so that the other checks of the event run as for a valid one.
    fn endorsers(
        &self,
        preceding: &TrustState,
        endorsements: &[Signed],
        hash: &[u8; 64],
    ) -> Result<(Vec<KeyBundleHash>, bool), ErrorCategory> {
        let managers = preceding.devices.iter().filter(|entry| entry.management);
        if endorsements.len() > managers.count() {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let head = (preceding.version, preceding.hash(self.domain)?);
        let mut seen = Vec::new();
        let mut verified = true;
        for signed in endorsements {
            let fields = Endorsement::parse(self.domain, &signed.message)?;
            let (bundle, core) = self.manager(preceding, &fields)?;
            if seen.contains(&bundle) || (fields.version, fields.state) != head {
                return Err(ErrorCategory::InvalidEvidence);
            }
            match core {
                Some(core) => {
                    if signed.message != endorsement_input(self.domain, core, head, hash)? {
                        return Err(ErrorCategory::InvalidEvidence);
                    }
                    signed.verify(&core.management)?;
                }
                None if fields.hash == *hash => verified = false,
                None => return Err(ErrorCategory::InvalidEvidence),
            }
            seen.push(bundle);
        }
        seen.retain(|bundle| !self.marks.contains(bundle));
        if seen.is_empty() {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok((seen, verified))
    }

    /// The managing device of the preceding state that signed. The core is `None` if the record does not have it and does not know the signing key.
    fn manager(
        &self,
        preceding: &TrustState,
        fields: &Endorsement,
    ) -> Result<(KeyBundleHash, Option<&DeviceKeyBundle>), ErrorCategory> {
        let signs = |core: &DeviceKeyBundle| {
            core.signing_hash(self.domain, KeyPurpose::DeviceManagementSigning)
                == Ok(fields.signing)
        };
        let mut managers = preceding.devices.iter().filter(|entry| entry.management);
        if self.cores.iter().any(&signs) {
            return managers
                .filter_map(|entry| Some((entry.bundle, self.core(entry)?)))
                .find(|(_, core)| signs(core))
                .map(|(bundle, core)| (bundle, Some(core)))
                .ok_or(ErrorCategory::InvalidEvidence);
        }
        managers
            .find(|entry| entry.device == fields.sender && self.core(entry).is_none())
            .map(|entry| (entry.bundle, None))
            .ok_or(ErrorCategory::InvalidEvidence)
    }

    /// The state after the event, and the core of an admitted device. A revoked device gets no permission again, and a full state admits no device.
    fn transition(
        &self,
        proposal: &Proposal<'_>,
        admit: impl FnOnce(&Proposal<'_>) -> Result<DeviceKeyBundle, ErrorCategory>,
    ) -> Result<(TrustState, Option<DeviceKeyBundle>), ErrorCategory> {
        let Proposal {
            preceding, event, ..
        } = *proposal;
        if event.policy != preceding.policy {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let mut devices = preceding.devices.clone();
        let room = u64::try_from(devices.len()).is_ok_and(|n| n < TrustState::MAX_DEVICES);
        let listed = devices
            .iter_mut()
            .find(|entry| entry.bundle == event.affected);
        let mut admitted = None;
        match (event.kind, listed) {
            (EventKind::PermissionChange | EventKind::Revocation, Some(entry))
                if entry.is_active() || event.kind == EventKind::Revocation =>
            {
                entry.management = event.management;
                entry.approval = event.approval;
            }
            (EventKind::Admission, None) if room => {
                let core = self.new_device(preceding, event, admit(proposal)?)?;
                devices.push(DeviceEntry {
                    device: core.device,
                    bundle: event.affected,
                    management: event.management,
                    approval: event.approval,
                });
                devices.sort_by_key(|entry| *entry.device.as_bytes());
                admitted = Some(core);
            }
            _ => return Err(ErrorCategory::InvalidEvidence),
        }
        let next = TrustState {
            version: event.version,
            policy: preceding.policy,
            devices,
        };
        next.encode(self.domain)?;
        Ok((next, admitted))
    }

    /// Refuses a new device whose bundle, identifier or key is already in the state. A revoked device stays in the state, so its identifier does not come back.
    fn new_device(
        &self,
        preceding: &TrustState,
        event: &TrustEvent,
        core: DeviceKeyBundle,
    ) -> Result<DeviceKeyBundle, ErrorCategory> {
        let repeats = preceding
            .devices
            .iter()
            .filter_map(|entry| self.core(entry))
            .any(|known| known.shares_key(&core));
        if core.hash(self.domain)? != event.affected
            || preceding.device(core.device).is_some()
            || repeats
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(core)
    }
}
