// SPDX-License-Identifier: MPL-2.0

//! The request types of ADR-053 in the trial.

use super::{Ordering, Phone, TrialDecision, draft, meeting::meet_with_policy, remote};
use crate::{
    TrialContactDetail, TrialError, TrialExchange, TrialFactSubject, TrialIntentKind as Kind,
    TrialPaymentOpinion, TrialReviewTerms as Terms, error::Result, journal::Journal,
    signer::local_time, tests::payments::sign_content, trial_terms_preview,
};
use pact_protocol::{CallChannel, FreshnessProfile::Interactive, Intent, binding::Direction};
use pact_types::MemberReference;

pub(super) fn number() -> Terms {
    Terms::DetailsConfirmation {
        detail: TrialContactDetail::PhoneNumber {
            number: "+995555000111".into(),
        },
    }
}

fn account() -> Terms {
    Terms::DetailsConfirmation {
        detail: TrialContactDetail::BankAccount {
            account: "GE29NB0000000101904917".into(),
        },
    }
}

pub(super) fn opinion() -> Terms {
    Terms::PaymentOpinion {
        opinion: TrialPaymentOpinion {
            payment: draft(),
            claimed_requester: "A bank officer".into(),
        },
    }
}

/// Sends the terms from `a`, answers on `b` and reads the result on `a`. The
/// review must show the terms of the preview.
pub(super) fn exchange(
    a: &Phone,
    b: &Phone,
    id: &[u8],
    terms: Terms,
    deferred: bool,
    decision: TrialDecision,
) {
    let kind = match terms {
        Terms::DetailsConfirmation { .. } => Kind::DetailsConfirmation,
        _ => Kind::PaymentOpinion,
    };
    let shown = trial_terms_preview(terms.clone()).unwrap();
    let packet = a.selected(id).request_terms(terms, deferred).unwrap();
    b.selected(id).review(packet).unwrap();
    let peer = b.open();
    let review = peer.select(id.to_vec()).unwrap().review.unwrap();
    assert_eq!(review.terms, shown);
    let reply = peer.decide(review.operation_id, decision).unwrap();
    let result = a.selected(id).accept(reply).unwrap();
    assert_eq!(result.decision, Some(decision));
    assert!(result.facts.iter().any(|fact| fact.subject
        == TrialFactSubject::Meaning {
            intent: kind,
            decision: Some(decision),
        }));
    for phone in [a, b] {
        let row = &phone.open().history().unwrap()[0];
        assert_eq!(row.kind, kind);
        assert_eq!(row.extra.as_ref(), Some(&shown));
        assert!(!row.is_payment && row.payment.is_none());
    }
}

#[test]
fn met_contacts_ask_and_answer_both_new_types() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    assert_eq!(
        a.open().request_access(id.clone()).unwrap().kinds,
        [
            Kind::ContactCheck,
            Kind::ClaimConfirmation,
            Kind::ActionApproval,
            Kind::DeviceAdmission,
            Kind::DeviceRevocation,
            Kind::DetailsConfirmation,
            Kind::PaymentOpinion,
        ]
    );
    for deferred in [false, true] {
        for terms in [number(), account(), opinion()] {
            exchange(&a, &b, &id, terms, deferred, TrialDecision::Approve);
        }
    }
    exchange(&b, &a, &id, opinion(), false, TrialDecision::Decline);
}

#[test]
fn a_display_value_groups_the_account_and_the_amount() {
    let shown = trial_terms_preview(account()).unwrap();
    assert_eq!(
        shown,
        Terms::DetailsConfirmation {
            detail: TrialContactDetail::BankAccount {
                account: "GE29 NB00 0000 0101 9049 17".into(),
            },
        }
    );
    let Terms::PaymentOpinion { opinion: shown } = trial_terms_preview(opinion()).unwrap() else {
        panic!("the preview keeps the type");
    };
    assert_eq!(shown.payment.amount, "500.10\u{a0}GEL");
    assert_eq!(shown.claimed_requester, "A bank officer");
}

#[test]
fn a_bad_draft_stops_before_the_prompt_and_keeps_the_session() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let sender = a.selected(&id);
    let number = |number: &str| Terms::DetailsConfirmation {
        detail: TrialContactDetail::PhoneNumber {
            number: number.into(),
        },
    };
    let from = |claimed_requester: String| Terms::PaymentOpinion {
        opinion: TrialPaymentOpinion {
            payment: draft(),
            claimed_requester,
        },
    };
    for bad in [
        number("995555000111"),
        number("+0995555000111"),
        number("+995 555 000 111"),
        number("+1234567890123456"),
        from(String::new()),
        from("Bank ".into()),
        from("x".repeat(129)),
        Terms::ContactCheck,
    ] {
        assert_eq!(trial_terms_preview(bad.clone()), Err(TrialError::Rejected));
        for deferred in [false, true] {
            assert_eq!(
                sender.request_terms(bad.clone(), deferred),
                Err(TrialError::Rejected)
            );
        }
    }
    sender.request_terms(from("x".repeat(128)), false).unwrap();
}

