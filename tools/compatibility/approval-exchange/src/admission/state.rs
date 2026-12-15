// SPDX-License-Identifier: MPL-2.0

use super::*;
use zeroize::Zeroize;

#[derive(Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum AdmissionRole {
    Broker,
    Device,
    Contact,
}
use AdmissionRole::{Broker, Contact, Device};

impl AdmissionRole {
    pub(super) fn read(n: u64) -> Result<Self> {
        [Broker, Device, Contact]
            .get(usize::try_from(n).map_err(|_| Rejected)?)
            .copied()
            .ok_or(Rejected)
    }
}

#[derive(Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum AdmissionAction {
    ReadCard,
    ConfirmPeer,
    ReadSetup,
    ConfirmLink,
    Consent,
    Admit,
    Receive,
    Challenge,
    Verify,
    Retry,
    Resend,
}
use AdmissionAction::*;

#[derive(uniffi::Record)]
pub struct AdmissionView {
    pub role: AdmissionRole,
    pub step: String,
    pub fingerprint: Option<String>,
    pub actions: Vec<AdmissionAction>,
    pub has_packet: bool,
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) enum Step {
    Card,
    First,
    Setup,
    Second,
    Proof,
    Admission,
    Notice,
    AskConsent,
    Permission,
    Pins,
    Submission,
    Introduction,
    Reply,
    Direct,
    Active,
    Review,
    Waiting,
    Done,
}
use Step::*;

impl Step {
    fn read(n: u64) -> Result<Self> {
        [
            Card,
            First,
            Setup,
            Second,
            Proof,
            Admission,
            Notice,
            Self::AskConsent,
            Permission,
            Pins,
            Submission,
            Introduction,
            Reply,
            Direct,
            Active,
            Review,
            Waiting,
            Done,
        ]
        .get(usize::try_from(n).map_err(|_| Rejected)?)
        .copied()
        .ok_or(Rejected)
    }
}

#[derive(Default)]
pub(super) struct Link {
    pub mine: Vec<u8>,
    pub theirs: Vec<u8>,
    pub head: Vec<u8>,
}

impl Drop for Link {
    fn drop(&mut self) {
        self.mine.zeroize();
        self.theirs.zeroize();
    }
}

pub(super) struct Delivery {
    pub input: [u8; 64],
    pub action: u64,
    pub packet: Vec<u8>,
}

pub(super) struct State {
    pub role: AdmissionRole,
    pub peer: AdmissionRole,
    pub step: Step,
    pub generation: u64,
    pub generations: [u64; 3],
    pub cards: [Vec<u8>; 3],
    pub links: [Link; 3],
    pub contact_head: Vec<u8>,
    pub event: Vec<u8>,
    pub proof: Vec<u8>,
    pub consent: Vec<u8>,
    pub offer: Vec<u8>,
    pub reply: Vec<u8>,
    pub request: Vec<u8>,
    pub deadline: Option<deadline::Window>,
    pub secret: Zeroizing<Vec<u8>>,
    pub pending_packet: Vec<u8>,
    pub answered: bool,
    pub proved: bool,
    pub output: Vec<u8>,
    pub history: Vec<Delivery>,
}

impl State {
    pub fn new(role: AdmissionRole, generation: u64, card: Vec<u8>) -> Self {
        let mut cards = [const { Vec::new() }; 3];
        cards[role as usize] = card;
        let mut generations = [0; 3];
        generations[role as usize] = generation;
        Self {
            role,
            peer: if role == Broker { Contact } else { Broker },
            step: Card,
            generation,
            generations,
            cards,
            links: Default::default(),
            contact_head: Vec::new(),
            event: vec![],
            proof: vec![],
            consent: vec![],
            offer: vec![],
            reply: vec![],
            request: vec![],
            deadline: None,
            secret: Zeroizing::default(),
            pending_packet: Vec::new(),
            answered: false,
            proved: false,
            output: vec![],
            history: vec![],
        }
    }

    pub(super) fn pinned_generation(&self, role: AdmissionRole) -> Result<u64> {
        let generation = self.generations[role as usize];
        if generation == 0 {
            return Err(Rejected);
        }
        Ok(generation)
    }

    pub(super) fn pin_generation(&mut self, role: AdmissionRole, generation: u64) -> Result<()> {
        let pin = &mut self.generations[role as usize];
        if generation == 0 || (*pin != 0 && *pin != generation) {
            return Err(Rejected);
        }
        *pin = generation;
        Ok(())
    }

    pub fn encode(&self) -> Result<Zeroizing<Vec<u8>>> {
        let mut w = Writer::default();
        w.array(22)?;
        w.uint(2)?;
        w.uint(self.role as u64)?;
        w.uint(self.peer as u64)?;
        w.uint(self.step as u64)?;
        w.uint(self.generation)?;
        w.array(3)?;
        for generation in self.generations {
            w.uint(generation)?;
        }
        w.array(3)?;
        for c in &self.cards {
            w.bytes(c)?;
        }
        w.array(3)?;
        for l in &self.links {
            w.array(3)?;
            w.bytes(&l.mine)?;
            w.bytes(&l.theirs)?;
            w.bytes(&l.head)?;
        }
        for b in [
            &self.contact_head,
            &self.event,
            &self.proof,
            &self.consent,
            &self.offer,
            &self.reply,
            &self.request,
            &*self.secret,
            &self.pending_packet,
        ] {
            w.bytes(b)?;
        }
        w.uint(self.answered.into())?;
        w.uint(self.proved.into())?;
        w.bytes(&self.output)?;
        w.array(self.history.len() as u64)?;
        for d in &self.history {
            w.array(3)?;
            w.bytes(&d.input)?;
            w.uint(d.action)?;
            w.bytes(&d.packet)?;
        }
        deadline::Window::write(self.deadline, &mut w)?;
        Ok(Zeroizing::new(w.finish()))
    }

