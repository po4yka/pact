// SPDX-License-Identifier: MPL-2.0

//! The start on the admitting device, the signed messages of steps 5 and 6, and the evidence and the event of step 7.

use pact_codec::Writer;
use pact_crypto::{secret::SecretBytes, vault::digest};
use pact_trust::{
    ApprovalPermission, DeviceKeyBundle, Domain, EventKind, Identity, Signed, TrustEvent,
    TrustState,
};
use pact_types::{ErrorCategory, KeyBundleHash, KeyPurpose, TrustStateVersion};
use zeroize::{Zeroize, Zeroizing};

use super::{Package, Request, Transcript};
use crate::{pairing::KnownDevice, response::Payload};

const PROTOCOL_VERSION: u64 = 1;
const SIGNATURE_PROFILE: u64 = 1;
const OBJECT_FIELDS: u64 = 11;
const PAYLOAD_MESSAGE: u64 = 0;
const CHALLENGE_LEN: usize = 32;
/// The number in type 12 that names the role of the new device.
const ACKNOWLEDGING_ROLE: u64 = 2;

#[derive(Clone, Copy)]
pub(super) enum Kind {
    Confirmation,
    Possession,
    Acknowledgment,
}

impl Kind {
    /// The message type and the key usage.
    const fn values(self) -> [u64; 2] {
        match self {
            Self::Confirmation => [13, 1],
            Self::Possession => [14, 3],
            Self::Acknowledgment => [12, 1],
        }
    }

    const fn purpose(self) -> KeyPurpose {
        match self {
            Self::Confirmation | Self::Acknowledgment => KeyPurpose::DeviceManagementSigning,
            Self::Possession => KeyPurpose::ApprovalSigning,
        }
    }
}

/// What the user of the admitting device selected.
#[derive(Clone, Copy, Debug)]
pub struct Selection {
    /// Fresh from the CSPRNG.
    pub id: [u8; 32],
    /// Whether the new device gets the management permission.
    pub management: bool,
    /// The approval permission of the new device.
    pub approval: ApprovalPermission,
}

/// A mark or a conflict does not change the state hash, so each step of the admitting device checks them.
fn usable(identity: &Identity) -> Result<(), ErrorCategory> {
    if identity.is_conflicted() || identity.marked().next().is_some() {
        return Err(ErrorCategory::StaleState);
    }
    Ok(())
}

/// The evidence of an admission. Only [`Admission::evidence`] makes it, after it verified both messages of step 6.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Evidence {
    admission: [u8; 64],
    bytes: Vec<u8>,
}

impl Evidence {
    /// The exact bytes that the envelope carries.
    #[must_use]
    pub fn bytes(&self) -> &[u8] {
        &self.bytes
    }
}

/// One admission: the transcript and the two devices. All signed messages are over this transcript.
#[derive(Clone, Debug)]
pub struct Admission {
    domain: Domain,
    transcript: Transcript,
    bytes: Vec<u8>,
    /// The version of the preceding state. Its hash is in the transcript.
    version: TrustStateVersion,
    admitting: DeviceKeyBundle,
    new: DeviceKeyBundle,
}

