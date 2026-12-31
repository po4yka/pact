// SPDX-License-Identifier: MPL-2.0

//! The steps of the registry on one phone. No step changes a contact before
//! the three messages of the peer are verified.

use super::{
    items::{self, DOMAIN, Met, Terms},
    state::{Choice, Pending, Stage},
    wire,
};
use crate::{
    capsule::{self, Private},
    devices::Authorization,
    error::{
        Result,
        TrialError::{Rejected, Stale},
    },
    identity::Card,
    journal::Biometric,
    journal::{Id, Journal, Pin, Secret},
    pair::POLICY_VERSION,
};
use pact_crypto::{secret::SecretBytes, vault::digest};
use pact_protocol::pairing::{Commitment, Exchange, Package, Party, Role};
use pact_trust::{RelationshipPolicy, SigningKeys};
use zeroize::Zeroizing;

/// The intent types of the trial path, and the types with a deferred answer.
const INTENTS: [u64; 7] = [1, 2, 3, 4, 5, 8, 9];
const DEFERRED: [u64; 4] = [1, 2, 8, 9];

/// The local side of a step.
pub(super) struct Local<'a> {
    pub(super) journal: &'a Journal,
    pub(super) card: Card,
    pub(super) key: Private,
}

impl<'a> Local<'a> {
    pub(super) fn new(journal: &'a Journal) -> Result<Self> {
        let profile = journal.profile.as_ref().ok_or(Stale)?;
        Ok(Self {
            journal,
            card: Card::read(&profile.card)?,
            key: capsule::derive(&profile.seed).0,
        })
    }
}

/// A trial phone has no Protected Confirmation key, it pins one version, and
/// it offers only the types of [`INTENTS`].
fn supported(policy: &RelationshipPolicy) -> bool {
    policy.version() == POLICY_VERSION
        && !policy.confirmation_required()
        && policy.intents().iter().all(|t| INTENTS.contains(t))
}

/// Reads a stored policy. A later build can store a type that this build does
/// not offer.
pub(super) fn stored_policy(bytes: &[u8]) -> Result<RelationshipPolicy> {
    let policy = RelationshipPolicy::decode(DOMAIN, bytes)?;
    if supported(&policy) {
        Ok(policy)
    } else {
        Err(Rejected)
    }
}

impl Pending {
    /// Makes the first code. The policy of the trial permits each intent type.
    pub(super) fn start(
        local: &Local<'_>,
        choice: Choice,
        biometric: Option<SigningKeys>,
    ) -> Result<Self> {
        local.journal.check_choice(&choice)?;
        let policy = RelationshipPolicy::new(POLICY_VERSION, &INTENTS, &DEFERRED, false)?;
        let mut pending = Self::initiate(choice, policy)?;
        pending.own.biometric = biometric;
        pending.output = wire::items(&pending.own_party(&local.card)?, pending.role)?;
        Ok(pending)
    }

    /// Reads the first code and makes the answer to it.
    pub(super) fn join(
        local: &Local<'_>,
        choice: Choice,
        biometric: Option<SigningKeys>,
        packet: &[u8],
    ) -> Result<Self> {
        local.journal.check_choice(&choice)?;
        let (commitment, package) = wire::read_items(packet)?;
        let mut pending = Self::new(Role::Responder, choice, commitment.pairing)?;
        pending.own.biometric = biometric;
        pending.accept_items(local, &commitment, &package)?;
        pending.output = wire::items(&pending.own_party(&local.card)?, pending.role)?;
        pending.input = digest(packet).to_vec();
        Ok(pending)
    }

    fn accept_items(
        &mut self,
        local: &Local<'_>,
        commitment: &Commitment,
        package: &Package,
    ) -> Result<()> {
        if commitment.role != self.role.peer() {
            return Err(Rejected);
        }
        let peer = Party::receive(DOMAIN, commitment, package)?;
        self.own_party(&local.card)?.refuse_repeated(&peer)?;
        self.peer = Some((items::card(&peer)?, Terms::of(&peer)));
        self.admit(local)
    }

