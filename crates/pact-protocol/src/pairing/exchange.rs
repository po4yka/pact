// SPDX-License-Identifier: MPL-2.0

//! The transcript and the three signed messages of steps 5, 6 and 7.

use pact_codec::{Reader, Writer};
use pact_crypto::{secret::SecretBytes, vault::digest};
use pact_trust::RelationshipPolicy;
use pact_types::{
    ErrorCategory, KeyBundleHash, KeyPurpose, MemberReference, PairingId, RelationshipId,
    RoutingReference,
};
use zeroize::{Zeroize, Zeroizing};

use super::{Party, Path, Role, offer::write_optional_hash, remote::label};
use crate::response::Payload;

const PROTOCOL_VERSION: u64 = 1;
const SIGNATURE_PROFILE: u64 = 1;
const PROFILES: [u64; 2] = [1, 2];
const OBJECT_FIELDS: u64 = 11;
const TRANSCRIPT_FIELDS: u64 = 17;
const PAYLOAD_MESSAGE: u64 = 0;
const CHALLENGE_LEN: usize = 32;

#[derive(Clone, Copy)]
enum Kind {
    Acknowledgment,
    Confirmation,
    Possession,
}

impl Kind {
    /// The message type and the key usage.
    const fn values(self) -> [u64; 2] {
        match self {
            Self::Acknowledgment => [12, 1],
            Self::Confirmation => [13, 1],
            Self::Possession => [14, 3],
        }
    }

    const fn purpose(self) -> KeyPurpose {
        match self {
            Self::Acknowledgment | Self::Confirmation => KeyPurpose::DeviceManagementSigning,
            Self::Possession => KeyPurpose::ApprovalSigning,
        }
    }
}

fn secret_writer() -> Writer {
    Writer::with_cleanup(Zeroize::zeroize)
}

/// Two parties, one relationship and one policy. All signed messages of the
/// pairing are over the transcript of these values.
#[derive(Clone, Debug)]
pub struct Exchange {
    path: Path,
    role: Role,
    own: Party,
    peer: Party,
    relationship: RelationshipId,
    policy: RelationshipPolicy,
    transcript: Vec<u8>,
}

impl Exchange {
    /// The largest size of a `ToBeSigned` in bytes.
    pub const MAX_MESSAGE_LEN: usize = 2048;
    const MAX_TRANSCRIPT_LEN: usize = 1024;

    /// Joins the two parties of a pairing in person.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] if the peer repeats a value of this
    /// device, if the parties are not of one pairing, or if the relationship
    /// is 32 zero bytes.
    pub fn new(
        role: Role,
        own: Party,
        peer: Party,
        relationship: RelationshipId,
        policy: RelationshipPolicy,
    ) -> Result<Self, ErrorCategory> {
        Self::on(Path::InPerson, role, own, peer, relationship, policy)
    }