impl Admission {
    /// Step 3, on the admitting device. `own` is the bundle hash of this device, `request` is the scanned code, `core` is the item of step 2, and `known` has the devices of each person that completed a pairing with this device.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::StaleState`] if a self-revoked device is still in the state with a permission (sign its revocation first), or if the identity has a conflict.
    /// - [`ErrorCategory::InvalidEvidence`] if this device has no management permission, if the state is full, if the core does not have the scanned hash, or if its device ID or a key is in the state or belongs to another person.
    /// - [`ErrorCategory::MalformedInput`] for invalid bytes or the permissions `[0, 0]`.
    pub fn start(
        identity: &Identity,
        own: KeyBundleHash,
        request: &Request,
        core: &[u8],
        selection: Selection,
        known: &[KnownDevice],
    ) -> Result<Self, ErrorCategory> {
        usable(identity)?;
        let domain = identity.domain();
        let state = identity.state();
        let (_, admitting) = identity
            .trusted(own)
            .filter(|(entry, _)| entry.management)
            .ok_or(ErrorCategory::InvalidEvidence)?;
        let new = DeviceKeyBundle::decode(core)?;
        let other_person = known
            .iter()
            .filter(|k| k.member != identity.member())
            .any(|k| {
                k.device == new.device
                    || k.bundle.shares_key(&new)
                    || k.biometric.as_ref().is_some_and(|keys| new.contains(keys))
            });
        let listed = state.device(new.device).is_some()
            || state
                .devices
                .iter()
                .filter_map(|entry| identity.core(entry))
                .any(|stored| stored.shares_key(&new));
        let full =
            u64::try_from(state.devices.len()).map_or(true, |n| n >= TrustState::MAX_DEVICES);
        if new.hash(domain)? != request.bundle || other_person || listed || full {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let transcript = Transcript {
            id: selection.id,
            member: identity.member(),
            admitting: own,
            new: request.bundle,
            preceding: state.hash(domain)?,
            management: selection.management,
            approval: selection.approval,
            name: request.name.clone(),
        };
        Self::new(domain, transcript, state.version, admitting.clone(), new)
    }

    pub(super) fn new(
        domain: Domain,
        transcript: Transcript,
        version: TrustStateVersion,
        admitting: DeviceKeyBundle,
        new: DeviceKeyBundle,
    ) -> Result<Self, ErrorCategory> {
        Ok(Self {
            domain,
            bytes: transcript.encode(domain)?,
            transcript,
            version,
            admitting,
            new,
        })
    }

    /// The transcript.
    #[must_use]
    pub const fn transcript(&self) -> &Transcript {
        &self.transcript
    }

    pub(super) const fn domain(&self) -> Domain {
        self.domain
    }

    pub(super) fn bytes(&self) -> &[u8] {
        &self.bytes
    }

    /// The `admission_hash` for the code of step 3.
    #[must_use]
    pub fn hash(&self) -> [u8; 64] {
        digest(&self.bytes)
    }

    /// The items of step 4, from the record of the admitting device.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::StaleState`] if the state changed since the start, or if the record now has a mark or a conflict, and [`ErrorCategory::InvalidEvidence`] if the record does not have the core of a device with a permission.
    pub fn package(&self, identity: &Identity) -> Result<Package, ErrorCategory> {
        usable(identity)?;
        let state = identity.state();
        if state.hash(self.domain)? != self.transcript.preceding {
            return Err(ErrorCategory::StaleState);
        }
        let bundles = state
            .devices
            .iter()
            .filter(|entry| entry.is_active())
            .map(|entry| {
                identity
                    .core(entry)
                    .ok_or(ErrorCategory::InvalidEvidence)?
                    .encode()
            })
            .collect::<Result<_, _>>()?;
        Ok(Package {
            transcript: self.bytes.clone(),
            bundles,
            state: state.encode(self.domain)?,
            policy: identity.policy().encode(self.domain)?,
        })
    }

    /// The `ToBeSigned` of step 5 (type 13) for the management keys of the admitting device. The bytes contain the secret challenge.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the challenge does not have 32 bytes.
    pub fn confirmation(
        &self,
        challenge: &SecretBytes,
    ) -> Result<Zeroizing<Vec<u8>>, ErrorCategory> {
        let mut w = secret_writer();
        w.array(2)?;
        w.bytes(&self.bytes)?;
        w.bytes(checked(challenge)?)?;
        self.object(Kind::Confirmation, &Zeroizing::new(w.finish()))
    }

    /// Verifies step 5 on the new device and returns the challenge.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::MalformedInput`] if the message violates the registry.
    /// - [`ErrorCategory::InvalidEvidence`] if a field is not the expected value or a signature is not valid.
    pub fn verify_confirmation(&self, payload: &Payload<'_>) -> Result<SecretBytes, ErrorCategory> {
        let body = body(payload.message, self.domain)?;
        let mut r = pact_codec::Reader::new(body);
        r.array(2)?;
        let transcript = r.bytes(Transcript::MAX_LEN)?;
        let challenge = r.bytes(CHALLENGE_LEN)?;
        r.finish()?;
        if challenge.len() != CHALLENGE_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        if transcript != self.bytes {
            return Err(ErrorCategory::InvalidEvidence);
        }
        self.open(Kind::Confirmation, body, payload)?;
        SecretBytes::from_vec(challenge.to_vec())
    }

    /// The `ToBeSigned` of the key possession message (type 14) for the approval keys of the new device.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn possession(&self) -> Result<Zeroizing<Vec<u8>>, ErrorCategory> {
        self.object(Kind::Possession, &self.possession_body()?)
    }

