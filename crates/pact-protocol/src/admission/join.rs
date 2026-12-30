// SPDX-License-Identifier: MPL-2.0

//! The checks of the evidence: a contact, each other device and the new device (`protocol/schemas/admission.md`, "Evidence").

use pact_codec::Reader;
use pact_trust::{
    DeviceKeyBundle, Domain, Identity, IdentityPolicy, Outcome, Proposal, Signed, TrustState,
    WaitingRevocations,
};
use pact_types::{ErrorCategory, KeyBundleHash, MemberReference};

use super::{Admission, Grant, Package, Request, Transcript};
use crate::{pairing::KnownDevice, response::Payload};

/// Verifies a trust event envelope and applies it to the record of one identity. This is the check of a contact and of each other device of the person, for each type of event. `known` has the devices of each person that completed a pairing with this device.
///
/// # Errors
///
/// The errors of [`Identity::accept`], and for an admission [`ErrorCategory::MalformedInput`] or [`ErrorCategory::InvalidEvidence`] if the evidence fails a check. An error changes nothing.
pub fn accept_event(
    identity: &mut Identity,
    known: &[KnownDevice],
    waiting: &mut WaitingRevocations,
    envelope: &[u8],
) -> Result<Outcome, ErrorCategory> {
    let (domain, member) = (identity.domain(), identity.member());
    identity.accept(envelope, waiting, |proposal| {
        check(domain, member, proposal, known).map(|(_, core)| core)
    })
}

/// Checks 1 to 6 of the evidence. The hash of the evidence and the endorsements are checked before. Returns the transcript bytes and the core of the new device.
fn check<'a>(
    domain: Domain,
    member: MemberReference,
    proposal: &Proposal<'a>,
    known: &[KnownDevice],
) -> Result<(&'a [u8], DeviceKeyBundle), ErrorCategory> {
    let mut r = Reader::new(proposal.evidence);
    r.array(4)?;
    let core = DeviceKeyBundle::decode(r.bytes(DeviceKeyBundle::MAX_LEN)?)?;
    let bytes = r.bytes(Transcript::MAX_LEN)?;
    let transcript = Transcript::decode(domain, bytes)?;
    let possession = Signed::decode(r.bytes(Signed::MAX_LEN)?)?;
    let acknowledgment = Signed::decode(r.bytes(Signed::MAX_LEN)?)?;
    r.finish()?;

    let event = proposal.event;
    let other_person = known.iter().filter(|k| k.member != member).any(|k| {
        k.device == core.device
            || k.bundle.shares_key(&core)
            || k.biometric.as_ref().is_some_and(|keys| core.contains(keys))
    });
    if transcript.member != member
        || transcript.preceding != event.previous
        || (transcript.management, transcript.approval) != (event.management, event.approval)
        || core.hash(domain)? != transcript.new
        || transcript.new != event.affected
        || other_person
        || !proposal.endorsers.contains(&transcript.admitting)
    {
        return Err(ErrorCategory::InvalidEvidence);
    }
    // Types 14 and 12 do not use the core of the admitting device.
    let admission = Admission::new(
        domain,
        transcript,
        proposal.preceding.version,
        core.clone(),
        core.clone(),
    )?;
    admission.verify_possession(&payload(&possession))?;
    admission.verify_acknowledgment(&payload(&acknowledgment))?;
    Ok((bytes, core))
}

fn payload(signed: &Signed) -> Payload<'_> {
    Payload {
        message: &signed.message,
        classic: &signed.classic,
        quantum: &signed.quantum,
        evidence: None,
    }
}

/// The values of the new device itself.
#[derive(Clone, Copy, Debug)]
pub struct Newcomer<'a> {
    /// Its current identity state.
    pub state: &'a TrustState,
    /// Whether it has a contact.
    pub has_contact: bool,
    /// The code of step 1.
    pub request: &'a Request,
    /// Its bundle core of step 2.
    pub core: &'a DeviceKeyBundle,
}

impl Newcomer<'_> {
    /// Refuses a device that has a contact or belongs to an identity with another device.
    fn may_join(&self) -> Result<(), ErrorCategory> {
        if self.has_contact || self.state.devices.len() != 1 {
            return Err(ErrorCategory::StaleState);
        }
        Ok(())
    }
}