    pub(super) fn on(
        path: Path,
        role: Role,
        own: Party,
        peer: Party,
        relationship: RelationshipId,
        policy: RelationshipPolicy,
    ) -> Result<Self, ErrorCategory> {
        own.refuse_repeated(&peer)?;
        if relationship.as_bytes() == &[0; 32] {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let mut exchange = Self {
            path,
            role,
            own,
            peer,
            relationship,
            policy,
            transcript: Vec::new(),
        };
        exchange.transcript = exchange.build_transcript()?;
        Ok(exchange)
    }

    /// Opens the pairing confirmation of the initiator, the first message with
    /// the relationship and the policy. Returns the challenge of the peer. The
    /// caller must also reject a relationship that this device made or
    /// accepted before ([`super::refuse_used_relationship`]), except in an
    /// exact copy of the accepted confirmation.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::MalformedInput`] if the message violates the
    ///   registry.
    /// - [`ErrorCategory::InvalidEvidence`] if it does not match the two
    ///   offers, or if a signature is not valid.
    pub fn respond(
        own: Party,
        peer: Party,
        confirmation: &Payload<'_>,
    ) -> Result<(Self, SecretBytes), ErrorCategory> {
        Self::respond_on(Path::InPerson, own, peer, confirmation)
    }

    pub(super) fn respond_on(
        path: Path,
        own: Party,
        peer: Party,
        confirmation: &Payload<'_>,
    ) -> Result<(Self, SecretBytes), ErrorCategory> {
        let domain = own.domain();
        let body = body(confirmation.message, domain.signed_object())?;
        let (transcript, policy, ..) = confirmation_fields(body)?;
        let relationship = transcript_relationship(transcript, label(path, domain))?;
        let policy = RelationshipPolicy::decode(domain, policy)?;
        let new = match path {
            Path::InPerson => Self::new,
            Path::Remote => Self::remote,
        };
        let exchange = new(Role::Responder, own, peer, relationship, policy)?;
        let challenge = exchange.verify_confirmation(confirmation)?;
        Ok((exchange, challenge))
    }

    /// The role of this device.
    #[must_use]
    pub const fn role(&self) -> Role {
        self.role
    }

    /// This device.
    #[must_use]
    pub const fn own(&self) -> &Party {
        &self.own
    }

    /// The other device.
    #[must_use]
    pub const fn peer(&self) -> &Party {
        &self.peer
    }

    /// The relationship.
    #[must_use]
    pub const fn relationship(&self) -> RelationshipId {
        self.relationship
    }

    /// The relationship policy that the initiator selected.
    #[must_use]
    pub const fn policy(&self) -> &RelationshipPolicy {
        &self.policy
    }

    /// The exact transcript. It has no secret.
    #[must_use]
    pub fn transcript(&self) -> &[u8] {
        &self.transcript
    }

    /// The SHA-512 hash of the transcript.
    #[must_use]
    pub fn transcript_hash(&self) -> [u8; 64] {
        digest(&self.transcript)
    }

    /// The `ToBeSigned` of the pairing confirmation (type 13) for the
    /// management keys. The bytes contain the secret challenge.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the challenge does not have 32
    /// bytes.
    pub fn confirmation(
        &self,
        challenge: &SecretBytes,
    ) -> Result<Zeroizing<Vec<u8>>, ErrorCategory> {
        let mut w = secret_writer();
        w.array(4)?;
        w.bytes(&self.transcript)?;
        w.bytes(&self.policy.encode(self.own.domain())?)?;
        w.uint(self.role.value())?;
        w.bytes(checked(challenge)?)?;
        self.object(self.role, Kind::Confirmation, &Zeroizing::new(w.finish()))
    }

    /// The `ToBeSigned` of the possession message (type 14) for the approval
    /// keys.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn possession(&self) -> Result<Zeroizing<Vec<u8>>, ErrorCategory> {
        self.object(
            self.role,
            Kind::Possession,
            &self.possession_body(self.role)?,
        )
    }

    /// The `ToBeSigned` of the key acknowledgment (type 12) for the management
    /// keys. The bytes contain the secret challenge of the peer.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the challenge does not have 32
    /// bytes.
    pub fn acknowledgment(
        &self,
        peer_challenge: &SecretBytes,
    ) -> Result<Zeroizing<Vec<u8>>, ErrorCategory> {
        let [initiator, responder] = self.parties();
        let mut w = secret_writer();
        w.array(6)?;
        w.bytes(self.own.offer().pairing.as_bytes())?;
        w.bytes(&self.transcript_hash())?;
        w.bytes(initiator.offer().bundle.as_bytes())?;
        w.bytes(responder.offer().bundle.as_bytes())?;
        w.uint(self.role.value())?;
        w.bytes(checked(peer_challenge)?)?;
        self.object(self.role, Kind::Acknowledgment, &Zeroizing::new(w.finish()))
    }

    /// Verifies the pairing confirmation of the peer and returns its challenge.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::MalformedInput`] if the message violates the
    ///   registry.
    /// - [`ErrorCategory::InvalidEvidence`] if a field is not the expected
    ///   value, if the role is the role of this device, or if a signature is
    ///   not valid.
    pub fn verify_confirmation(&self, payload: &Payload<'_>) -> Result<SecretBytes, ErrorCategory> {
        let body = self.open(Kind::Confirmation, payload)?;
        let (transcript, policy, role, challenge) = confirmation_fields(body)?;
        if role != self.role.peer()
            || transcript != self.transcript
            || policy != self.policy.encode(self.own.domain())?
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        SecretBytes::from_vec(challenge.to_vec())
    }

