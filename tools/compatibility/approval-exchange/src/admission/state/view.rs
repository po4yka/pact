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
            Review => vec![Verify, Decline],
            Done | Declined => vec![],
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
            Review => (
                "D2 asks you to confirm receipt of this test contact check. No payment is authorized.",
                None,
            ),
            Waiting => ("Read the signed reply on the new route", None),
            Done if self.role == Broker => ("Trial completed", None),
            Done if self.role == Contact => ("You signed a confirmation for D2.", None),
            Done => (
                "Carol confirmed the test contact check. Both signatures verified.",
                None,
            ),
            Declined if self.role == Contact => ("You signed a decline for D2.", None),
            Declined => (
                "Carol declined the test contact check. Both signatures verified.",
                None,
            ),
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
            decision_vault_checks: self.actions().contains(&Verify).then_some(3),
            deadline_seconds: self.deadline.map(deadline::Window::expires_seconds),
        })
    }
}
