// SPDX-License-Identifier: MPL-2.0

//! The maps of the request types of ADR-053.

use pact_types::ErrorCategory;

use super::{Value, assert_malformed, beneficiary, map, opinion, request, request_fields};
use crate::request::{ApprovalRequest, CallChannel, Intent};
use crate::review::FreshnessProfile;
use crate::text::CriticalText;

/// A request with the map of the intent type and one freshness value.
fn typed_request(intent_type: u64, intent: &[(u64, Value)], freshness: u64) -> Vec<u8> {
    let mut fields = request_fields(intent_type, map(intent));
    fields.iter_mut().find(|(k, _)| *k == 15).unwrap().1 = Value::Uint(freshness);
    map(&fields)
}

fn assert_positive(intent_type: u64, fields: &[(u64, Value)], intent: Intent) {
    let bytes = typed_request(intent_type, fields, 1);
    let expected = request(intent);
    assert_eq!(ApprovalRequest::decode(&bytes), Ok(expected.clone()));
    assert_eq!(expected.encode(), Ok(bytes));
}

#[test]
fn a_call_check_has_one_channel_and_is_interactive() {
    for (value, channel) in [(1, CallChannel::Voice), (2, CallChannel::Video)] {
        assert_positive(7, &[(1, Value::Uint(value))], Intent::CallCheck(channel));
    }
    assert_malformed(vec![
        ("channel 0", typed_request(7, &[(1, Value::Uint(0))], 1)),
        (
            "unknown channel",
            typed_request(7, &[(1, Value::Uint(3))], 1),
        ),
        ("missing channel", typed_request(7, &[], 1)),
        (
            "channel as text",
            typed_request(7, &[(1, Value::Text("1"))], 1),
        ),
        (
            "extra field",
            typed_request(7, &[(1, Value::Uint(1)), (2, Value::Uint(1))], 1),
        ),
        ("deferred", typed_request(7, &[(1, Value::Uint(1))], 2)),
    ]);
    let mut deferred = request(Intent::CallCheck(CallChannel::Voice));
    deferred.freshness = FreshnessProfile::Deferred;
    assert_eq!(deferred.encode(), Err(ErrorCategory::MalformedInput));
}

fn opinion_fields() -> Vec<(u64, Value)> {
    vec![
        (1, Value::Uint(50_000)),
        (2, Value::Text("GEL")),
        (3, Value::Raw(map(&beneficiary()))),
        (4, Value::Text("Rent for December")),
        (5, Value::Text("Caller from the bank")),
        (6, Value::Uint(1)),
    ]
}

fn opinion_request(edit: impl FnOnce(&mut Vec<(u64, Value)>)) -> Vec<u8> {
    let mut fields = opinion_fields();
    edit(&mut fields);
    typed_request(9, &fields, 1)
}

fn opinion_with(index: usize, value: Value) -> Vec<u8> {
    opinion_request(|fields| fields[index].1 = value)
}

fn text(value: &str) -> Value {
    let mut w = pact_codec::Writer::default();
    w.text(value).unwrap();
    Value::Raw(w.finish())
}

#[test]
fn a_payment_opinion_has_the_terms_and_the_claimed_requester() {
    assert_positive(9, &opinion_fields(), Intent::PaymentOpinion(opinion()));
    let mut deferred = request(Intent::PaymentOpinion(opinion()));
    deferred.freshness = FreshnessProfile::Deferred;
    assert_eq!(
        ApprovalRequest::decode(&typed_request(9, &opinion_fields(), 2)),
        Ok(deferred)
    );
    let long_label = "a".repeat(129);
    let long_critical = "a".repeat(CriticalText::MAX_LEN + 1);
    let mut payee = beneficiary();
    payee[2].1 = text(&long_critical);
    let mut wallet = beneficiary();
    wallet[0].1 = Value::Uint(2);
    assert_malformed(vec![
        ("amount 0", opinion_with(0, Value::Uint(0))),
        (
            "unknown beneficiary kind",
            opinion_with(2, Value::Raw(map(&wallet))),
        ),
        (
            "payee name above its limit",
            opinion_with(2, Value::Raw(map(&payee))),
        ),
        (
            "purpose above its limit",
            opinion_with(3, text(&long_critical)),
        ),
        (
            "requester above its limit",
            opinion_with(4, text(&long_label)),
        ),
        (
            "requester with an outer space",
            opinion_with(4, text("Bank ")),
        ),
        (
            "requester with a line break",
            opinion_with(4, text("Ba\nk")),
        ),
        ("unknown formatting rules", opinion_with(5, Value::Uint(2))),
        (
            "missing claimed requester",
            opinion_request(|fields| {
                fields.remove(4);
            }),
        ),
        (
            "extra field",
            opinion_request(|fields| fields.push((7, Value::Uint(1)))),
        ),
    ]);
    let mut long = opinion();
    long.claimed_requester = CriticalText::new(long_label).unwrap();
    assert_eq!(
        request(Intent::PaymentOpinion(long)).encode(),
        Err(ErrorCategory::MalformedInput)
    );
}
