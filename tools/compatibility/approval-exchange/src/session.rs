// SPDX-License-Identifier: MPL-2.0

use crate::{
    api::{
        Exchange,
        ExchangeError::{Rejected, Stale},
        Result,
    },
    capsule,
    journal::Journal,
    pairing::{Pairing, fingerprint},
};
use pact_crypto::vault::{SystemEntropy, digest};
use pact_protocol::{
    Decision,
    binding::{AddressedRequest, Direction, LocalTime, ResponseBinding, Route},
    confirmation::Prompt,
    response,
};
use pact_types::{MonotonicTime, UtcTime};
use std::time::Duration;

struct Pending {
    hash: [u8; 64],
    request: Route,
    reply: Route,
}

struct Committed {
    signer: pact_types::KeyBundleHash,
    route: Route,
    binding: ResponseBinding<'static>,
    digest: [u8; 64],
}

enum State {
    Idle,
    Pending(AddressedRequest, Box<Pending>),
    Review(AddressedRequest),
    Sent(AddressedRequest, Box<Committed>),
    Accepted,
}

pub(crate) struct Session {
    pub(crate) pairing: Pairing,
    pub(crate) quorum: Option<crate::quorum::Trial>,
    update_id: u8,
    update_export: Option<[u8; 64]>,
    pub(crate) journal: Journal,
    state: State,
    boot: [u8; 32],
}

pub(crate) fn now(exchange: &Exchange, boot: [u8; 32]) -> Result<LocalTime> {
    let clock = exchange.callback(|n| n.clock())?;
    Ok(LocalTime {
        elapsed: MonotonicTime::from_origin(Duration::from_millis(clock.elapsed_millis)),
        utc: UtcTime::from_unix_epoch(Duration::from_millis(clock.utc_millis)),
        boot: Some(boot),
    })
}

fn sign(
    e: &Exchange,
    msg: &[u8],
    protected: bool,
    mut check: impl FnMut() -> Result<()>,
) -> Result<crate::api::Signatures> {
    check()?;
    let total = if protected { 3 } else { 2 };
    let classic =
        e.callback(|n| n.sign_classic(msg.to_vec(), crate::Authorization::new(total - 1, total)))?;
    check()?;
    if classic.is_empty() || classic.len() > 72 {
        return Err(Rejected);
    }
    let quantum =
        e.callback(|n| n.sign_quantum(msg.to_vec(), crate::Authorization::new(total, total)))?;
    check()?;
    if quantum.len() != 4627 {
        return Err(Rejected);
    }
    Ok(crate::api::Signatures { classic, quantum })
}

impl Session {
    pub fn handoff(&mut self, e: &Exchange, packet: &[u8]) -> Result<()> {
        self.check_export()?;
        match &mut self.state {
            State::Pending(bound, saved) if saved.hash == digest(packet) => {
                let pair = self.pairing.ready()?;
                if saved.request != pair.route(Direction::Request, true)
                    || saved.reply != pair.route(Direction::Response, false)
                {
                    return Err(Stale);
                }
                self.journal.read(1, &saved.hash)?;
                bound.check_deadline(self.pairing.registered_time(e, self.boot)?)?;
            }
            State::Sent(bound, sent) if sent.digest == digest(packet) => {
                let pair = self.pairing.ready()?;
                let current = pair.route(Direction::Response, true);
                if current != sent.route || sent.signer != pair.local.signer_hash {
                    return Err(Stale);
                }
                e.vault
                    .handoff_response(&sent.route, packet, &sent.digest, |_| {
                        self.journal
                            .read(2, &sent.digest)
                            .map(drop)
                            .map_err(|_| pact_types::ErrorCategory::StorageFailure)
                    })?;
                bound.check_release(
                    now(e, self.boot)?,
                    &sent.binding,
                    &sent.route,
                    Some(&current),
                )?;
            }
            _ => return Err(Stale),
        }
        Ok(())
    }

