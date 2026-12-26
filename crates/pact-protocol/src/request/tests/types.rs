// SPDX-License-Identifier: MPL-2.0

//! The maps of the request types of ADR-053.

use pact_types::ErrorCategory;

use super::{Value, assert_malformed, beneficiary, map, opinion, request, request_fields};
use crate::details::{ContactDetail, PhoneNumber};
use crate::payment::BankAccount;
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

fn assert_deferred(intent_type: u64, fields: &[(u64, Value)], intent: Intent) {
    let mut expected = request(intent);
    expected.freshness = FreshnessProfile::Deferred;
    let bytes = typed_request(intent_type, fields, 2);
    assert_eq!(ApprovalRequest::decode(&bytes), Ok(expected));
}

fn text(value: &str) -> Value {
    let mut w = pact_codec::Writer::default();
    w.text(value).unwrap();
    Value::Raw(w.finish())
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
        ("channel as text", typed_request(7, &[(1, text("1"))], 1)),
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
        (2, text("GEL")),
        (3, Value::Raw(map(&beneficiary()))),
        (4, text("Rent for December")),
        (5, text("Caller from the bank")),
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

fn beneficiary_with(index: usize, value: Value) -> Value {
    let mut fields = beneficiary();
    fields[index].1 = value;
    Value::Raw(map(&fields))
}

#[test]
fn a_payment_opinion_has_the_terms_and_the_claimed_requester() {
    let intent = Intent::PaymentOpinion(opinion());
    assert_positive(9, &opinion_fields(), intent.clone());
    assert_deferred(9, &opinion_fields(), intent);
}

#[test]
fn a_payment_opinion_rejects_a_field_outside_its_rule() {
    let long_label = "a".repeat(129);
    let long_critical = "a".repeat(CriticalText::MAX_LEN + 1);
    let wallet = beneficiary_with(0, Value::Uint(2));
    let payee = beneficiary_with(2, text(&long_critical));
    assert_malformed(vec![
        ("amount 0", opinion_with(0, Value::Uint(0))),
        ("unknown beneficiary kind", opinion_with(2, wallet)),
        ("payee name above its limit", opinion_with(2, payee)),
        (
            "purpose above its limit",
            opinion_with(3, text(&long_critical)),
        ),
        (
            "requester above its limit",
            opinion_with(4, text(&long_label)),
        ),
        ("requester with a space", opinion_with(4, text("Bank "))),
        (
            "requester with a line break",
            opinion_with(4, text("Two\nlines")),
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

fn number(value: &str) -> Intent {
    let number = PhoneNumber::new(value.to_owned()).unwrap();
    Intent::DetailsConfirmation(ContactDetail::PhoneNumber(number))
}

fn account(value: &str) -> Intent {
    let account = BankAccount::new(value.to_owned()).unwrap();
    Intent::DetailsConfirmation(ContactDetail::BankAccount(account))
}

fn detail_fields(kind: u64, value: &str) -> [(u64, Value); 2] {
    [(1, Value::Uint(kind)), (2, text(value))]
}

#[test]
fn a_details_confirmation_has_a_phone_number_or_an_account() {
    for value in ["+1", "+995555000111", "+123456789012345"] {
        assert_positive(8, &detail_fields(1, value), number(value));
    }
    for value in [
        "GE29NB0000000101904917",
        "0012345678901234567890123456789012",
    ] {
        assert_positive(8, &detail_fields(2, value), account(value));
    }
    assert_deferred(8, &detail_fields(1, "+1"), number("+1"));
    assert_eq!(
        format!("{:?}", number("+1")),
        "DetailsConfirmation(PhoneNumber(PhoneNumber(..)))"
    );
}

#[test]
fn a_details_confirmation_rejects_a_value_outside_its_rule() {
    let cases = [
        ("kind 0", 0, "+1"),
        ("unknown kind", 3, "+1"),
        ("number without a plus", 1, "995555000111"),
        ("number with a first zero", 1, "+0995555000111"),
        ("number without a digit", 1, "+"),
        ("number with a space", 1, "+995 555"),
        ("number with a letter", 1, "+99A"),
        ("number with two plus signs", 1, "++1"),
        ("number above its limit", 1, "+1234567890123456"),
        ("empty account", 2, ""),
        ("number as an account", 2, "+995555000111"),
        ("account with a space", 2, "GE29 NB"),
        (
            "account above its limit",
            2,
            "11111111111111111111111111111111111",
        ),
    ];
    assert_malformed(
        cases
            .map(|(name, kind, value)| (name, typed_request(8, &detail_fields(kind, value), 1)))
            .into(),
    );
}

#[test]
fn a_details_confirmation_rejects_a_wrong_map() {
    let [kind, value] = detail_fields(1, "+1");
    assert_malformed(vec![
        ("missing value", typed_request(8, &[kind], 1)),
        ("missing kind", typed_request(8, &[value], 1)),
        (
            "extra field",
            typed_request(
                8,
                &[(1, Value::Uint(1)), (2, text("+1")), (3, Value::Uint(1))],
                1,
            ),
        ),
    ]);
}
