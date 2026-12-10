// SPDX-License-Identifier: MPL-2.0

use super::*;
use crate::{api::Signatures, identity::Enrollment, pair::Pair};
use pact_crypto::provider::EntropyProvider;
use pact_protocol::{Decision, binding::LocalTime};
use pact_types::{PolicyHash, RelationshipId, RoutingReference};
use wire::{Pin, id, pack, unpack};
use zeroize::Zeroize;

impl State {
    pub(super) fn direct(
        &mut self,
        e: &Exchange,
        action: Action,
        input: &[u8],
    ) -> Result<Vec<Pin>> {
        let remote = self.remote()?;
        let head = id(&self.links[remote as usize].head)?;
        let transcript = self.transcript()?;
        match (self.step, action) {
            (Step::Direct, Action::Challenge) => {
                if !self.pending_packet.is_empty() && !self.proved {
                    self.output.clone_from(&self.pending_packet);
                    return Ok(Vec::new());
                }
                if !self.secret.is_empty() || self.proved {
                    return Err(Stale);
                }
                let mut secret = Zeroizing::new([0u8; 32]);
                SystemEntropy.fill(secret.as_mut())?;
                let recipient = self.card(remote)?;
                let (enc, ct) = capsule::encrypt(
                    &recipient.encryption,
                    &head,
                    &recipient.hash,
                    secret.as_ref(),
                )?;
                self.secret = Zeroizing::new(digest(secret.as_ref()).to_vec());
                let body = pack(&[&transcript, &enc, &ct])?;
                let signed = self.signed(e, remote, 11, &head, &body)?;
                self.output = self.seal(remote, true, &signed)?;
                self.pending_packet.clone_from(&self.output);
            }
            (Step::Direct, Action::Receive) => {
                let msg = self.open(e, remote, true, false, input)?;
                let to = self.local()?;
                if let Ok(body) = self.checked(remote, self.role, 11, &head, &msg) {
                    let [t, enc, ct] = unpack(body, [1024, 1120, 48])?;
                    if self.answered
                        || t != transcript.as_slice()
                        || enc.len() != 1120
                        || ct.len() != 48
                    {
                        return Err(Rejected);
                    }
                    let secret = e
                        .vault
                        .open_trial_challenge(self.generation, input, |seed| {
                            let key = capsule::Private::from_bytes(seed.expose_secret())
                                .map_err(|_| ErrorCategory::InvalidEvidence)?;
                            capsule::decrypt(&key, &head, &to.hash, enc, ct)
                                .map_err(|_| ErrorCategory::InvalidEvidence)
                        })?;
                    let proof = digest(&secret);
                    if secret.len() != 32 || self.secret.as_slice() == proof {
                        return Err(Rejected);
                    }
                    let ack = self.signed(e, remote, 12, &head, &pack(&[&transcript, &proof])?)?;
                    self.output = self.seal(remote, true, &ack)?;
                    self.answered = true;
                } else {
                    let body = self.checked(remote, self.role, 12, &head, &msg)?;
                    let [t, secret] = unpack(body, [1024, 64])?;
                    if self.proved
                        || self.secret.len() != 64
                        || t != transcript.as_slice()
                        || secret != self.secret.as_slice()
                    {
                        return Err(Rejected);
                    }
                    self.proved = true;
                    self.secret.zeroize();
                    self.pending_packet.clear();
                }
                if self.answered && self.proved {
                    self.step = Step::Active;
                    return self.pins(remote, true);
                }
            }
            (Step::Active, Action::Verify) if self.role == Role::Device => {
                let pair = self.direct_pair()?;
                let now = self.check_time(e)?;
                let msg = pair.request(now)?.to_be_signed()?;
                let content = self.sign_check(e, &msg)?;
                pair.bind(&content, true, self.check_time(e)?)?;
                self.output = self.seal(remote, true, &content)?;
                self.pending_packet.clone_from(&self.output);
                self.request = content;
                self.step = Step::Waiting;
            }
            (Step::Active, Action::Receive) if self.role == Role::Contact => {
                let content = self.open(e, remote, true, true, input)?;
                self.direct_pair()?
                    .bind(&content, false, self.check_time(e)?)?;
                self.request = content.to_vec();
                self.step = Step::Review;
            }
            (Step::Review, Action::Verify) => {
                let pair = self.direct_pair()?;
                let mut bound = pair.bind(&self.request, false, self.check_time(e)?)?;
                let route = pair.route(pact_types::Direction::Response, true);
                let pins = pair.reply_pins(true);
                let msg = pins.prepare(
                    &mut bound,
                    self.check_time(e)?,
                    &route,
                    Decision::Approve,
                    None,
                )?;
                let content = self.sign_check(e, &msg)?;
                pins.verify(
                    &mut bound,
                    self.check_time(e)?,
                    route.capsule,
                    &route,
                    &capsule::parse(&content)?,
                )?;
                self.output = self.seal(remote, true, &content)?;
                self.step = Step::Done;
            }
            (Step::Waiting, Action::Verify) => {
                self.output.clone_from(&self.pending_packet);
            }
            (Step::Waiting, Action::Receive) => {
                let content = self.open(e, remote, true, true, input)?;
                let pair = self.direct_pair()?;
                let mut bound = pair.bind(&self.request, true, self.check_time(e)?)?;
                let route = pair.route(pact_types::Direction::Response, false);
                let binding = pair.reply_pins(false).verify(
                    &mut bound,
                    self.check_time(e)?,
                    route.capsule,
                    &route,
                    &capsule::parse(&content)?,
                )?;
                self.pending_packet.clear();
                if binding.decision != Decision::Approve {
                    return Err(Rejected);
                }
                self.step = Step::Done;
            }
            _ => return Err(Stale),
        }
        Ok(vec![])
    }