    /// Verifies the possession message of the peer.
    ///
    /// # Errors
    ///
    /// The errors of [`Self::verify_confirmation`].
    pub fn verify_possession(&self, payload: &Payload<'_>) -> Result<(), ErrorCategory> {
        let body = self.open(Kind::Possession, payload)?;
        if body != self.possession_body(self.role.peer())? {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(())
    }

    /// Verifies the key acknowledgment of the peer against the challenge that
    /// this device sent.
    ///
    /// # Errors
    ///
    /// The errors of [`Self::verify_confirmation`].
    pub fn verify_acknowledgment(
        &self,
        payload: &Payload<'_>,
        challenge: &SecretBytes,
    ) -> Result<(), ErrorCategory> {
        let body = self.open(Kind::Acknowledgment, payload)?;
        let [initiator, responder] = self.parties();
        let mut r = Reader::new(body);
        r.array(6)?;
        let pairing = PairingId::from_bytes(r.fixed()?);
        let transcript: [u8; 64] = r.fixed()?;
        let bundles = [
            KeyBundleHash::from_bytes(r.fixed()?),
            KeyBundleHash::from_bytes(r.fixed()?),
        ];
        let role = Role::from_value(r.uint()?)?;
        let received = exact_challenge(&mut r)?;
        r.finish()?;
        let current = checked(challenge).is_ok() && challenge.matches(received);
        if pairing != self.own.offer().pairing
            || transcript != self.transcript_hash()
            || bundles != [initiator.offer().bundle, responder.offer().bundle]
            || role != self.role.peer()
            || !current
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(())
    }

    const fn parties(&self) -> [&Party; 2] {
        match self.role {
            Role::Initiator => [&self.own, &self.peer],
            Role::Responder => [&self.peer, &self.own],
        }
    }

    const fn party(&self, role: Role) -> &Party {
        let [initiator, responder] = self.parties();
        match role {
            Role::Initiator => initiator,
            Role::Responder => responder,
        }
    }

    fn build_transcript(&self) -> Result<Vec<u8>, ErrorCategory> {
        let [initiator, responder] = self.parties().map(Party::offer);
        let domain = self.own.domain();
        let mut w = Writer::default();
        w.array(TRANSCRIPT_FIELDS)?;
        w.text(label(self.path, domain))?;
        w.bytes(initiator.pairing.as_bytes())?;
        w.bytes(&initiator.nonce)?;
        w.bytes(&responder.nonce)?;
        w.bytes(initiator.bundle.as_bytes())?;
        w.bytes(responder.bundle.as_bytes())?;
        w.bytes(initiator.member.as_bytes())?;
        w.bytes(responder.member.as_bytes())?;
        w.text(initiator.name.as_str())?;
        w.text(responder.name.as_str())?;
        w.bytes(self.relationship.as_bytes())?;
        w.bytes(initiator.route.as_bytes())?;
        w.bytes(responder.route.as_bytes())?;
        w.array(2)?;
        for profile in PROFILES {
            w.uint(profile)?;
        }
        w.bytes(self.policy.hash(domain)?.as_bytes())?;
        write_optional_hash(&mut w, initiator.biometric)?;
        write_optional_hash(&mut w, responder.biometric)?;
        Ok(w.finish())
    }

    fn possession_body(&self, sender: Role) -> Result<Vec<u8>, ErrorCategory> {
        let mut w = Writer::default();
        w.array(3)?;
        w.bytes(self.own.offer().pairing.as_bytes())?;
        w.bytes(&self.transcript_hash())?;
        w.bytes(self.party(sender).offer().bundle.as_bytes())?;
        Ok(w.finish())
    }

    fn object(
        &self,
        sender: Role,
        kind: Kind,
        body: &[u8],
    ) -> Result<Zeroizing<Vec<u8>>, ErrorCategory> {
        let party = self.party(sender);
        let domain = party.domain();
        let mut w = secret_writer();
        w.array(OBJECT_FIELDS)?;
        w.text(domain.signed_object())?;
        w.uint(PROTOCOL_VERSION)?;
        w.uint(SIGNATURE_PROFILE)?;
        for value in kind.values() {
            w.uint(value)?;
        }
        w.bytes(
            party
                .bundle()
                .signing_hash(domain, kind.purpose())?
                .as_bytes(),
        )?;
        w.bytes(party.bundle().device.as_bytes())?;
        w.bytes(self.party(sender.peer()).offer().member.as_bytes())?;
        w.bytes(self.relationship.as_bytes())?;
        w.array(2)?;
        w.uint(party.head().version.get())?;
        w.bytes(party.head().state_hash.as_bytes())?;
        w.array(3)?;
        w.uint(PAYLOAD_MESSAGE)?;
        w.bytes(body)?;
        w.null()?;
        Ok(Zeroizing::new(w.finish()))
    }

    /// Checks the envelope of a message of the peer and its two signatures.
    fn open<'a>(&self, kind: Kind, payload: &Payload<'a>) -> Result<&'a [u8], ErrorCategory> {
        let body = body(payload.message, self.peer.domain().signed_object())?;
        let expected = self.object(self.role.peer(), kind, body)?;
        if payload.evidence.is_some() || expected.as_slice() != payload.message {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let keys = match kind.purpose() {
            KeyPurpose::ApprovalSigning => &self.peer.bundle().approval,
            _ => &self.peer.bundle().management,
        };
        keys.verifying_key()?
            .verify(payload.message, payload.classic, payload.quantum)?;
        Ok(body)
    }
}

