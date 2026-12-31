// SPDX-License-Identifier: MPL-2.0

//! The items of the pairing registry for a device card. A trial phone has one
//! device, the first state version and one policy, so its card and its offer
//! values give all items again.

use crate::{
    TrialPublicKeys,
    capsule::Public,
    error::{Result, TrialError::Rejected},
    identity::{Card, Enrollment},
    pairing::GENERATION,
};
use hpke::{Deserializable, Serializable};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::{SystemEntropy, digest};
use pact_protocol::{
    binding::{CapsuleBinding, Direction, Endpoint, Route},
    pairing::{Exchange, Offer, Party, Role},
};
use pact_trust::{
    ApprovalPermission, DeviceEntry, DeviceKeyBundle, Domain, IdentityPolicy, RelationshipPolicy,
    SigningKeys, TrustState,
};
use pact_types::{
    DeviceEpoch, PairingId, PolicyVersion, RelationshipId, RoutingReference, TrustStateVersion,
};
use zeroize::Zeroizing;

pub(crate) const DOMAIN: Domain = Domain::TRIAL;
const VERSION: u64 = 1;
const SEAL_PROFILE: u64 = 2;

/// The values of one offer that are not on the card.
#[derive(Clone, PartialEq, Eq)]
pub(crate) struct Terms {
    pub(crate) pairing: PairingId,
    pub(crate) nonce: [u8; 32],
    pub(crate) route: RoutingReference,
    /// The biometric approval key of this relationship (ADR-054).
    pub(crate) biometric: Option<SigningKeys>,
}

impl Terms {
    pub(crate) fn fresh(pairing: PairingId) -> Result<Self> {
        Ok(Self {
            pairing,
            nonce: SystemEntropy::public_bytes()?,
            route: RoutingReference::from_bytes(SystemEntropy::public_bytes()?),
            biometric: None,
        })
    }

    pub(crate) fn of(party: &Party) -> Self {
        let offer = party.offer();
        Self {
            pairing: offer.pairing,
            nonce: offer.nonce,
            route: offer.route,
            biometric: party.biometric().cloned(),
        }
    }

    /// The routes that a pin keeps. The registry gives one route for each
    /// device. The trial also has a response route, and derives it.
    pub(crate) fn enrollment(&self, relationship: RelationshipId) -> Result<Zeroizing<Vec<u8>>> {
        Enrollment::encode(
            self.route,
            response_route(relationship, self.route)?,
            GENERATION,
            &self.nonce,
        )
    }

    /// Reads the offer values of a pin again.
    pub(crate) fn stored(
        pairing: PairingId,
        relationship: RelationshipId,
        enrollment: &Enrollment,
    ) -> Result<Self> {
        if enrollment.generation != GENERATION
            || enrollment.response != response_route(relationship, enrollment.route)?
        {
            return Err(Rejected);
        }
        Ok(Self {
            pairing,
            nonce: enrollment.nonce,
            route: enrollment.route,
            biometric: None,
        })
    }
}

/// Writes a biometric bundle, or no bytes.
pub(crate) fn write_biometric(w: &mut Writer, keys: Option<&SigningKeys>) -> Result<()> {
    match keys {
        Some(keys) => w.bytes(&keys.encode_biometric()?)?,
        None => w.bytes(&[])?,
    }
    Ok(())
}

pub(crate) fn read_biometric(r: &mut Reader<'_>) -> Result<Option<SigningKeys>> {
    let bytes = r.bytes(SigningKeys::MAX_BIOMETRIC_LEN)?;
    if bytes.is_empty() {
        return Ok(None);
    }
    Ok(Some(SigningKeys::decode_biometric(bytes)?))
}

/// The keys that the native side gave, as a signing bundle.
pub(crate) fn signing_keys(keys: &TrialPublicKeys) -> Result<SigningKeys> {
    Ok(SigningKeys::new(&keys.classic, &keys.quantum, VERSION)?)
}

fn response_route(
    relationship: RelationshipId,
    route: RoutingReference,
) -> Result<RoutingReference> {
    let mut w = Writer::default();
    w.array(3)?;
    w.text("Pact/Trial/PairingResponseRoute/1")?;
    w.bytes(relationship.as_bytes())?;
    w.bytes(route.as_bytes())?;
    let hash = digest(&w.finish());
    Ok(RoutingReference::from_bytes(
        *hash.first_chunk().ok_or(Rejected)?,
    ))
}

pub(crate) fn core(card: &Card) -> Result<DeviceKeyBundle> {
    Ok(DeviceKeyBundle {
        device: card.device,
        epoch: DeviceEpoch::new(VERSION),
        management: signing_keys(&card.management)?,
        approval: signing_keys(card.approval_keys())?,
        encryption_version: GENERATION,
        encryption: card.encryption.to_bytes().to_vec(),
        confirmation: None,
        policy: PolicyVersion::new(VERSION),
    })
}

const IDENTITY_POLICY: IdentityPolicy = IdentityPolicy {
    self_revocation: true,
};

pub(crate) fn state(core: &DeviceKeyBundle) -> Result<TrustState> {
    Ok(TrustState {
        version: TrustStateVersion::new(VERSION).ok_or(Rejected)?,
        policy: IDENTITY_POLICY.hash(DOMAIN)?,
        devices: vec![DeviceEntry {
            device: core.device,
            bundle: core.hash(DOMAIN)?,
            management: true,
            approval: ApprovalPermission::All,
        }],
    })
}