/// Returns the request of a modified phone: a signed contact check that now has
/// another intent, which the rule of the contact does not permit.
fn forged(
    sender: &TrialExchange,
    intent: impl FnOnce(MemberReference, &Journal) -> Result<Intent>,
) -> Vec<u8> {
    sender
        .run(|session| {
            let pair = session.pairing.ready()?;
            let now = local_time(sender)?;
            let intent = intent(pair.local.member, &session.journal)?;
            assert!(pair.request(now, intent.clone(), Interactive).is_err());
            let mut signed = pair.request(now, Intent::ContactCheck, Interactive)?;
            signed.request.intent = intent;
            let content = sign_content(sender, &signed)?;
            session
                .pairing
                .seal(&pair.route(Direction::Request, true), &content)
        })
        .unwrap()
}

/// The trial refuses a call check in each direction, for a met contact with a
/// policy and for a remote contact after its wait.
#[test]
fn the_trial_rejects_a_call_check() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let met = (a.link(&b).unwrap(), &b);
    let far = (remote::contact(&a, &c), &c);
    for phone in [&a, &b, &c] {
        phone.clock.store(86_401_000, Ordering::SeqCst);
    }
    for (id, receiver) in [met, far] {
        let packet = forged(&a.selected(&id), |_, _| {
            Ok(Intent::CallCheck(CallChannel::Voice))
        });
        assert_eq!(
            receiver.selected(&id).review(packet).unwrap_err(),
            TrialError::Rejected
        );
    }
}

/// A contact that accepted a policy of the intent types 1 to 5 keeps it. Each
/// phone refuses the new types, as sender and as receiver (ADR-053, check 2).
#[test]
fn an_earlier_policy_refuses_the_new_types() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let (id, _) = meet_with_policy(&a, &b, &[1, 2, 3, 4, 5]);
    for (sender, receiver) in [(&a, &b), (&b, &a)] {
        for terms in [number(), opinion()] {
            let from = sender.selected(&id);
            let kinds = from.request_access(id.clone()).unwrap().kinds;
            assert!(!kinds.contains(&Kind::DetailsConfirmation));
            assert!(!kinds.contains(&Kind::PaymentOpinion));
            assert_eq!(
                from.request_terms(terms.clone(), false),
                Err(TrialError::Rejected)
            );
            let again = sender.selected(&id);
            let packet = forged(&again, |payer, journal| terms.intent(payer, journal));
            assert_eq!(
                receiver.selected(&id).review(packet).unwrap_err(),
                TrialError::Rejected
            );
        }
    }
}

/// A restore keeps the signed terms. Both phones erase them after their time.
#[test]
fn the_terms_of_the_new_types_survive_a_restore_until_they_expire() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    exchange(&a, &b, &id, account(), false, TrialDecision::Approve);
    exchange(&a, &b, &id, opinion(), true, TrialDecision::Decline);
    let shown = [opinion(), account()].map(|terms| trial_terms_preview(terms).unwrap());

    let restored = Phone::new(4);
    let archive = a.open().export_archive(true).unwrap();
    restored
        .open()
        .restore_archive(
            archive.file().unwrap(),
            archive.take_recovery_key().unwrap(),
            "New".into(),
        )
        .unwrap();
    let rows = restored.open().recovered_data().unwrap().history;
    assert_eq!(rows.len(), shown.len());
    for (row, terms) in rows.iter().zip(&shown) {
        assert_eq!(row.extra.as_ref(), Some(terms));
    }

    for phone in [&a, &restored] {
        phone
            .clock
            .store(pact_trust::TERMS_MILLIS, Ordering::SeqCst);
    }
    for rows in [
        a.open().history().unwrap(),
        restored.open().recovered_data().unwrap().history,
    ] {
        assert!(rows.iter().all(|row| row.extra.is_none()));
        let kinds: Vec<_> = rows.iter().map(|row| row.kind).collect();
        assert_eq!(kinds, [Kind::PaymentOpinion, Kind::DetailsConfirmation]);
    }
}
