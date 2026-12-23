// SPDX-License-Identifier: MPL-2.0

use super::*;

impl Exchange {
    fn trial<T>(&self, operation: impl FnOnce(&mut Trial, &Journal) -> Result<T>) -> Result<T> {
        self.run_session(|s| operation(s.quorum.as_mut().ok_or(Stale)?, &s.journal))
    }
}

#[uniffi::export]
impl Exchange {
    pub fn quorum_start(
        &self,
        role: QuorumRole,
        scope: QuorumScope,
        common_circle: bool,
    ) -> Result<Vec<u8>> {
        self.run(|s| {
            let (generation, bytes) = s.pairing.take_trial_card(self)?;
            let (roster, file) = Roster::new(role, scope, common_circle, generation, &bytes)?;
            s.quorum = Some(Trial {
                roster,
                pins: None,
                own: None,
                accepted: None,
                outgoing: None,
                exports: Default::default(),
            });
            Ok(file)
        })
    }
    pub fn quorum_card(&self, packet: Vec<u8>) -> Result<Option<String>> {
        self.trial(|q, _| q.roster.add(&packet))
    }
    pub fn quorum_introduce(&self) -> Result<Vec<u8>> {
        self.trial(|q, _| q.roster.introduce())
    }
    pub fn quorum_intro(&self, packet: Vec<u8>) -> Result<Option<String>> {
        self.trial(|q, _| q.roster.inspect(self, &packet))
    }
    pub fn quorum_confirm(&self) -> Result<QuorumReview> {
        self.trial(|q, _| q.confirm(self))
    }
    pub fn quorum_vote(&self) -> Result<Option<Vec<u8>>> {
        self.trial(|q, j| q.vote(self, j))
    }
    pub fn quorum_collect(&self, packet: Vec<u8>) -> Result<QuorumResult> {
        self.trial(|q, _| q.collect(self, &packet))
    }
    pub fn quorum_send(&self, destination: QuorumRole) -> Result<Vec<u8>> {
        self.trial(|q, j| q.send(self, j, destination))
    }
    pub fn quorum_apply(&self, packet: Vec<u8>) -> Result<QuorumResult> {
        self.trial(|q, _| q.apply(self, &packet))
    }
    pub fn quorum_handoff(&self, packet: Vec<u8>) -> Result<()> {
        self.trial(|q, j| q.handoff(self, j, &packet))
    }
}