fn checked(challenge: &SecretBytes) -> Result<&[u8], ErrorCategory> {
    if challenge.len() == CHALLENGE_LEN {
        Ok(challenge.expose_secret())
    } else {
        Err(ErrorCategory::MalformedInput)
    }
}

fn exact_challenge<'a>(r: &mut Reader<'a>) -> Result<&'a [u8], ErrorCategory> {
    let challenge = r.bytes(CHALLENGE_LEN)?;
    if challenge.len() != CHALLENGE_LEN {
        return Err(ErrorCategory::MalformedInput);
    }
    Ok(challenge)
}

/// Reads the body of a signed object of a pairing. The caller compares the
/// other fields with the expected object.
fn body<'a>(message: &'a [u8], label: &str) -> Result<&'a [u8], ErrorCategory> {
    if message.len() > Exchange::MAX_MESSAGE_LEN {
        return Err(ErrorCategory::MalformedInput);
    }
    let mut r = Reader::new(message);
    r.array(OBJECT_FIELDS)?;
    if r.text(label.len())? != label {
        return Err(ErrorCategory::MalformedInput);
    }
    r.require(PROTOCOL_VERSION)?;
    r.require(SIGNATURE_PROFILE)?;
    r.uint()?;
    r.uint()?;
    r.fixed::<{ KeyBundleHash::LEN }>()?;
    for _ in 0..3 {
        r.fixed::<{ RelationshipId::LEN }>()?;
    }
    r.array(2)?;
    r.uint()?;
    r.fixed::<{ KeyBundleHash::LEN }>()?;
    r.array(3)?;
    r.require(PAYLOAD_MESSAGE)?;
    let body = r.bytes(Exchange::MAX_MESSAGE_LEN)?;
    r.null()?;
    r.finish()?;
    Ok(body)
}

type Confirmation<'a> = (&'a [u8], &'a [u8], Role, &'a [u8]);

fn confirmation_fields(body: &[u8]) -> Result<Confirmation<'_>, ErrorCategory> {
    let mut r = Reader::new(body);
    r.array(4)?;
    let transcript = r.bytes(Exchange::MAX_TRANSCRIPT_LEN)?;
    let policy = r.bytes(RelationshipPolicy::MAX_LEN)?;
    let role = Role::from_value(r.uint()?)?;
    let challenge = exact_challenge(&mut r)?;
    r.finish()?;
    Ok((transcript, policy, role, challenge))
}

/// Reads element 10 of a transcript. The caller compares the full transcript
/// with its own copy.
fn transcript_relationship(
    transcript: &[u8],
    label: &str,
) -> Result<RelationshipId, ErrorCategory> {
    let mut r = Reader::new(transcript);
    r.array(TRANSCRIPT_FIELDS)?;
    if r.text(label.len())? != label {
        return Err(ErrorCategory::MalformedInput);
    }
    for _ in 0..3 {
        r.fixed::<{ PairingId::LEN }>()?;
    }
    for _ in 0..2 {
        r.fixed::<{ KeyBundleHash::LEN }>()?;
    }
    for _ in 0..2 {
        r.fixed::<{ MemberReference::LEN }>()?;
    }
    for _ in 0..2 {
        r.text(super::Offer::MAX_NAME_LEN)?;
    }
    let relationship = RelationshipId::from_bytes(r.fixed()?);
    for _ in 0..2 {
        r.fixed::<{ RoutingReference::LEN }>()?;
    }
    Ok(relationship)
}