/// Requires the core of each device with a permission, and returns the core of the admitting device, which needs the management permission.
fn admitting_core(
    domain: Domain,
    state: &TrustState,
    cores: &[DeviceKeyBundle],
    admitting: KeyBundleHash,
) -> Result<DeviceKeyBundle, ErrorCategory> {
    let mut found = None;
    for entry in state.devices.iter().filter(|entry| entry.is_active()) {
        let core = cores
            .iter()
            .find(|core| core.device == entry.device)
            .filter(|core| core.hash(domain) == Ok(entry.bundle))
            .ok_or(ErrorCategory::InvalidEvidence)?;
        if entry.bundle == admitting && entry.management {
            found = Some(core.clone());
        }
    }
    found.ok_or(ErrorCategory::InvalidEvidence)
}

/// What the new device holds from step 4 until the admission ends.
#[derive(Clone, Debug)]
pub struct Joining {
    admission: Admission,
    policy: IdentityPolicy,
    state: TrustState,
    cores: Vec<DeviceKeyBundle>,
}

impl Joining {
    /// Checks the items of step 4 against the scanned code and the own values.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::StaleState`] if this device has a contact or another device.
    /// - [`ErrorCategory::MalformedInput`] if an item violates its registry.
    /// - [`ErrorCategory::InvalidEvidence`] if the items do not agree with the code, with each other or with the own values.
    pub fn receive(
        domain: Domain,
        own: &Newcomer<'_>,
        grant: &Grant,
        package: &Package,
    ) -> Result<Self, ErrorCategory> {
        own.may_join()?;
        // The two receivers make different routes (`admission.md`).
        if grant.route == own.request.route {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let transcript = Transcript::decode(domain, &package.transcript)?;
        let policy = IdentityPolicy::decode(domain, &package.policy)?;
        let state = TrustState::decode(domain, &package.state)?;
        // Exactly one core for each device with a permission. The count limits the decodes below.
        let active = state.devices.iter().filter(|entry| entry.is_active());
        if active.count() != package.bundles.len() {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let cores = package
            .bundles
            .iter()
            .map(|bytes| DeviceKeyBundle::decode(bytes))
            .collect::<Result<Vec<_>, _>>()?;
        let new_hash = own.core.hash(domain)?;
        if transcript.hash(domain)? != grant.hash
            || transcript.id != grant.id
            || transcript.new != new_hash
            || new_hash != own.request.bundle
            || transcript.name != own.request.name
            || state.hash(domain)? != transcript.preceding
            || state.policy != policy.hash(domain)?
            || state.device(own.core.device).is_some()
            || state.devices.iter().any(|entry| entry.bundle == new_hash)
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let admitting = admitting_core(domain, &state, &cores, transcript.admitting)?;
        let admission = Admission::new(
            domain,
            transcript,
            state.version,
            admitting,
            own.core.clone(),
        )?;
        Ok(Self {
            admission,
            policy,
            state,
            cores,
        })
    }

    /// The admission, for the messages of steps 5 and 6.
    #[must_use]
    pub const fn admission(&self) -> &Admission {
        &self.admission
    }

    /// Verifies the event of step 7 and returns the record that replaces the first identity of this device. The caller checks the start conditions again in the same transaction through `own`.
    ///
    /// # Errors
    ///
    /// The errors of [`accept_event`], and [`ErrorCategory::InvalidEvidence`] if the event is not the one of this admission.
    pub fn join(
        &self,
        own: &Newcomer<'_>,
        waiting: &mut WaitingRevocations,
        envelope: &[u8],
    ) -> Result<Identity, ErrorCategory> {
        own.may_join()?;
        let domain = self.admission.domain();
        let member = self.admission.transcript().member;
        // A failed call keeps each waiting entry, so a second call sees it again.
        let mut rest = waiting.clone();
        let mut identity = Identity::new(
            domain,
            member,
            self.policy,
            self.state.clone(),
            self.cores.clone(),
            &mut rest,
        )?;
        identity.accept(envelope, &mut rest, |proposal| {
            let (bytes, core) = check(domain, member, proposal, &[])?;
            if bytes != self.admission.bytes() {
                return Err(ErrorCategory::InvalidEvidence);
            }
            Ok(core)
        })?;
        // Another type of event does not check the evidence. Only the admission of this device puts it into the state.
        let new = self.admission.transcript().new;
        if !identity
            .state()
            .devices
            .iter()
            .any(|entry| entry.bundle == new)
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        *waiting = rest;
        Ok(identity)
    }
}