    /// Checks the peer against the stored contacts. These can change between
    /// two steps, so each step repeats the check.
    fn admit(&self, local: &Local<'_>) -> Result<()> {
        let (card, peer) = self.other_party()?;
        local
            .journal
            .admit_met(&self.choice, self.relationship, card, &peer)
    }

    /// Verifies the next packet of the peer. The camera can read the last
    /// packet again, and this changes nothing. Returns the new contact after
    /// the last packet.
    pub(super) fn receive(&mut self, local: &Local<'_>, packet: &[u8]) -> Result<Option<Pin>> {
        let hash = digest(packet);
        if self.input == hash {
            return Ok(None);
        }
        let mut completed = None;
        match (self.role, self.stage) {
            (Role::Initiator, Stage::Items) => {
                let (commitment, package) = wire::read_items(packet)?;
                self.accept_items(local, &commitment, &package)?;
                self.stage = Stage::Review;
            }
            (Role::Responder, Stage::Items) => self.open_confirmation(local, packet)?,
            (Role::Initiator, Stage::Messages) => self.open_reply(local, packet)?,
            (Role::Responder, Stage::Messages) => {
                let exchange = self.exchange(&local.card)?;
                let [acknowledgment] =
                    wire::read_messages(&local.key, exchange.peer(), exchange.own(), packet)?;
                exchange.verify_acknowledgment(
                    &capsule::parse(&acknowledgment)?,
                    &Self::secret(&self.challenge)?,
                )?;
                self.admit(local)?;
                self.stage = Stage::Done;
                completed = Some(self.pin(&exchange)?);
            }
            _ => return Err(Stale),
        }
        self.input = hash.to_vec();
        self.output.clear();
        Ok(completed)
    }

    /// Steps 5 and 6 of the initiator, on the responder. An exact copy of the
    /// accepted packet does not get here, so it stays a resend.
    fn open_confirmation(&mut self, local: &Local<'_>, packet: &[u8]) -> Result<()> {
        let own = self.own_party(&local.card)?;
        let (_, peer) = self.other_party()?;
        let [confirmation, possession] = wire::read_messages(&local.key, &peer, &own, packet)?;
        let (exchange, challenge) = Exchange::respond(own, peer, &capsule::parse(&confirmation)?)?;
        exchange.verify_possession(&capsule::parse(&possession)?)?;
        if !supported(exchange.policy()) {
            return Err(Rejected);
        }
        if local
            .journal
            .used
            .contains(exchange.relationship().as_bytes())
        {
            return Err(Rejected);
        }
        self.relationship = Some(exchange.relationship());
        self.policy = Some(exchange.policy().clone());
        self.admit(local)?;
        self.answer = Some(keep(&challenge)?);
        self.stage = Stage::Review;
        Ok(())
    }

    /// Steps 5, 6 and 7 of the responder, on the initiator.
    fn open_reply(&mut self, local: &Local<'_>, packet: &[u8]) -> Result<()> {
        let exchange = self.exchange(&local.card)?;
        let [confirmation, possession, acknowledgment] =
            wire::read_messages(&local.key, exchange.peer(), exchange.own(), packet)?;
        let challenge = exchange.verify_confirmation(&capsule::parse(&confirmation)?)?;
        exchange.verify_possession(&capsule::parse(&possession)?)?;
        exchange.verify_acknowledgment(
            &capsule::parse(&acknowledgment)?,
            &Self::secret(&self.challenge)?,
        )?;
        self.answer = Some(keep(&challenge)?);
        self.stage = Stage::Acknowledge;
        Ok(())
    }

    /// The composite signatures of the next confirmation by the user.
    pub(super) const fn signatures(&self) -> u8 {
        match (self.stage, self.role) {
            (Stage::Review, Role::Initiator) => 2,
            (Stage::Review, Role::Responder) => 3,
            (Stage::Acknowledge, _) => 1,
            _ => 0,
        }
    }

