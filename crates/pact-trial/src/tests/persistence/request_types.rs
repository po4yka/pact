// SPDX-License-Identifier: MPL-2.0

//! The trial does not offer the request types of ADR-053.

use super::{Phone, draft, remote};
use crate::{TrialError, signer::local_time, tests::payments::sign_content};
use pact_protocol::{
    CallChannel, ContactDetail, CriticalText, FreshnessProfile::Interactive, Intent,
    PaymentOpinion, PhoneNumber, binding::Direction,
};

/// The trial refuses these types in each direction, for a met contact with a
/// policy and for a remote contact without one.
#[test]
fn the_trial_rejects_a_type_that_it_does_not_offer_in_each_direction() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let met = (a.link(&b).unwrap(), &b);
    let far = (remote::contact(&a, &c), &c);
    let opinion = PaymentOpinion {
        claim: draft().claim().unwrap(),
        claimed_requester: CriticalText::new("Caller".to_owned()).unwrap(),
    };
    let number = PhoneNumber::new("+995555000111".to_owned()).unwrap();
    let intents = [
        Intent::CallCheck(CallChannel::Voice),
        Intent::DetailsConfirmation(ContactDetail::PhoneNumber(number)),
        Intent::PaymentOpinion(opinion),
    ];
    for (id, receiver) in [met, far] {
        for intent in intents.clone() {
            let sender = a.selected(&id);
            let packet = sender
                .run(|session| {
                    let pair = session.pairing.ready()?;
                    let now = local_time(&sender)?;
                    assert!(pair.request(now, intent.clone(), Interactive).is_err());
                    let mut signed = pair.request(now, Intent::ContactCheck, Interactive)?;
                    signed.request.intent = intent;
                    let content = sign_content(&sender, &signed)?;
                    session
                        .pairing
                        .seal(&pair.route(Direction::Request, true), &content)
                })
                .unwrap();
            assert_eq!(
                receiver.selected(&id).review(packet).unwrap_err(),
                TrialError::Rejected
            );
        }
    }
}
