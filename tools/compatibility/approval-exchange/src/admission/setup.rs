// SPDX-License-Identifier: MPL-2.0

use super::*;
use hpke::Deserializable;
use wire::{Pin, id, pack, unpack};

impl State {
    pub fn card_file(&self) -> Result<Vec<u8>> {
        Ok(pack(&[&[self.role as u8], &self.cards[self.role as usize]])?.to_vec())
    }
    fn ordered(&self, other: &[u8], mine: &[u8]) -> Result<[u8; 64]> {
        let (local, peer) = (self.role as usize, self.peer as usize);
        let (a, b) = if local < peer {
            (mine, other)
        } else {
            (other, mine)
        };
        Ok(digest(&pack(&[
            &[(local.min(peer)) as u8, local.max(peer) as u8],
            a,
            b,
        ])?))
    }
    pub fn first(&self) -> Result<[u8; 64]> {
        self.ordered(
            &self.cards[self.peer as usize],
            &self.cards[self.role as usize],
        )
    }
    pub fn second(&self) -> Result<[u8; 64]> {
        let link = &self.links[self.peer as usize];
        Ok(digest(&pack(&[
            &self.first()?,
            &self.ordered(&link.theirs, &link.mine)?,
        ])?))
    }
    pub fn setup(&mut self, e: &Exchange, action: Action, input: &[u8]) -> Result<Vec<Pin>> {
        let i = self.peer as usize;
        match action {
            Action::ReadCard => {
                let [role, bytes] = unpack(input, [1, 8192])?;
                if role != [self.peer as u8] {
                    return Err(Rejected);
                }
                let peer = Card::read(bytes)?;
                for c in self.cards.iter().filter(|c| !c.is_empty()) {
                    let old = Card::read(c)?;
                    if peer.device == old.device
                        || peer.nonce == old.nonce
                        || peer.encryption == old.encryption
                        || peer.shares_signing_key(&old)
                    {
                        return Err(Rejected);
                    }
                }
                self.cards[i] = bytes.to_vec();
                self.step = AdmissionStep::First;
            }
            Action::ConfirmPeer => {
                let binding = self.make_binding()?;
                let (enc, ct) = capsule::encrypt(
                    &self.card(self.peer)?.encryption,
                    &self.first()?,
                    &self.local()?.hash,
                    &binding,
                )?;
                self.links[i].mine = binding;
                self.output = pack(&[&enc, &ct])?.to_vec();
                self.step = AdmissionStep::Setup;
            }
            Action::ReadSetup => {
                let [enc, ct] = unpack(input, [1120, 256])?;
                let info = self.first()?;
                let peer = self.card(self.peer)?;
                let binding = e
                    .vault
                    .open_trial_challenge(self.generation, input, |seed| {
                        let key = capsule::Private::from_bytes(seed.expose_secret())
                            .map_err(|_| ErrorCategory::InvalidEvidence)?;
                        capsule::decrypt(&key, &info, &peer.hash, enc, ct)
                            .map_err(|_| ErrorCategory::InvalidEvidence)
                    })?;
                let [generation, reference, nonce] = unpack(&binding, [8, 32, 32])?;
                id::<8>(generation)?;
                id::<32>(reference)?;
                id::<32>(nonce)?;
                for b in self
                    .links
                    .iter()
                    .flat_map(|l| [&l.mine, &l.theirs])
                    .filter(|b| !b.is_empty())
                {
                    let [_, r, n] = unpack(b, [8, 32, 32])?;
                    if r == reference || n == nonce {
                        return Err(Rejected);
                    }
                }
                self.links[i].theirs = binding;
                self.step = AdmissionStep::Second;
            }
            Action::ConfirmLink => {
                let [g, _, _] = unpack(&self.links[i].theirs, [8, 32, 32])?;
                self.pin_generation(self.peer, u64::from_be_bytes(id(g)?))?;
                self.links[i].head = self.second()?.to_vec();
                if self.role == Role::Contact || self.peer == Role::Contact {
                    self.contact_head.clone_from(&self.links[i].head);
                }
                let pins = self.pins(self.peer, false)?;
                match (self.role, self.peer) {
                    (Role::Broker, Role::Contact) => {
                        self.peer = Role::Device;
                        self.output = self.card_file()?;
                        self.step = AdmissionStep::Card;
                    }
                    (Role::Broker, Role::Device) => self.step = AdmissionStep::Proof,
                    (Role::Device, Role::Broker) => {
                        let proof = self.possession(e)?;
                        self.output = self.seal(Role::Broker, false, &proof)?;
                        self.step = AdmissionStep::Pins;
                    }
                    (Role::Contact, Role::Broker) => self.step = AdmissionStep::Notice,
                    _ => return Err(Rejected),
                }
                return Ok(pins);
            }
            _ => return Err(Rejected),
        }
        Ok(Vec::new())
    }
}