pub(crate) fn party(card: &Card, terms: &Terms) -> Result<Party> {
    let core = core(card)?;
    let offer = Offer {
        pairing: terms.pairing,
        nonce: terms.nonce,
        member: card.member(),
        route: terms.route,
        bundle: core.hash(DOMAIN)?,
        name: card.name.clone(),
        biometric: terms
            .biometric
            .as_ref()
            .map(|keys| core.biometric_hash(DOMAIN, keys))
            .transpose()?,
    };
    let state = state(&core)?;
    Ok(Party::new(
        DOMAIN,
        offer,
        core,
        terms.biometric.clone(),
        state,
        IDENTITY_POLICY,
    )?)
}

/// Makes the card of the peer. The rest of the trial path pins this card.
pub(crate) fn card(peer: &Party) -> Result<Card> {
    let keys = |keys: &SigningKeys| TrialPublicKeys {
        classic: keys.classic().to_vec(),
        quantum: keys.quantum().to_vec(),
    };
    let core = peer.bundle();
    let card = Card::read(&Card::encode(
        core.device.as_bytes(),
        peer.offer().member.as_bytes(),
        &keys(&core.approval),
        &keys(&core.management),
        &Public::from_bytes(&core.encryption).map_err(|_| Rejected)?,
        &peer.offer().name,
    )?)?;
    if party(&card, &Terms::of(peer))? != *peer {
        return Err(Rejected);
    }
    Ok(card)
}

/// The route of a pairing message, before the contact is trusted.
pub(crate) fn provisional(sender: &Party, recipient: &Party) -> Route {
    let endpoint = |party: &Party| Endpoint {
        device: party.bundle().device,
        epoch: party.bundle().epoch,
    };
    Route {
        capsule: CapsuleBinding {
            reference: recipient.offer().route,
            profile: SEAL_PROFILE,
        },
        direction: Direction::Request,
        relationship: RelationshipId::from_bytes(*recipient.offer().pairing.as_bytes()),
        sender: endpoint(sender),
        recipient: endpoint(recipient),
        bundle: recipient.offer().bundle,
        generation: GENERATION,
    }
}

/// What a pin keeps of its pairing in person, next to the two cards and the
/// two enrollments. Together they give the transcript again.
pub(crate) struct Met {
    pub(crate) role: Role,
    pub(crate) pairing: PairingId,
    pub(crate) policy: RelationshipPolicy,
    pub(crate) former: Vec<Former>,
}

/// An ended relationship with the same device. Its values stay rejected, and
/// the history still shows its decisions.
#[derive(Clone, Copy)]
pub(crate) struct Former {
    pub(crate) id: [u8; 32],
    pub(crate) routes: [RoutingReference; 2],
}

impl Met {
    pub(crate) const MAX_FORMER: usize = 16;

    pub(crate) fn write(met: Option<&Self>, w: &mut Writer) -> Result<()> {
        let Some(met) = met else {
            w.array(0)?;
            return Ok(());
        };
        w.array(4)?;
        w.uint(met.role.value())?;
        w.bytes(met.pairing.as_bytes())?;
        w.bytes(&met.policy.encode(DOMAIN)?)?;
        w.array(u64::try_from(met.former.len()).map_err(|_| Rejected)?)?;
        for old in &met.former {
            w.array(3)?;
            w.bytes(&old.id)?;
            for route in &old.routes {
                w.bytes(route.as_bytes())?;
            }
        }
        Ok(())
    }

    pub(crate) fn read(r: &mut Reader<'_>) -> Result<Option<Self>> {
        match r.array_in(0..=4)? {
            0 => return Ok(None),
            4 => (),
            _ => return Err(Rejected),
        }
        let mut met = Self {
            role: Role::from_value(r.uint()?)?,
            pairing: PairingId::from_bytes(r.fixed()?),
            policy: super::flow::stored_policy(r.bytes(RelationshipPolicy::MAX_LEN)?)?,
            former: Vec::new(),
        };
        let limit = u64::try_from(Self::MAX_FORMER).map_err(|_| Rejected)?;
        for _ in 0..r.array_in(0..=limit)? {
            r.array(3)?;
            met.former.push(Former {
                id: r.fixed()?,
                routes: [
                    RoutingReference::from_bytes(r.fixed()?),
                    RoutingReference::from_bytes(r.fixed()?),
                ],
            });
        }
        Ok(Some(met))
    }

    /// Rebuilds the exchange of a pin. The caller compares the transcript.
    pub(crate) fn exchange(
        &self,
        relationship: RelationshipId,
        local: (&Card, &Enrollment, Option<&SigningKeys>),
        peer: (&Card, &Enrollment, Option<&SigningKeys>),
    ) -> Result<Exchange> {
        let side = |(card, enrollment, biometric): (&Card, &Enrollment, Option<&SigningKeys>)| {
            let mut terms = Terms::stored(self.pairing, relationship, enrollment)?;
            terms.biometric = biometric.cloned();
            party(card, &terms)
        };
        Ok(Exchange::new(
            self.role,
            side(local)?,
            side(peer)?,
            relationship,
            self.policy.clone(),
        )?)
    }
}
