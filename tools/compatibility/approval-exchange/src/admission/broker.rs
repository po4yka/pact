// SPDX-License-Identifier: MPL-2.0

use super::*;
use Role::{Broker, Contact, Device};
use wire::{Pin, id, pack, unpack};

impl State {
    fn route_head(&self, role: Role) -> Result<[u8; 64]> {
        id(&self.links[role as usize].head)
    }

    /// The broker's original route references are never part of this commitment or disclosure.
    fn consent_body(&self, contact_head: &[u8; 64]) -> Result<Zeroizing<Vec<u8>>> {
        pack(&[
            &self.event_hash()?,
            contact_head,
            self.card(Broker)?.bundle(None)?.0.as_bytes(),
            self.card(Device)?.bundle(None)?.0.as_bytes(),
            self.card(Contact)?.bundle(None)?.0.as_bytes(),
            &self.pinned_generation(Broker)?.to_be_bytes(),
            &self.pinned_generation(Device)?.to_be_bytes(),
            &self.pinned_generation(Contact)?.to_be_bytes(),
            &[1, 2, 1],
        ])
    }
    pub(super) fn broker(
        &mut self,
        e: &Exchange,
        action: Action,
        packet: &[u8],
    ) -> Result<Vec<Pin>> {
        match (self.role, self.step, action) {
            (Broker, AdmissionStep::Proof, Action::Receive) => {
                let proof = self.open(e, Device, false, true, packet)?;
                self.verify_possession(&proof, &self.route_head(Device)?)?;
                self.proof = proof.to_vec();
                self.step = AdmissionStep::Admission;
            }
            (Broker, AdmissionStep::Admission, Action::Admit) => {
                self.event = self.issue_event(e)?;
                self.output = self.seal(Contact, false, &self.event)?;
                self.step = AdmissionStep::Permission;
            }
            (Contact, AdmissionStep::Notice, Action::Receive) => {
                let notice = self.open(e, Broker, false, true, packet)?;
                self.accept_event(&notice)?;
                self.step = AdmissionStep::AskConsent;
            }
            (Contact, AdmissionStep::AskConsent, Action::Consent) => {
                let head = self.route_head(Broker)?;
                let body = self.consent_body(&head)?;
                self.consent = self.signed(e, Broker, 5, &head, &body)?.to_vec();
                self.output = self.seal(Broker, false, &self.consent)?;
                self.step = AdmissionStep::Introduction;
            }
            (Broker, AdmissionStep::Permission, Action::Receive) => {
                let msg = self.open(e, Contact, false, true, packet)?;
                let head = self.route_head(Contact)?;
                if self.checked(Contact, Broker, 5, &head, &msg)?
                    != self.consent_body(&head)?.as_slice()
                {
                    return Err(Rejected);
                }
                self.consent = msg.to_vec();
                let data = pack(&[
                    &self.cards[Contact as usize],
                    &self.pinned_generation(Contact)?.to_be_bytes(),
                    &head,
                    &self.event,
                    &self.consent,
                ])?;
                let signed = self.signed(e, Device, 6, &self.route_head(Device)?, &data)?;
                self.output = self.seal(Device, false, &signed)?;
                self.step = AdmissionStep::Submission;
            }
            (Device, AdmissionStep::Pins, Action::Receive) => {
                let msg = self.open(e, Broker, false, true, packet)?;
                let (card, generation, head, notice, consent) = {
                    let data = self.checked(Broker, Device, 6, &self.route_head(Broker)?, &msg)?;
                    let [card, generation, head, notice, consent] =
                        unpack(data, [8192, 8, 64, 40_000, 8192])?;
                    (
                        card,
                        u64::from_be_bytes(id(generation)?),
                        id(head)?,
                        notice,
                        consent,
                    )
                };
                self.accept_event(notice)?;
                self.accept_card(Contact, card)?;
                self.pin_generation(Contact, generation)?;
                self.contact_head = head.to_vec();
                let binding = self.consent_body(&head)?;
                if self.checked(Contact, Broker, 5, &head, consent)? != binding.as_slice() {
                    return Err(Rejected);
                }
                self.consent = consent.to_vec();
                let context = digest(&binding);
                let mine = self.make_binding()?;
                let offer = pack(&[&context, &fresh()?, &mine])?;
                self.check_reference(self.role, &mine)?;
                self.links[Contact as usize] = state::Link {
                    head: context.to_vec(),
                    mine,
                    theirs: Zeroizing::default(),
                };
                let signed = self.signed(e, Contact, 7, &context, &offer)?;
                self.offer = offer;
                let submit = self.signed(e, Broker, 8, &self.route_head(Broker)?, &signed)?;
                self.output = self.seal(Broker, false, &submit)?;
                self.step = AdmissionStep::Reply;
            }
            (Broker, AdmissionStep::Submission, Action::Receive) => {
                let msg = self.open(e, Device, false, true, packet)?;
                let offer = self.checked(Device, Broker, 8, &self.route_head(Device)?, &msg)?;
                let ctx = digest(&self.consent_body(&self.route_head(Contact)?)?);
                let body = self.checked(Device, Contact, 7, &ctx, offer)?;
                self.verify_offer(&ctx, body)?;
                let intro = self.signed(e, Contact, 9, &self.route_head(Contact)?, offer)?;
                self.output = self.seal(Contact, false, &intro)?;
                self.step = AdmissionStep::Done;
            }
            (Contact, AdmissionStep::Introduction, Action::Receive) => {
                let msg = self.open(e, Broker, false, true, packet)?;
                let head = self.route_head(Broker)?;
                let signed = self.checked(Broker, Contact, 9, &head, &msg)?;
                let ctx = digest(&self.consent_body(&head)?);
                let body = self.checked(Device, Contact, 7, &ctx, signed)?;
                self.offer = Zeroizing::new(body.to_vec());
                let theirs = Zeroizing::new(self.verify_offer(&ctx, body)?.to_vec());
                let mine = self.make_binding()?;
                self.check_reference(self.role, &mine)?;
                if unpack(&mine, [8, 32, 32])?[1] == unpack(&theirs, [8, 32, 32])?[1] {
                    return Err(Rejected);
                }
                self.reply = pack(&[&digest(body), &mine])?;
                self.links[Device as usize] = state::Link {
                    head: ctx.to_vec(),
                    mine,
                    theirs,
                };
                let signed = self.signed(e, Device, 10, &ctx, &self.reply)?;
                self.output = self.seal(Device, true, &signed)?;
                self.finish_reply()?;
                self.step = AdmissionStep::Direct;
            }
            (Device, AdmissionStep::Reply, Action::Receive) => {
                let msg = self.open(e, Contact, true, false, packet)?;
                let ctx = self.route_head(Contact)?;
                let body = self.checked(Contact, Device, 10, &ctx, &msg)?;
                let [offer, theirs] = unpack(body, [64, 128])?;
                if offer != digest(&self.offer) {
                    return Err(Rejected);
                }
                self.check_reference(Contact, theirs)?;
                self.links[Contact as usize].theirs = Zeroizing::new(theirs.to_vec());
                self.reply = Zeroizing::new(body.to_vec());
                self.finish_reply()?;
                self.step = AdmissionStep::Direct;
            }
            _ => return Err(Stale),
        }
        Ok(Vec::new())
    }
    pub(super) fn accept_card(&mut self, role: Role, bytes: &[u8]) -> Result<()> {
        let card = Card::read(bytes)?;
        let previous = &self.cards[role as usize];
        if !previous.is_empty() {
            return if previous == bytes {
                Ok(())
            } else {
                Err(Rejected)
            };
        }
        for raw in self.cards.iter().filter(|v| !v.is_empty()) {
            let old = Card::read(raw)?;
            if card.device == old.device
                || card.nonce == old.nonce
                || card.encryption == old.encryption
                || card.shares_signing_key(&old)
            {
                return Err(Rejected);
            }
        }
        self.cards[role as usize] = bytes.to_vec();
        Ok(())
    }
    fn check_reference(&self, role: Role, binding: &[u8]) -> Result<()> {
        let [g, r, n] = unpack(binding, [8, 32, 32])?;
        if u64::from_be_bytes(id(g)?) != self.pinned_generation(role)? {
            return Err(Rejected);
        }
        id::<32>(r)?;
        id::<32>(n)?;
        for current in self
            .links
            .iter()
            .flat_map(|l| [&l.mine, &l.theirs])
            .filter(|b| !b.is_empty())
        {
            let fields = unpack(current, [8, 32, 32])?;
            if fields[1] == r || fields[2] == n {
                return Err(Rejected);
            }
        }
        Ok(())
    }
    fn verify_offer<'a>(&self, ctx: &[u8; 64], body: &'a [u8]) -> Result<&'a [u8]> {
        let [head, pair, binding] = unpack(body, [64, 32, 128])?;
        id::<32>(pair)?;
        if head != ctx {
            return Err(Rejected);
        }
        self.check_reference(Device, binding)?;
        Ok(binding)
    }
    pub(super) fn remote(&self) -> Result<Role> {
        match self.role {
            Device => Ok(Contact),
            Contact => Ok(Device),
            Broker => Err(Rejected),
        }
    }
    pub(super) fn transcript(&self) -> Result<Zeroizing<Vec<u8>>> {
        pack(&[&self.offer, &self.reply])
    }
    fn finish_reply(&mut self) -> Result<()> {
        let i = self.remote()? as usize;
        self.links[i].head = digest(&self.transcript()?).to_vec();
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn restored_offer_and_reply_require_the_pinned_recipient_generations() {
        let mut state = State::new(Broker, 9, Vec::new());
        state.pin_generation(Device, 11).unwrap();
        state.pin_generation(Contact, 17).unwrap();
        let restored = State::read(&state.encode().unwrap()).unwrap();
        let binding =
            |generation: u64| pack(&[&generation.to_be_bytes(), &[1; 32], &[2; 32]]).unwrap();
        let offer = |generation| pack(&[&[3; 64], &[4; 32], &binding(generation)]).unwrap();
        assert!(restored.verify_offer(&[3; 64], &offer(11)).is_ok());
        assert!(restored.verify_offer(&[3; 64], &offer(17)).is_err());
        assert!(restored.check_reference(Contact, &binding(17)).is_ok());
        assert!(restored.check_reference(Contact, &binding(11)).is_err());
        assert!(state.pin_generation(Device, 17).is_err());
        assert!(state.pin_generation(Contact, 0).is_err());
    }
}
