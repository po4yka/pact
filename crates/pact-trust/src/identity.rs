// SPDX-License-Identifier: MPL-2.0

//! What a device stores about one identity, and the transitions of its trust state (`docs/ARCHITECTURE.md` §11.2 and §11.9).

use pact_types::{ErrorCategory, KeyBundleHash, KeyPurpose, MemberReference};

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
}

/// An admission whose endorsements are valid, for the check of its evidence.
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
}

impl Identity {
    /// Starts the record from items that this device verified in a pairing or in an admission. Each waiting self-revocation of these cores applies at once.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] if the state does not contain the policy hash or does not list a core, and the errors of [`TrustState::encode`].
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
        };
        // The caller keeps each waiting entry if a later core fails.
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

    /// Returns the entry and the core of a device only while this record trusts it: the device has a permission in the current state and no self-revocation mark, and the identity has no conflict. The entry has the permissions, and the caller MUST check the one that it needs. A revocation also ends the biometric key (ADR-054). That key is not in the core: the caller MUST use the biometric keys of a device only while this function returns the device.
    #[must_use]
    pub fn trusted(&self, bundle: KeyBundleHash) -> Option<(&DeviceEntry, &DeviceKeyBundle)> {
        let entry = self
            .state
            .devices
            .iter()
            .find(|entry| entry.bundle == bundle && entry.is_active())?;
        if self.conflict || self.marks.contains(&bundle) {
            return None;
        }
        Some((entry, self.core(entry)?))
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
        let envelope = Envelope::decode(envelope)?;
        let hash = envelope.event.hash(self.domain)?;
        if self.conflict {
            return Ok(Outcome::Conflict);
        }
        let (preceding, successor) = self.preceding(&envelope.event)?;
        if successor == Some(hash) {
            return Ok(Outcome::Duplicate);
        }
        let endorsers = self.endorsers(preceding, &envelope.endorsements, &hash)?;
        let proposal = Proposal {
            preceding,
            event: &envelope.event,
            endorsers: &endorsers,
            evidence: envelope.evidence.as_deref().unwrap_or_default(),
        };
        let (next, core) = self.transition(&proposal, admit)?;
        if successor.is_some() {
            self.conflict = true;
            return Ok(Outcome::Conflict);
        }
        let before = std::mem::replace(&mut self.state, next);
        self.history.push((before, hash));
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

    /// Verifies each endorsement against the permissions before the event, and returns the bundle hashes of the devices that count. A marked device does not count.
    fn endorsers(
        &self,
        preceding: &TrustState,
        endorsements: &[Signed],
        hash: &[u8; 64],
    ) -> Result<Vec<KeyBundleHash>, ErrorCategory> {
        let managers = preceding.devices.iter().filter(|entry| entry.management);
        if endorsements.len() > managers.count() {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let head = (preceding.version, preceding.hash(self.domain)?);
        let mut seen = Vec::new();
        for signed in endorsements {
            let (bundle, core) = self.manager(preceding, &signed.message)?;
            if seen.contains(&bundle)
                || signed.message != endorsement_input(self.domain, core, head, hash)?
            {
                return Err(ErrorCategory::InvalidEvidence);
            }
            signed.verify(&core.management)?;
            seen.push(bundle);
        }
        seen.retain(|bundle| !self.marks.contains(bundle));
        if seen.is_empty() {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(seen)
    }

    /// The device of the preceding state whose stored management keys the message names.
    fn manager(
        &self,
        preceding: &TrustState,
        message: &[u8],
    ) -> Result<(KeyBundleHash, &DeviceKeyBundle), ErrorCategory> {
        let signing = Endorsement::parse(self.domain, message)?.signing;
        preceding
            .devices
            .iter()
            .filter(|entry| entry.management)
            .filter_map(|entry| Some((entry.bundle, self.core(entry)?)))
            .find(|(_, core)| {
                core.signing_hash(self.domain, KeyPurpose::DeviceManagementSigning) == Ok(signing)
            })
            .ok_or(ErrorCategory::InvalidEvidence)
    }

    /// The state after the event, and the core of an admitted device.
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
            // A revoked device gets no permission again.
            (EventKind::PermissionChange | EventKind::Revocation, Some(entry))
                if entry.is_active() || event.kind == EventKind::Revocation =>
            {
                entry.management = event.management;
                entry.approval = event.approval;
            }
            // A full state admits no device.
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
        // The successor must be a valid state.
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
