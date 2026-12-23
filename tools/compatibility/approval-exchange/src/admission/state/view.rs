// SPDX-License-Identifier: MPL-2.0

use super::*;
use AdmissionAction::*;

impl State {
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
            AskConsent => vec![AdmissionAction::Consent],
            Direct => {
                let mut v = vec![Receive];
                if !self.proved {
                    v.push(Challenge);
                }
                v
            }
            Active if self.role == Device => vec![Verify],
            Active => vec![Receive],
            Review => vec![Verify, Decline],
            Done | Declined => vec![],
        };
        if self.history.iter().any(|h| !h.packet.is_empty()) {
            actions.push(Retry);
        }
        actions
    }

    pub fn view(&self) -> Result<AdmissionView> {
        let fingerprint = match self.step {
            First => Some(self.first()?),
            Second => Some(self.second()?),
            _ => None,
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
            step: self.step,
            peer: matches!(self.step, Card | First | Setup | Second).then_some(self.peer),
            candidate,
            fingerprint: fingerprint.map(|f| crate::pairing::fingerprint(&f)),
            actions: self.actions(),
            has_packet: !self.output.is_empty(),
            decision_vault_checks: self.actions().contains(&Verify).then_some(3),
            deadline_seconds: self.deadline.map(deadline::Window::expires_seconds),
        })
    }
}