    /// The `ToBeSigned` of the key acknowledgment (type 12) for the management keys of the new device. The bytes contain the challenge.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the challenge does not have 32 bytes.
    pub fn acknowledgment(
        &self,
        challenge: &SecretBytes,
    ) -> Result<Zeroizing<Vec<u8>>, ErrorCategory> {
        let body = self.acknowledgment_body(checked(challenge)?)?;
        self.object(Kind::Acknowledgment, &body)
    }

    /// Verifies both messages of step 6 on the admitting device and returns the evidence. It takes the challenge, so the challenge is used once.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::MalformedInput`] if a message violates the registry.
    /// - [`ErrorCategory::InvalidEvidence`] if a field is not the expected value, if the challenge is not equal, or if a signature is not valid.
    pub fn evidence(
        &self,
        possession: &Payload<'_>,
        acknowledgment: &Payload<'_>,
        challenge: SecretBytes,
    ) -> Result<Evidence, ErrorCategory> {
        self.verify_possession(possession)?;
        let received = self.verify_acknowledgment(acknowledgment)?;
        let equal = checked(&challenge).is_ok() && challenge.matches(received);
        // The admitting device uses the challenge once and then deletes it.
        drop(challenge);
        if !equal {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let mut w = Writer::default();
        w.array(4)?;
        w.bytes(&self.new.encode()?)?;
        w.bytes(&self.bytes)?;
        for payload in [possession, acknowledgment] {
            let signed = Signed {
                message: payload.message.to_vec(),
                classic: payload.classic.to_vec(),
                quantum: payload.quantum.to_vec(),
            };
            w.bytes(&signed.encode()?)?;
        }
        Ok(Evidence {
            admission: self.hash(),
            bytes: w.finish(),
        })
    }

    /// The event of step 7, which the admitting device then endorses.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the version cannot increase, and [`ErrorCategory::StaleState`] if the state changed since the start, or if the record now has a mark or a conflict, and [`ErrorCategory::InvalidEvidence`] for the evidence of another admission.
    pub fn event(
        &self,
        identity: &Identity,
        event_id: [u8; 32],
        evidence: &Evidence,
    ) -> Result<TrustEvent, ErrorCategory> {
        usable(identity)?;
        if evidence.admission != self.hash() {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let state = identity.state();
        if state.hash(self.domain)? != self.transcript.preceding {
            return Err(ErrorCategory::StaleState);
        }
        let version = self
            .version
            .get()
            .checked_add(1)
            .and_then(TrustStateVersion::new)
            .ok_or(ErrorCategory::InternalFailure)?;
        Ok(TrustEvent {
            kind: EventKind::Admission,
            previous: self.transcript.preceding,
            version,
            id: event_id,
            affected: self.transcript.new,
            management: self.transcript.management,
            approval: self.transcript.approval,
            policy: state.policy,
            evidence: Some(digest(evidence.bytes())),
        })
    }

    pub(super) fn verify_possession(&self, payload: &Payload<'_>) -> Result<(), ErrorCategory> {
        let body = body(payload.message, self.domain)?;
        if body != self.possession_body()?.as_slice() {
            return Err(ErrorCategory::InvalidEvidence);
        }
        self.open(Kind::Possession, body, payload)
    }

    /// Verifies type 12 except for the challenge, which it returns. Only the admitting device can compare it.
    pub(super) fn verify_acknowledgment<'a>(
        &self,
        payload: &Payload<'a>,
    ) -> Result<&'a [u8], ErrorCategory> {
        let body = body(payload.message, self.domain)?;
        let mut r = pact_codec::Reader::new(body);
        r.array(6)?;
        let _: [u8; 32] = r.fixed()?;
        for _ in 0..3 {
            let _: [u8; 64] = r.fixed()?;
        }
        r.require(ACKNOWLEDGING_ROLE)?;
        let challenge = r.bytes(CHALLENGE_LEN)?;
        r.finish()?;
        if challenge.len() != CHALLENGE_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        if body != self.acknowledgment_body(challenge)?.as_slice() {
            return Err(ErrorCategory::InvalidEvidence);
        }
        self.open(Kind::Acknowledgment, body, payload)?;
        Ok(challenge)
    }