    pub fn new(directory: String) -> Result<Self> {
        Ok(Self {
            journal: Journal::new(&directory)?,
            pairing: Pairing::new()?,
            quorum: None,
            update_id: 2,
            update_export: None,
            state: State::Idle,
            boot: SystemEntropy::public_bytes()?,
        })
    }
    pub fn offer(&mut self, e: &Exchange) -> Result<Vec<u8>> {
        self.pairing.offer(e)
    }
    pub fn compare(&mut self, peer: &[u8]) -> Result<String> {
        self.pairing.compare(peer)
    }
    pub fn introduce(&mut self, e: &Exchange) -> Result<Vec<u8>> {
        self.pairing.introduce(e)
    }
    pub fn inspect(&mut self, e: &Exchange, bytes: &[u8]) -> Result<String> {
        self.pairing.inspect(e, bytes)
    }
    pub(crate) fn local_time(&self, e: &Exchange) -> Result<LocalTime> {
        now(e, self.boot)
    }
    pub fn trust(
        &mut self,
        e: &Exchange,
        app: Vec<u8>,
        status: Vec<u8>,
        at: u64,
        max_age: u64,
    ) -> Result<()> {
        self.pairing
            .trust(self.local_time(e)?, app, status, at, max_age)
    }
    pub fn pair(&mut self, e: &Exchange) -> Result<()> {
        self.pairing.pair(e, self.boot)
    }
    pub fn deadline_seconds(&self) -> Result<u64> {
        let (State::Pending(bound, _) | State::Review(bound) | State::Sent(bound, _)) = &self.state
        else {
            return Err(Stale);
        };
        Ok(bound.get().request.expires_at.since_unix_epoch().as_secs())
    }

    pub fn request(&mut self, e: &Exchange) -> Result<Vec<u8>> {
        self.check_export()?;
        if !matches!(self.state, State::Idle) {
            return Err(Stale);
        }
        let start = self.pairing.registered_time(e, self.boot)?;
        let request = self.pairing.ready()?.request(start)?;
        let mut deadline = pact_protocol::binding::Deadline::start(&request.request, start)?;
        let msg = request.to_be_signed()?;
        let sig = sign(e, &msg, false, || {
            Ok(deadline.check(self.pairing.registered_time(e, self.boot)?)?)
        })?;
        let content = capsule::signed(&msg, &sig, None)?;
        let pair = self.pairing.ready()?;
        let mut bound = pair.bind(&content, true, start)?;
        let route = pair.route(Direction::Request, true);
        let reply = pair.route(Direction::Response, false);
        bound.finish_signing(deadline, self.pairing.registered_time(e, self.boot)?)?;
        let packet = self.pairing.seal(&route, &content)?;
        e.save(&self.journal, 1, &packet)?;
        bound.check_deadline(self.pairing.registered_time(e, self.boot)?)?;
        self.state = State::Pending(
            bound,
            Box::new(Pending {
                hash: digest(&packet),
                request: route,
                reply,
            }),
        );
        Ok(packet)
    }

    pub fn review(&mut self, e: &Exchange, packet: &[u8]) -> Result<String> {
        self.check_export()?;
        if !matches!(self.state, State::Idle) {
            return Err(Stale);
        }
        let pair = self.pairing.ready()?;
        let route = pair.route(Direction::Request, false);
        let content = self.pairing.open(e, &route, packet)?;
        let mut bound = pair.bind(&content, false, now(e, self.boot)?)?;
        e.save(&self.journal, 1, packet)?;
        bound.check_deadline(now(e, self.boot)?)?;
        self.state = State::Review(bound);
        let source = fingerprint(route.sender.device.as_bytes());
        Ok(match e.language {
            crate::ExchangeLanguage::English => format!(
                "Test contact check\nFrom paired device {source}\nConfirm that you received this test request, or decline. No payment is authorized."
            ),
            crate::ExchangeLanguage::Russian => format!(
                "Тестовая проверка контакта\nОт сопряжённого устройства {source}\nПодтвердите получение тестового запроса или отклоните его. Этот тест не разрешает никаких платежей."
            ),
        })
    }

    pub fn reply(&mut self, e: &Exchange, approve: bool) -> Result<Vec<u8>> {
        self.check_export()?;
        let decision = if approve {
            Decision::Approve
        } else {
            Decision::Decline
        };
        let pair = self.pairing.ready()?;
        let route = pair.route(Direction::Response, true);
        if let State::Review(bound) = &mut self.state {
            bound.check_deadline(now(e, self.boot)?)?;
            let pins = pair.reply_pins(true);
            let proof = if pins.confirmation.is_some() {
                let prompt = Prompt::contact_check(bound, decision)?;
                let system = e.callback(|n| {
                    n.confirm(
                        prompt.text.clone(),
                        prompt.extra.clone(),
                        crate::Authorization::new(1, 3),
                    )
                })?;
                prompt.match_system(&system)?;
                bound.check_deadline(now(e, self.boot)?)?;
                let signature = e.callback(|n| n.sign_confirmation())?;
                Some(response::evidence(&system, &signature)?)
            } else {
                None
            };
            let msg = pins.prepare(
                bound,
                now(e, self.boot)?,
                &route,
                decision,
                proof.as_deref(),
            )?;
            let sig = sign(e, &msg, proof.is_some(), || {
                Ok(bound.check_deadline(now(e, self.boot)?)?)
            })?;
            let content = capsule::signed(&msg, &sig, proof.as_deref())?;
            let binding = pins.verify(
                bound,
                now(e, self.boot)?,
                route.capsule,
                &route,
                &capsule::parse(&content)?,
            )?;
            let packet = self.pairing.seal(&route, &content)?;
            bound.check_deadline(now(e, self.boot)?)?;
            e.save(&self.journal, 2, &packet)?;
            let State::Review(bound) = std::mem::replace(&mut self.state, State::Accepted) else {
                return Err(Stale);
            };
            self.state = State::Sent(
                bound,
                Box::new(Committed {
                    signer: pair.local.signer_hash,
                    route,
                    binding,
                    digest: digest(&packet),
                }),
            );
        }
        let State::Sent(_, committed) = &self.state else {
            return Err(Stale);
        };
        if committed.binding.decision != decision {
            return Err(Rejected);
        }
        self.resend_reply(e)
    }

