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

    pub fn view(&self, language: crate::ExchangeLanguage) -> Result<AdmissionView> {
        let text = |en, ru| language.choose(en, ru);
        let (step, fp) = match self.step {
            Card => (
                text(
                    "Exchange public cards with the indicated peer",
                    "Обменяйтесь открытыми карточками с указанным участником",
                ),
                None,
            ),
            First => (
                text(
                    "Compare the full public card fingerprint",
                    "Сверьте весь отпечаток открытой карточки",
                ),
                Some(self.first()?),
            ),
            Setup => (
                text(
                    "Exchange private link setup packets",
                    "Обменяйтесь пакетами настройки частного канала",
                ),
                None,
            ),
            Second => (
                text(
                    "Compare the full private link fingerprint",
                    "Сверьте весь отпечаток частного канала",
                ),
                Some(self.second()?),
            ),
            Proof => (
                text(
                    "Receive the new device's proofs of possession",
                    "Получите доказательства владения ключами нового устройства",
                ),
                None,
            ),
            Admission => (
                text(
                    "Admit this device for contact checks only",
                    "Разрешите устройству только проверки контакта",
                ),
                None,
            ),
            Notice => (
                text(
                    "Receive the signed device admission from the broker",
                    "Получите от посредника подписанное разрешение для устройства",
                ),
                None,
            ),
            Step::AskConsent => (
                text(
                    "Allow the broker to share this contact with the admitted device",
                    "Разрешите посреднику передать этот контакт добавленному устройству",
                ),
                None,
            ),
            Permission => (
                text(
                    "Read the contact's signed consent",
                    "Прочитайте подписанное согласие контакта",
                ),
                None,
            ),
            Pins => (
                text(
                    "Read the selected contact from the broker",
                    "Прочитайте данные выбранного контакта от посредника",
                ),
                None,
            ),
            Submission => (
                text(
                    "Read the new device's offer for this contact",
                    "Прочитайте предложение нового устройства для этого контакта",
                ),
                None,
            ),
            Introduction => (
                text(
                    "Read the broker's addressed introduction",
                    "Прочитайте адресные данные знакомства от посредника",
                ),
                None,
            ),
            Reply => (
                text(
                    "Read the contact's direct reply",
                    "Прочитайте прямой ответ контакта",
                ),
                None,
            ),
            Direct => (
                text(
                    "Exchange direct X-Wing challenges and acknowledgments",
                    "Обменяйтесь прямыми запросами X-Wing и подтверждениями",
                ),
                None,
            ),
            Active => (
                text(
                    "Direct route confirmed for a test contact check",
                    "Прямой маршрут подтверждён для тестовой проверки контакта",
                ),
                None,
            ),
            Review => (
                text(
                    "D2 asks you to confirm receipt of this test contact check. No payment is authorized.",
                    "D2 просит подтвердить получение тестового запроса проверки контакта. Этот тест не разрешает никаких платежей.",
                ),
                None,
            ),
            Waiting => (
                text(
                    "Read the signed reply on the new route",
                    "Прочитайте подписанный ответ по новому маршруту",
                ),
                None,
            ),
            Done if self.role == Broker => (text("Trial completed", "Тест завершён"), None),
            Done if self.role == Contact => (
                text(
                    "You signed a confirmation for D2.",
                    "Вы подписали подтверждение для D2.",
                ),
                None,
            ),
            Done => (
                text(
                    "Carol confirmed the test contact check. Both signatures verified.",
                    "Кэрол подтвердила тестовую проверку контакта. Обе подписи проверены.",
                ),
                None,
            ),
            Declined if self.role == Contact => (
                text("You signed a decline for D2.", "Вы подписали отказ для D2."),
                None,
            ),
            Declined => (
                text(
                    "Carol declined the test contact check. Both signatures verified.",
                    "Кэрол отклонила тестовую проверку контакта. Обе подписи проверены.",
                ),
                None,
            ),
        };
        let name = match self.peer {
            Broker => "D1",
            Device => "D2",
            Contact => text("contact", "контакт"),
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
                format!("{step}. {} {id}", text("D2 bundle", "Набор ключей D2"))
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
