// SPDX-License-Identifier: MPL-2.0

//! The unfinished pairing in the encrypted journal. It has the exact bytes of
//! the last packet, so a resend makes no new signature.

use super::items::{DOMAIN, Terms, party, read_biometric, write_biometric};
use crate::{
    capsule,
    error::{
        Result,
        TrialError::{Rejected, Stale},
    },
    identity::Card,
    journal::{Id, Secret},
};
use pact_codec::{Reader, Writer};
use pact_crypto::{secret::SecretBytes, vault::SystemEntropy};
use pact_protocol::pairing::{Action, Exchange, KnownDevice, Party, Role};
use pact_trust::RelationshipPolicy;
use pact_types::{PairingId, RelationshipId, RoutingReference};
use zeroize::{Zeroize, Zeroizing};

pub(crate) const MAX_STATE: usize = 65_536;
const MAX_CARD: usize = 8192;
const FIELDS: u64 = 12;
/// The fields with a biometric key (ADR-054).
const KEYED_FIELDS: u64 = 13;

/// What the user selected before the pairing.
#[derive(Clone, Copy, PartialEq, Eq)]
pub(crate) enum Choice {
    New,
    Replace(Id),
    Change(Id),
}

impl Choice {
    pub(crate) const fn contact(&self) -> Option<&Id> {
        match self {
            Self::New => None,
            Self::Replace(id) | Self::Change(id) => Some(id),
        }
    }

    /// The action of the registry for the selected contact.
    pub(super) fn action(&self, known: &[KnownDevice]) -> Result<Action<'static>> {
        let Some(id) = self.contact() else {
            return Ok(Action::NewContact);
        };
        let contact = known
            .iter()
            .find(|k| k.relationship.as_bytes() == id)
            .ok_or(Stale)?;
        Ok(match self {
            Self::Change(_) => Action::ChangeRelationship {
                member: contact.member,
                device: contact.device,
            },
            _ => Action::ReplaceContact {
                member: contact.member,
            },
        })
    }

    fn write(&self, w: &mut Writer) -> Result<()> {
        w.array(2)?;
        w.uint(match self {
            Self::New => 0,
            Self::Replace(_) => 1,
            Self::Change(_) => 2,
        })?;
        w.bytes(self.contact().map_or(&[][..], |id| id.as_slice()))?;
        Ok(())
    }

    fn read(r: &mut Reader<'_>) -> Result<Self> {
        r.array(2)?;
        let kind = r.uint()?;
        let id = optional(r)?;
        match (kind, id) {
            (0, None) => Ok(Self::New),
            (1, Some(id)) => Ok(Self::Replace(*id)),
            (2, Some(id)) => Ok(Self::Change(*id)),
            _ => Err(Rejected),
        }
    }
}

/// The position in the sequence of the registry.
#[derive(Clone, Copy, PartialEq, Eq)]
pub(crate) enum Stage {
    /// Shows the commitment and the items, and waits for the peer.
    Items,
    /// The user reviews the permissions before the first signatures.
    Review,
    /// Shows the signed messages and waits for the peer.
    Messages,
    /// The peer is verified. The initiator must sign its acknowledgment.
    Acknowledge,
    /// The contact is stored. The initiator shows the last message.
    Done,
}

impl Stage {
    const ALL: [Self; 5] = [
        Self::Items,
        Self::Review,
        Self::Messages,
        Self::Acknowledge,
        Self::Done,
    ];
}

pub(crate) struct Pending {
    pub(super) role: Role,
    pub(super) choice: Choice,
    pub(super) stage: Stage,
    pub(super) own: Terms,
    /// The secret of this phone. The acknowledgment of the peer must repeat it.
    pub(super) challenge: Zeroizing<Id>,
    pub(super) relationship: Option<RelationshipId>,
    pub(super) policy: Option<RelationshipPolicy>,
    pub(super) peer: Option<(Card, Terms)>,
    /// The secret of the peer, for the acknowledgment of this phone.
    pub(super) answer: Option<Zeroizing<Id>>,
    /// The hash of the last accepted packet.
    pub(super) input: Vec<u8>,
    /// The packet to show.
    pub(super) output: Vec<u8>,
}