    pub fn resend_reply(&mut self, e: &Exchange) -> Result<Vec<u8>> {
        let State::Sent(_, committed) = &self.state else {
            return Err(Stale);
        };
        let bytes = self.journal.read(2, &committed.digest)?;
        self.handoff(e, &bytes)?;
        Ok(bytes)
    }

    pub fn accept(&mut self, e: &Exchange, packet: &[u8]) -> Result<crate::ContactResult> {
        self.check_export()?;
        let State::Pending(bound, saved) = &mut self.state else {
            return Err(Stale);
        };
        bound.check_deadline(self.pairing.registered_time(e, self.boot)?)?;
        let pair = self.pairing.ready()?;
        if saved.request != pair.route(Direction::Request, true) {
            return Err(Stale);
        }
        let route = saved.reply;
        let content = self.pairing.open(e, &route, packet)?;
        let payload = capsule::parse(&content)?;
        let binding = pair.reply_pins(false).verify(
            bound,
            now(e, self.boot)?,
            route.capsule,
            &route,
            &payload,
        )?;
        let mut check = || -> Result<()> {
            bound.check_deadline(self.pairing.registered_time(e, self.boot)?)?;
            Ok(())
        };
        check()?;
        e.save(&self.journal, 2, packet)?;
        check()?;
        let decision = match binding.decision {
            Decision::Approve => crate::ContactDecision::Approved,
            Decision::Decline => crate::ContactDecision::Declined,
        };
        self.state = State::Accepted;
        Ok(crate::ContactResult {
            decision,
            device_id: fingerprint(route.sender.device.as_bytes()),
            trusted_display: binding.confirmation.is_some(),
        })
    }
}

impl Session {
    fn check_export(&self) -> Result<()> {
        if self.update_export.is_some() {
            return Err(Stale);
        }
        Ok(())
    }

    fn queue(&mut self, e: &Exchange, bytes: Vec<u8>) -> Result<Vec<u8>> {
        self.update_id = self.update_id.checked_add(1).ok_or(Stale)?;
        e.save(&self.journal, self.update_id, &bytes)?;
        self.update_export = Some(digest(&bytes));
        Ok(bytes)
    }

    pub fn rotate_key(&mut self, e: &Exchange) -> Result<Vec<u8>> {
        self.check_export()?;
        if !matches!(self.state, State::Idle | State::Pending(..)) {
            return Err(Stale);
        }
        let offer = self.pairing.rotate_key(e)?;
        self.queue(e, offer)
    }
    pub fn challenge_key(&mut self, e: &Exchange, packet: &[u8]) -> Result<Vec<u8>> {
        self.check_export()?;
        if !matches!(self.state, State::Idle | State::Sent(..) | State::Review(_)) {
            return Err(Stale);
        }
        let challenge = self.pairing.challenge_key(e, packet)?;
        if matches!(self.state, State::Review(_)) {
            self.state = State::Accepted;
        }
        self.queue(e, challenge)
    }
    pub fn prove_key(&mut self, e: &Exchange, packet: &[u8]) -> Result<Vec<u8>> {
        self.check_export()?;
        let proof = self.pairing.prove_key(e, packet)?;
        self.queue(e, proof)
    }
    pub fn accept_key(&mut self, e: &Exchange, packet: &[u8]) -> Result<()> {
        self.check_export()?;
        self.pairing.accept_key(e, packet)
    }
    pub fn handoff_update(&mut self, packet: &[u8]) -> Result<()> {
        let hash = self.update_export.take().ok_or(Stale)?;
        if hash != digest(packet) {
            return Err(Stale);
        }
        self.journal.read(self.update_id, &hash)?;
        Ok(())
    }
}