    fn possession_body(&self) -> Result<Zeroizing<Vec<u8>>, ErrorCategory> {
        let mut w = secret_writer();
        w.array(3)?;
        w.bytes(&self.transcript.id)?;
        w.bytes(&self.hash())?;
        w.bytes(self.transcript.new.as_bytes())?;
        Ok(Zeroizing::new(w.finish()))
    }

    fn acknowledgment_body(&self, challenge: &[u8]) -> Result<Zeroizing<Vec<u8>>, ErrorCategory> {
        let mut w = secret_writer();
        w.array(6)?;
        w.bytes(&self.transcript.id)?;
        w.bytes(&self.hash())?;
        w.bytes(self.transcript.admitting.as_bytes())?;
        w.bytes(self.transcript.new.as_bytes())?;
        w.uint(ACKNOWLEDGING_ROLE)?;
        w.bytes(challenge)?;
        Ok(Zeroizing::new(w.finish()))
    }

    fn signer(&self, kind: Kind) -> &DeviceKeyBundle {
        match kind {
            Kind::Confirmation => &self.admitting,
            Kind::Possession | Kind::Acknowledgment => &self.new,
        }
    }

    /// The signed object of this admission: the recipient is the person, the relationship is zero and the head is the preceding state.
    fn object(&self, kind: Kind, body: &[u8]) -> Result<Zeroizing<Vec<u8>>, ErrorCategory> {
        let signer = self.signer(kind);
        let mut w = secret_writer();
        w.array(OBJECT_FIELDS)?;
        w.text(self.domain.signed_object())?;
        w.uint(PROTOCOL_VERSION)?;
        w.uint(SIGNATURE_PROFILE)?;
        for value in kind.values() {
            w.uint(value)?;
        }
        w.bytes(signer.signing_hash(self.domain, kind.purpose())?.as_bytes())?;
        w.bytes(signer.device.as_bytes())?;
        w.bytes(self.transcript.member.as_bytes())?;
        w.bytes(&[0; 32])?;
        w.array(2)?;
        w.uint(self.version.get())?;
        w.bytes(self.transcript.preceding.as_bytes())?;
        w.array(3)?;
        w.uint(PAYLOAD_MESSAGE)?;
        w.bytes(body)?;
        w.null()?;
        Ok(Zeroizing::new(w.finish()))
    }

    /// Checks the header of a message and its two signatures. The caller checked the body.
    fn open(&self, kind: Kind, body: &[u8], payload: &Payload<'_>) -> Result<(), ErrorCategory> {
        if payload.evidence.is_some() || self.object(kind, body)?.as_slice() != payload.message {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let signer = self.signer(kind);
        let keys = match kind.purpose() {
            KeyPurpose::ApprovalSigning => &signer.approval,
            _ => &signer.management,
        };
        keys.verifying_key()?
            .verify(payload.message, payload.classic, payload.quantum)
    }
}

fn secret_writer() -> Writer {
    Writer::with_cleanup(Zeroize::zeroize)
}

fn checked(challenge: &SecretBytes) -> Result<&[u8], ErrorCategory> {
    if challenge.len() == CHALLENGE_LEN {
        Ok(challenge.expose_secret())
    } else {
        Err(ErrorCategory::MalformedInput)
    }
}

/// Reads the body of a signed object. The caller compares the other fields with the expected object.
fn body(message: &[u8], domain: Domain) -> Result<&[u8], ErrorCategory> {
    if message.len() > Signed::MAX_MESSAGE_LEN {
        return Err(ErrorCategory::MalformedInput);
    }
    let mut r = pact_codec::Reader::new(message);
    r.array(OBJECT_FIELDS)?;
    if r.text(domain.signed_object().len())? != domain.signed_object() {
        return Err(ErrorCategory::MalformedInput);
    }
    r.require(PROTOCOL_VERSION)?;
    r.require(SIGNATURE_PROFILE)?;
    r.uint()?;
    r.uint()?;
    let _: [u8; 64] = r.fixed()?;
    for _ in 0..3 {
        let _: [u8; 32] = r.fixed()?;
    }
    r.array(2)?;
    r.uint()?;
    let _: [u8; 64] = r.fixed()?;
    r.array(3)?;
    r.require(PAYLOAD_MESSAGE)?;
    let body = r.bytes(Signed::MAX_MESSAGE_LEN)?;
    r.null()?;
    r.finish()?;
    Ok(body)
}