    fn sign_check(&self, e: &Exchange, msg: &[u8]) -> Result<Vec<u8>> {
        let classic = e.callback(|n| n.sign_classic(msg.to_vec()))?;
        self.check_time(e)?;
        let quantum = e.callback(|n| n.sign_quantum(msg.to_vec()))?;
        capsule::signed(msg, &Signatures { classic, quantum }, None)
    }
    fn check_time(&self, e: &Exchange) -> Result<LocalTime> {
        let (boot, _) = e.vault.read_admission()?;
        let mut now = crate::session::now(e, boot.boot)?;
        now.elapsed =
            pact_types::MonotonicTime::from_origin(std::time::Duration::from_millis(boot.millis));
        Ok(now)
    }
    fn direct_pair(&self) -> Result<Pair> {
        let other = self.remote()?;
        let l = &self.links[other as usize];
        let head: [u8; 64] = id(&self.contact_head)?;
        let endpoint = |role, binding: &[u8]| -> Result<crate::pair::Identity> {
            let [g, reference, _] = unpack(binding, [8, 32, 32])?;
            let r = RoutingReference::from_bytes(id(reference)?);
            let mut identity = self.card(role)?.pin(
                &Enrollment {
                    generation: u64::from_be_bytes(id(g)?),
                    route: r,
                    response: r,
                    chain: vec![],
                    hash: Zeroizing::new(head),
                },
                head,
            )?;
            identity.head = self.accepted_head(role)?;
            if role == Role::Device {
                identity.member =
                    pact_types::MemberReference::from_bytes(self.card(Role::Broker)?.nonce);
            }
            Ok(identity)
        };
        Ok(Pair {
            local: endpoint(self.role, &l.mine)?,
            peer: endpoint(other, &l.theirs)?,
            relationship: RelationshipId::from_bytes(head[..32].try_into().map_err(|_| Rejected)?),
            policy: PolicyHash::from_bytes(head),
        })
    }
}
