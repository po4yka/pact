// SPDX-License-Identifier: MPL-2.0

use super::{
    Authorization, Card, Command, File, Journal, Pairing, Pending, Rejected, Result, Stale,
    TrialExchange, TrialRemoteAction as Act, TrialRemoteView, attach, fingerprint, read, wire,
};
use crate::{identity::read_side, journal::reading, signer::local_time};
use pact_crypto::vault::digest;
use wire::{ANSWER, ENDORSED, INTRO, RECEIPT, sign_pair, verify_pair};

impl Pending {
    pub(super) fn screen(&self) -> &'static str {
        if self.finished {
            "saved"
        } else if !self.receipt.is_empty() {
            "receipt"
        } else if !self.received.is_empty() {
            if self.witness.is_empty() {
                "second"
            } else {
                "confirm"
            }
        } else if !self.sent.is_empty() {
            "introduction"
        } else if self.delivery.is_empty() {
            "plan"
        } else if self.answer.is_empty() {
            "offer"
        } else if !self.initiator && !self.reply_sent {
            "reply"
        } else {
            "first"
        }
    }

    pub(super) fn choose(&mut self, action: Act, delivery: &str, input: &[u8]) -> Result<()> {
        if action == Act::ReplySent {
            if self.screen() != "reply" {
                return Err(Stale);
            }
            self.reply_sent = true;
            return Ok(());
        }
        let verification = core::str::from_utf8(input).map_err(|_| Rejected)?;
        if !self.sent.is_empty()
            || delivery == verification
            || !matches!(delivery, "Telegram" | "Signal" | "iMessage" | "Other")
            || !matches!(verification, "Telegram" | "Signal" | "iMessage" | "Witness")
        {
            return Err(Rejected);
        }
        self.delivery = delivery.into();
        self.verification = verification.into();
        Ok(())
    }

    fn delegate(&mut self, j: &Journal, id: &[u8], input: &[u8], time: u64) -> Result<()> {
        let pin = j.active(id)?;
        j.check_operation(j.local_card()?.device, pin.device, false)?;
        let card = Card::read(&pin.peer)?;
        let file = read(input, time)?;
        if j.introductions.was_introduced(&pin.id)
            || pin.remote.is_some()
            || file.kind != ENDORSED
            || file.parent != card.hash
            || file.id != read(&self.offer, time)?.id
            || file.expires != read(&self.offer, time)?.expires
        {
            return Err(Rejected);
        }
        wire::check_signature(&card, file.content, &self.reference(time)?, true)?;
        self.witness = id.to_vec();
        self.method = format!(
            "{} · {}",
            card.name.as_str(),
            fingerprint(card.device.as_bytes())
        );
        Ok(())
    }

    fn packet(&self, kind: u64, content: &[u8], time: u64) -> Result<Vec<u8>> {
        let offer = read(&self.offer, time)?;
        File {
            kind,
            id: offer.id,
            expires: offer.expires,
            parent: &self.context()?,
            content,
        }
        .encode()
    }

    fn check<'a>(&self, kind: u64, bytes: &'a [u8], time: u64) -> Result<&'a [u8]> {
        let file = read(bytes, time)?;
        if self.packet(kind, file.content, time)? != bytes {
            return Err(Rejected);
        }
        Ok(file.content)
    }

    fn cards(&self, j: &Journal, time: u64) -> Result<(Card, Card)> {
        let a = read(&self.offer, time)?;
        let b = read(&self.answer, time)?;
        let (peer, local) = if self.initiator {
            (b.content, a.content)
        } else {
            (a.content, b.content)
        };
        let local = read_side(local)?.0;
        if j.profile.as_ref().ok_or(Stale)?.card != local {
            return Err(Stale);
        }
        let card = Card::read(read_side(peer)?.0)?;
        if j.pins
            .iter()
            .any(|pin| pin.device == card.device && (pin.revoked || !self.finished))
        {
            return Err(Rejected);
        }
        Ok((Card::read(local)?, card))
    }

    fn advance(&mut self, cmd: &Command<'_>, time: u64) -> Result<()> {
        let offer = read(&self.offer, time)?;
        let file = read(cmd.input, time)?;
        if self.answer.is_empty() {
            if file.kind != ANSWER
                || file.parent != digest(&self.offer)
                || file.expires != offer.expires
            {
                return Err(Rejected);
            }
            self.answer = cmd.input.to_vec();
        } else if !self.sent.is_empty() && self.received.is_empty() {
            self.received = self.check(INTRO, cmd.input, time)?.to_vec();
        } else {
            return Err(Stale);
        }
        Ok(())
    }

    fn first(
        &mut self,
        j: &Journal,
        cmd: &Command<'_>,
        time: u64,
        first: &[u8; 64],
        view: &mut TrialRemoteView,
    ) -> Result<bool> {
        if !self.delivery.is_empty()
            && matches!(cmd.action, Act::Compare | Act::Delegate)
            && (self.screen() != "first"
                || self.verification
                    != if cmd.action == Act::Delegate {
                        "Witness"
                    } else {
                        cmd.text
                    })
        {
            return Err(Rejected);
        }
        match cmd.action {
            Act::Compare => {
                if !matches!(cmd.text, "Signal" | "Telegram" | "iMessage" | "Other")
                    || cmd.input != self.code(first, !self.initiator)?.as_bytes()
                {
                    return Err(Rejected);
                }
                self.method = cmd.text.to_string();
            }
            Act::Delegate => self.delegate(j, cmd.witness, cmd.input, time)?,
            Act::Resume | Act::Open => {
                view.stage = "first".into();
                if !self.initiator {
                    view.packet.clone_from(&self.answer);
                }
                view.reference = self.reference(time)?;
                view.code = self.code(first, self.initiator)?;
                return Ok(false);
            }
            _ => return Err(Stale),
        }
        Ok(true)
    }

    fn verify_receipt(
        &mut self,
        ctx: &mut Step<'_>,
        cmd: &Command<'_>,
        head: &[u8; 64],
    ) -> Result<()> {
        let proof = self.check(RECEIPT, cmd.input, ctx.time)?;
        verify_pair(
            &ctx.peer,
            proof,
            &self.statement(head, !self.initiator, "Pact/Trial/RemoteConfirm/1")?,
        )?;
        if !self.finished {
            let start = reading(local_time(ctx.exchange)?)?;
            ctx.pair.pair()?;
            ctx.j.add(&ctx.pair)?;
            let pin = ctx.j.pins.last_mut().ok_or(Stale)?;
            pin.remote = Some(crate::TrialRemoteVerification {
                method: self.method.clone(),
                verified_millis: ctx.time,
            });
            pin.wait = Some(super::Wait {
                elapsed: start.elapsed,
                boot: start.boot,
                last: ctx.time,
            });
            self.finished = true;
        }
        Ok(())
    }

    fn final_step(
        &mut self,
        ctx: &mut Step<'_>,
        cmd: &Command<'_>,
        view: &mut TrialRemoteView,
    ) -> Result<()> {
        let head = ctx.pair.inspect(&self.received)?;
        if !self.receipt.is_empty() {
            match cmd.action {
                Act::Open => {
                    self.verify_receipt(ctx, cmd, &head)?;
                }
                Act::Resume => (),
                _ => return Err(Stale),
            }
        } else if cmd.action == Act::Sign {
            if self.witness.is_empty()
                && (cmd.text != self.method
                    || cmd.input != self.code(&head, !self.initiator)?.as_bytes())
            {
                return Err(Rejected);
            }
            let msg = self.statement(&head, self.initiator, "Pact/Trial/RemoteConfirm/1")?;
            let mut auth = Authorization::new(ctx.exchange, cmd.signer, &ctx.j.original)?;
            let proof = sign_pair(&mut auth, &ctx.local, &msg)?;
            self.receipt = self.packet(RECEIPT, &proof, ctx.time)?;
        } else {
            if self.witness.is_empty() {
                view.stage = "second".into();
                view.code = self.code(&head, self.initiator)?;
            } else {
                view.stage = "confirm".into();
            }
            return Ok(());
        }
        if !self.finished && self.witness.is_empty() {
            view.code = self.code(&head, self.initiator)?;
        }
        view.stage = if self.finished { "saved" } else { "receipt" }.into();
        view.packet.clone_from(&self.receipt);
        Ok(())
    }

    fn prepare(
        &mut self,
        j: &Journal,
        cmd: &Command<'_>,
        time: u64,
        pair: &mut Pairing,
        view: &mut TrialRemoteView,
    ) -> Result<bool> {
        let (peer, own) = if self.initiator {
            (&self.answer, &self.offer)
        } else {
            (&self.offer, &self.answer)
        };
        let (card, biometric) = read_side(read(peer, time)?.content)?;
        pair.keep_biometric(read_side(read(own, time)?.content)?.1, biometric);
        let first = pair.compare(card)?;
        if self.sent.is_empty() {
            if !self.first(j, cmd, time, &first, view)? {
                return Ok(false);
            }
            self.intro = self.packet(INTRO, &pair.introduce()?, time)?;
            self.sent = pair.enrollment()?;
        } else {
            if matches!(cmd.action, Act::Compare | Act::Delegate) {
                return Err(Stale);
            }
            pair.resume_enrollment(&self.sent)?;
        }
        if self.received.is_empty() && self.witness.is_empty() {
            view.code = self.code(&first, self.initiator)?;
        }
        Ok(true)
    }

    pub(super) fn process(
        &mut self,
        exchange: &TrialExchange,
        j: &mut Journal,
        cmd: &Command<'_>,
        time: u64,
    ) -> Result<TrialRemoteView> {
        let mut view = TrialRemoteView {
            expires: read(&self.offer, time)?.expires,
            ..TrialRemoteView::default()
        };
        if cmd.action == Act::Open && self.receipt.is_empty() {
            self.advance(cmd, time)?;
        }
        if self.answer.is_empty() {
            if cmd.action != Act::Resume {
                return Err(Stale);
            }
            view.stage = "offer".into();
            view.packet.clone_from(&self.offer);
            return Ok(view);
        }
        let (local, peer) = self.cards(j, time)?;
        view.peer = format!(
            "{}\n{}",
            peer.name.as_str(),
            fingerprint(peer.device.as_bytes())
        );
        let mut pair = attach(exchange, j)?;
        if !self.prepare(j, cmd, time, &mut pair, &mut view)? {
            return Ok(view);
        }
        if !self.witness.is_empty() {
            check_witness(j, &self.witness)?;
        }
        view.method.clone_from(&self.method);
        view.packet.clone_from(&self.intro);
        if self.received.is_empty() {
            if cmd.action == Act::Sign {
                return Err(Stale);
            }
            view.stage = "introduction".into();
        } else {
            let mut step = Step {
                exchange,
                j,
                pair,
                local,
                peer,
                time,
            };
            self.final_step(&mut step, cmd, &mut view)?;
        }
        Ok(view)
    }
}

struct Step<'a> {
    exchange: &'a TrialExchange,
    j: &'a mut Journal,
    pair: Pairing,
    local: Card,
    peer: Card,
    time: u64,
}

fn check_witness(j: &Journal, id: &[u8]) -> Result<()> {
    let pin = j.active(id)?;
    if pin.remote.is_some() {
        return Err(Rejected);
    }
    j.check_operation(j.local_card()?.device, pin.device, false)
}