impl Pending {
    pub(super) fn new(role: Role, choice: Choice, pairing: PairingId) -> Result<Self> {
        Ok(Self {
            role,
            choice,
            stage: Stage::Items,
            own: Terms::fresh(pairing)?,
            challenge: capsule::generate()?,
            relationship: None,
            policy: None,
            peer: None,
            answer: None,
            input: Vec::new(),
            output: Vec::new(),
        })
    }

    /// The initiator selects the relationship and the policy.
    pub(super) fn initiate(choice: Choice, policy: RelationshipPolicy) -> Result<Self> {
        let pairing = PairingId::from_bytes(SystemEntropy::public_bytes()?);
        let mut pending = Self::new(Role::Initiator, choice, pairing)?;
        pending.relationship = Some(RelationshipId::from_bytes(SystemEntropy::public_bytes()?));
        pending.policy = Some(policy);
        Ok(pending)
    }

    /// Sets another policy before the first signature.
    #[cfg(test)]
    pub(crate) fn limit(&mut self, policy: RelationshipPolicy) {
        self.policy = Some(policy);
    }

    /// Makes the first code of a modified phone, with values of its choice.
    #[cfg(test)]
    pub(crate) fn forge(
        &mut self,
        card: &Card,
        relationship: RelationshipId,
        route: Option<RoutingReference>,
    ) -> Result<()> {
        self.relationship = Some(relationship);
        self.own.route = route.unwrap_or(self.own.route);
        self.output = super::wire::items(&self.own_party(card)?, self.role)?;
        Ok(())
    }

    pub(super) fn own_party(&self, card: &Card) -> Result<Party> {
        party(card, &self.own)
    }

    pub(super) fn other_party(&self) -> Result<(&Card, Party)> {
        let (card, terms) = self.peer.as_ref().ok_or(Stale)?;
        Ok((card, party(card, terms)?))
    }

    pub(super) fn exchange(&self, card: &Card) -> Result<Exchange> {
        Ok(Exchange::new(
            self.role,
            self.own_party(card)?,
            self.other_party()?.1,
            self.relationship.ok_or(Stale)?,
            self.policy.clone().ok_or(Stale)?,
        )?)
    }

    pub(super) fn secret(value: &Zeroizing<Id>) -> Result<SecretBytes> {
        Ok(SecretBytes::from_vec(value.to_vec())?)
    }

    /// Whether the pairing ends or makes the relationship of this contact.
    pub(crate) fn concerns(&self, id: &[u8]) -> bool {
        self.choice.contact().is_some_and(|own| own == id)
            || self.relationship.is_some_and(|own| own.as_bytes() == id)
    }

    /// Whether the user still has to do a step.
    pub(crate) fn unfinished(&self) -> bool {
        self.stage != Stage::Done
    }

    /// The last field is there only with a biometric key, so that a pairing
    /// without one keeps its form.
    pub(crate) fn encode(&self) -> Result<Secret> {
        let mut w = Writer::with_cleanup(Zeroize::zeroize);
        let biometric = [
            self.own.biometric.as_ref(),
            self.peer.as_ref().and_then(|(_, t)| t.biometric.as_ref()),
        ];
        let keyed = biometric.iter().any(Option::is_some);
        w.array(if keyed { KEYED_FIELDS } else { FIELDS })?;
        w.uint(self.role.value())?;
        self.choice.write(&mut w)?;
        let stage = Stage::ALL.iter().position(|s| *s == self.stage);
        w.uint(u64::try_from(stage.ok_or(Rejected)?).map_err(|_| Rejected)?)?;
        w.bytes(self.own.pairing.as_bytes())?;
        write_values(&mut w, &self.own)?;
        w.bytes(self.challenge.as_slice())?;
        w.bytes(
            self.relationship
                .as_ref()
                .map_or(&[][..], |id| id.as_bytes()),
        )?;
        match &self.policy {
            Some(policy) => w.bytes(&policy.encode(DOMAIN)?)?,
            None => w.bytes(&[])?,
        }
        if let Some((card, terms)) = &self.peer {
            w.array(2)?;
            w.bytes(&card.bytes)?;
            write_values(&mut w, terms)?;
        } else {
            w.array(0)?;
        }
        w.bytes(self.answer.as_ref().map_or(&[][..], |id| id.as_slice()))?;
        w.bytes(&self.input)?;
        w.bytes(&self.output)?;
        if keyed {
            w.array(2)?;
            for keys in biometric {
                write_biometric(&mut w, keys)?;
            }
        }
        Ok(Zeroizing::new(w.finish()))
    }