    /// Signs the messages of this phone after the user confirmed. Returns the
    /// new contact with the last message of the initiator.
    pub(super) fn sign(
        &mut self,
        local: &Local<'_>,
        auth: &mut Authorization<'_>,
    ) -> Result<Option<Pin>> {
        self.admit(local)?;
        let exchange = self.exchange(&local.card)?;
        let mut signed = Vec::new();
        if self.stage == Stage::Review {
            let own = Self::secret(&self.challenge)?;
            signed.push(sign(auth, &exchange, &exchange.confirmation(&own)?, true)?);
            signed.push(sign(auth, &exchange, &exchange.possession()?, false)?);
        } else if self.stage != Stage::Acknowledge {
            return Err(Stale);
        }
        if let Some(answer) = &self.answer {
            let peer = Self::secret(answer)?;
            let message = exchange.acknowledgment(&peer)?;
            signed.push(sign(auth, &exchange, &message, true)?);
        }
        let (card, peer) = self.other_party()?;
        self.output = wire::messages(exchange.own(), (card, &peer), &signed)?;
        if self.stage == Stage::Review {
            self.stage = Stage::Messages;
            return Ok(None);
        }
        self.stage = Stage::Done;
        self.answer = None;
        self.challenge = Zeroizing::default();
        self.pin(&exchange).map(Some)
    }

    /// The contact to store. Its head is the hash of the transcript.
    fn pin(&self, exchange: &Exchange) -> Result<Pin> {
        let relationship = exchange.relationship();
        let (card, terms) = self.peer.as_ref().ok_or(Stale)?;
        Ok(Pin {
            remote: None,
            wait: None,
            previous: None,
            met: Some(Met {
                role: self.role,
                pairing: self.own.pairing,
                policy: exchange.policy().clone(),
                former: Vec::new(),
            }),
            device: card.device,
            id: *relationship.as_bytes(),
            peer: card.bytes.clone(),
            head: exchange.transcript_hash(),
            sent: self.own.enrollment(relationship)?,
            received: terms.enrollment(relationship)?,
            revoked: false,
            evidence: Vec::new(),
            rotation: crate::rotation::State::default(),
            live: None,
            biometric: Biometric {
                own: self.own.biometric.clone(),
                peer: terms.biometric.clone(),
                ignored: false,
            },
        })
    }
}

fn keep(challenge: &SecretBytes) -> Result<Zeroizing<Id>> {
    let bytes = challenge.expose_secret();
    Ok(Zeroizing::new(bytes.try_into().map_err(|_| Rejected)?))
}

/// Signs one message and checks the signature with the keys that the peer has.
fn sign(
    auth: &mut Authorization<'_>,
    exchange: &Exchange,
    message: &[u8],
    management: bool,
) -> Result<Secret> {
    let signed = Zeroizing::new(auth.sign(message, management)?);
    let payload = capsule::parse(&signed)?;
    let bundle = exchange.own().bundle();
    let keys = if management {
        &bundle.management
    } else {
        &bundle.approval
    };
    keys.verifying_key()?
        .verify(payload.message, payload.classic, payload.quantum)?;
    Ok(signed)
}

#[cfg(test)]
mod tests {
    use super::{DOMAIN, INTENTS, POLICY_VERSION, RelationshipPolicy, stored_policy, supported};

    #[test]
    fn a_policy_with_a_type_that_the_trial_does_not_offer_is_refused() {
        let policy =
            |intents: &[u64]| RelationshipPolicy::new(POLICY_VERSION, intents, &[], false).unwrap();
        let stored = |policy: RelationshipPolicy| stored_policy(&policy.encode(DOMAIN).unwrap());
        assert!(supported(&policy(&INTENTS)));
        assert!(stored(policy(&INTENTS)).is_ok());
        let call_check = policy(&[1, 7]);
        assert!(!supported(&call_check));
        assert!(stored(call_check).is_err());
    }
}
