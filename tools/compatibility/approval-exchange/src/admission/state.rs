// SPDX-License-Identifier: MPL-2.0

use super::*;

mod view;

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
    Decline,
}

#[derive(uniffi::Record)]
pub struct AdmissionView {
    pub role: AdmissionRole,
    pub step: AdmissionStep,
    /// The peer of a public card or private link step.
    pub peer: Option<AdmissionRole>,
    /// The bundle fingerprint of the new device, for an admission or consent decision.
    pub candidate: Option<String>,
    pub fingerprint: Option<String>,
    pub actions: Vec<AdmissionAction>,
    pub has_packet: bool,
    /// A fresh direct decision submits, prepares the packet and checks the handoff.
    pub decision_vault_checks: Option<u8>,
    pub deadline_seconds: Option<u64>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum AdmissionStep {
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
    Declined,
}
use AdmissionStep::*;

impl AdmissionStep {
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
            Declined,
        ]
        .get(usize::try_from(n).map_err(|_| Rejected)?)
        .copied()
        .ok_or(Rejected)
    }
}

#[derive(Default)]
pub(super) struct Link {
    pub mine: Zeroizing<Vec<u8>>,
    pub theirs: Zeroizing<Vec<u8>>,
    pub head: Vec<u8>,
}

pub(super) struct Delivery {
    pub input: [u8; 64],
    pub action: u64,
    pub packet: Vec<u8>,
}

pub(super) struct State {
    pub role: AdmissionRole,
    pub peer: AdmissionRole,
    pub step: AdmissionStep,
    pub generation: u64,
    pub generations: [u64; 3],
    pub cards: [Vec<u8>; 3],
    pub links: [Link; 3],
    pub contact_head: Vec<u8>,
    pub event: Vec<u8>,
    pub proof: Vec<u8>,
    pub consent: Vec<u8>,
    pub offer: Zeroizing<Vec<u8>>,
    pub reply: Zeroizing<Vec<u8>>,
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
            offer: Zeroizing::default(),
            reply: Zeroizing::default(),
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
        let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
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
        let step = AdmissionStep::read(r.uint()?)?;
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
            l.mine = Zeroizing::new(r.bytes(256)?.to_vec());
            l.theirs = Zeroizing::new(r.bytes(256)?.to_vec());
            l.head = r.bytes(64)?.to_vec();
        }
        let contact_head = r.bytes(64)?.to_vec();
        let event = r.bytes(MAX)?.to_vec();
        let proof = r.bytes(MAX)?.to_vec();
        let consent = r.bytes(MAX)?.to_vec();
        let offer = Zeroizing::new(r.bytes(MAX)?.to_vec());
        let reply = Zeroizing::new(r.bytes(MAX)?.to_vec());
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
}