    pub(crate) fn decode(bytes: &[u8]) -> Result<Self> {
        if bytes.len() > MAX_STATE {
            return Err(Rejected);
        }
        let mut r = Reader::new(bytes);
        let fields = r.array_in(FIELDS..=KEYED_FIELDS)?;
        let role = Role::from_value(r.uint()?)?;
        let choice = Choice::read(&mut r)?;
        let stage = usize::try_from(r.uint()?).map_err(|_| Rejected)?;
        let pairing = PairingId::from_bytes(r.fixed()?);
        let mut pending = Self {
            role,
            choice,
            stage: *Stage::ALL.get(stage).ok_or(Rejected)?,
            own: read_values(&mut r, pairing)?,
            challenge: Zeroizing::new(r.fixed()?),
            relationship: optional(&mut r)?.map(|id| RelationshipId::from_bytes(*id)),
            policy: read_policy(&mut r)?,
            peer: match r.array_in(0..=2)? {
                0 => None,
                2 => Some((
                    Card::read(r.bytes(MAX_CARD)?)?,
                    read_values(&mut r, pairing)?,
                )),
                _ => return Err(Rejected),
            },
            answer: optional(&mut r)?,
            input: r.bytes(64)?.to_vec(),
            output: r.bytes(MAX_STATE)?.to_vec(),
        };
        if fields > FIELDS {
            r.array(2)?;
            pending.own.biometric = read_biometric(&mut r)?;
            match (read_biometric(&mut r)?, &mut pending.peer) {
                (Some(keys), Some((_, terms))) => terms.biometric = Some(keys),
                (Some(_), None) => return Err(Rejected),
                (None, _) => (),
            }
        }
        r.finish()?;
        pending.check()?;
        Ok(pending)
    }

    /// Each stage has only the values that the earlier steps gave.
    fn check(&self) -> Result<()> {
        let agreed = self.relationship.is_some() && self.policy.is_some();
        let initiator = self.role == Role::Initiator;
        let valid = match self.stage {
            Stage::Items => initiator == agreed && initiator == self.peer.is_none(),
            Stage::Review | Stage::Messages => {
                agreed && self.peer.is_some() && initiator == self.answer.is_none()
            }
            Stage::Acknowledge => {
                initiator && agreed && self.peer.is_some() && self.answer.is_some()
            }
            Stage::Done => initiator && agreed && self.peer.is_some() && self.answer.is_none(),
        };
        let shows = matches!(self.stage, Stage::Items | Stage::Messages | Stage::Done);
        if !valid || (shows && self.output.is_empty()) {
            return Err(Rejected);
        }
        Ok(())
    }
}

fn write_values(w: &mut Writer, terms: &Terms) -> Result<()> {
    w.array(2)?;
    w.bytes(&terms.nonce)?;
    w.bytes(terms.route.as_bytes())?;
    Ok(())
}

fn read_values(r: &mut Reader<'_>, pairing: PairingId) -> Result<Terms> {
    r.array(2)?;
    Ok(Terms {
        pairing,
        nonce: r.fixed()?,
        route: RoutingReference::from_bytes(r.fixed()?),
        biometric: None,
    })
}

fn optional(r: &mut Reader<'_>) -> Result<Option<Zeroizing<Id>>> {
    let bytes = r.bytes(32)?;
    if bytes.is_empty() {
        return Ok(None);
    }
    Ok(Some(Zeroizing::new(
        bytes.try_into().map_err(|_| Rejected)?,
    )))
}

fn read_policy(r: &mut Reader<'_>) -> Result<Option<RelationshipPolicy>> {
    let bytes = r.bytes(RelationshipPolicy::MAX_LEN)?;
    if bytes.is_empty() {
        return Ok(None);
    }
    Ok(Some(super::flow::stored_policy(bytes)?))
}