    pub fn read(bytes: &[u8]) -> Result<Self> {
        let mut r = Reader::new(bytes);
        let version = r.array_in(21..=22)? - 20;
        r.require(version)?;
        let role = AdmissionRole::read(r.uint()?)?;
        let peer = AdmissionRole::read(r.uint()?)?;
        let step = Step::read(r.uint()?)?;
        let generation = r.uint()?;
        r.array(3)?;
        let generations = [r.uint()?, r.uint()?, r.uint()?];
        if generation == 0 || generations[role as usize] != generation {
            return Err(Rejected);
        }
        r.array(3)?;
        let mut cards = [const { Vec::new() }; 3];
        for c in &mut cards {
            *c = r.bytes(8192)?.to_vec();
        }
        r.array(3)?;
        let mut links: [Link; 3] = Default::default();
        for l in &mut links {
            r.array(3)?;
            l.mine = r.bytes(256)?.to_vec();
            l.theirs = r.bytes(256)?.to_vec();
            l.head = r.bytes(64)?.to_vec();
        }
        let contact_head = r.bytes(64)?.to_vec();
        let event = r.bytes(MAX)?.to_vec();
        let proof = r.bytes(MAX)?.to_vec();
        let consent = r.bytes(MAX)?.to_vec();
        let offer = r.bytes(MAX)?.to_vec();
        let reply = r.bytes(MAX)?.to_vec();
        let request = r.bytes(MAX)?.to_vec();
        let secret = Zeroizing::new(r.bytes(64)?.to_vec());
        let pending_packet = r.bytes(MAX)?.to_vec();
        let mut flag = || match r.uint()? {
            0 => Ok(false),
            1 => Ok(true),
            _ => Err(Rejected),
        };
        let answered = flag()?;
        let proved = flag()?;
        let output = r.bytes(MAX)?.to_vec();
        let mut history = Vec::new();
        for _ in 0..r.array_in(0..=24)? {
            r.array(3)?;
            history.push(Delivery {
                input: r.fixed()?,
                action: r.uint()?,
                packet: r.bytes(MAX)?.to_vec(),
            });
        }
        let deadline = deadline::Window::read(&mut r, version, &request)?;
        r.finish()?;
        Ok(Self {
            role,
            peer,
            step,
            generation,
            generations,
            cards,
            links,
            contact_head,
            event,
            proof,
            consent,
            offer,
            reply,
            request,
            deadline,
            secret,
            pending_packet,
            answered,
            proved,
            output,
            history,
        })
    }

    pub fn actions(&self) -> Vec<AdmissionAction> {
        let mut actions = match self.step {
            Card => vec![ReadCard],
            First => vec![ConfirmPeer],
            Setup => vec![ReadSetup],
            Second => vec![ConfirmLink],
            Proof | Notice | Permission | Pins | Submission | Introduction | Reply => {
                vec![Receive]
            }
            Waiting => vec![Receive, Resend],
            Admission => vec![Admit],
            Step::AskConsent => vec![AdmissionAction::Consent],
            Direct => {
                let mut v = vec![Receive];
                if !self.proved {
                    v.push(Challenge);
                }
                v
            }
            Active if self.role == Device => vec![Verify],
            Active => vec![Receive],
            Review => vec![Verify],
            Done => vec![],
        };
        if self.history.iter().any(|h| !h.packet.is_empty()) {
            actions.push(Retry);
        }
        actions
    }

    pub fn view(&self) -> Result<AdmissionView> {
        let (step, fp) = match self.step {
            Card => ("Exchange public cards with the indicated peer", None),
            First => (
                "Compare the full public card fingerprint",
                Some(self.first()?),
            ),
            Setup => ("Exchange private link setup packets", None),
            Second => (
                "Compare the full private link fingerprint",
                Some(self.second()?),
            ),
            Proof => ("Receive the new device's proofs of possession", None),
            Admission => ("Admit this device for contact checks only", None),
            Notice => ("Receive the signed device admission from the broker", None),
            Step::AskConsent => (
                "Allow the broker to share this contact with the admitted device",
                None,
            ),
            Permission => ("Read the contact's signed consent", None),
            Pins => ("Read the selected contact from the broker", None),
            Submission => ("Read the new device's offer for this contact", None),
            Introduction => ("Read the broker's addressed introduction", None),
            Reply => ("Read the contact's direct reply", None),
            Direct => (
                "Exchange direct X-Wing challenges and acknowledgments",
                None,
            ),
            Active => ("Direct route confirmed for a test contact check", None),
            Review => ("Confirm receipt of the direct contact check", None),
            Waiting => ("Read the signed reply on the new route", None),
            Done => ("Trial completed", None),
        };
        let name = match self.peer {
            Broker => "D1",
            Device => "D2",
            Contact => "contact",
        };
        let candidate = if matches!(self.step, Admission | AskConsent) {
            Some(crate::pairing::fingerprint(
                self.card(Device)?.bundle(None)?.0.as_bytes(),
            ))
        } else {
            None
        };
        Ok(AdmissionView {
            role: self.role,
            step: if let Some(id) = candidate {
                format!("{step}. D2 bundle {id}")
            } else if matches!(self.step, Card | First | Setup | Second) {
                format!("{step} ({name})")
            } else {
                step.into()
            },
            fingerprint: fp.map(|f| crate::pairing::fingerprint(&f)),
            actions: self.actions(),
            has_packet: !self.output.is_empty(),
        })
    }
}
