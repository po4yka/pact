// SPDX-License-Identifier: MPL-2.0

use core::time::Duration;

use pact_codec::Writer;
use pact_types::{
    Challenge, DeviceEpoch, DeviceId, ErrorCategory, MemberReference, PolicyHash, PolicyVersion,
    RelationshipId, RequestId, ResponderSetHash, UtcTime,
};

use super::{ApprovalRequest, ClaimIntent, Intent, PaymentOpinion};
use crate::details::{ContactDetail, PhoneNumber};
use crate::money::{Amount, Currency, FormattingRules};
use crate::payment::{BankAccount, PaymentDetails};
use crate::review::{Decision, FreshnessProfile, PaymentClaim, PermittedDecisions};
use crate::text::CriticalText;

mod types;

pub(crate) const CONTACT_CHECK: &str = concat!(
    "b301010258201111111111111111111111111111111111111111111111111111",
    "1111111111110358202222222222222222222222222222222222222222222222",
    "2222222222222222220458203333333333333333333333333333333333333333",
    "3333333333333333333333330507065820444444444444444444444444444444",
    "4444444444444444444444444444444444075840555555555555555555555555",
    "5555555555555555555555555555555555555555555555555555555555555555",
    "5555555555555555555555555555555555555555085820666666666666666666",
    "666666666666666666666666666666666666666666666609010a010ba00c8201",
    "020d1a6b49d2000e1a6b49d32c0f011003115840777777777777777777777777",
    "7777777777777777777777777777777777777777777777777777777777777777",
    "777777777777777777777777777777777777777712011302",
);
const CLAIM_CONFIRMATION: &str = concat!(
    "b301010258201111111111111111111111111111111111111111111111111111",
    "1111111111110358202222222222222222222222222222222222222222222222",
    "2222222222222222220458203333333333333333333333333333333333333333",
    "3333333333333333333333330507065820444444444444444444444444444444",
    "4444444444444444444444444444444444075840555555555555555555555555",
    "5555555555555555555555555555555555555555555555555555555555555555",
    "5555555555555555555555555555555555555555085820666666666666666666",
    "666666666666666666666666666666666666666666666609020a010ba8015820",
    "4444444444444444444444444444444444444444444444444444444444444444",
    "0201035820888888888888888888888888888888888888888888888888888888",
    "88888888880419c350056347454c06a301010276474532394e42303030303030",
    "30313031393034393137036c4e696e6f2042657269647a65077152656e742066",
    "6f7220446563656d62657208010c8201020d1a6b49d2000e1a6b49d32c0f0110",
    "0311584077777777777777777777777777777777777777777777777777777777",
    "7777777777777777777777777777777777777777777777777777777777777777",
    "7777777712011302",
);

/// The encoded text one byte over the limit of critical text.
fn long_text() -> Value {
    let mut w = Writer::default();
    w.text(&"a".repeat(CriticalText::MAX_LEN + 1)).unwrap();
    Value::Raw(w.finish())
}

pub(crate) fn hex(text: &str) -> Vec<u8> {
    text.as_bytes()
        .chunks(2)
        .map(|pair| u8::from_str_radix(core::str::from_utf8(pair).unwrap(), 16).unwrap())
        .collect()
}

pub(crate) fn claim_intent() -> ClaimIntent {
    ClaimIntent {
        payer: MemberReference::from_bytes([0x88; 32]),
        claim: PaymentClaim {
            amount: Amount::new(
                50_000,
                Currency::from_code("GEL", FormattingRules::V1).unwrap(),
            )
            .unwrap(),
            rules: FormattingRules::V1,
            payee_name: CriticalText::new("Nino Beridze".to_owned()).unwrap(),
            payment_details: PaymentDetails::BankAccount(
                BankAccount::new("GE29NB0000000101904917".to_owned()).unwrap(),
            ),
            purpose: CriticalText::new("Rent for December".to_owned()).unwrap(),
        },
    }
}

pub(crate) fn phone() -> ContactDetail {
    ContactDetail::PhoneNumber(PhoneNumber::new("+995555000111".to_owned()).unwrap())
}

pub(crate) fn opinion() -> PaymentOpinion {
    PaymentOpinion {
        claim: claim_intent().claim,
        claimed_requester: CriticalText::new("Caller from the bank".to_owned()).unwrap(),
    }
}

pub(crate) fn request(intent: Intent) -> ApprovalRequest {
    ApprovalRequest {
        required_profiles: crate::RequiredProfiles::V1,
        request_id: RequestId::from_bytes([0x11; 32]),
        challenge: Challenge::from_bytes([0x22; 32]),
        initiator_device_id: DeviceId::from_bytes([0x33; 32]),
        initiator_device_epoch: DeviceEpoch::new(7),
        intended_responder: MemberReference::from_bytes([0x44; 32]),
        permitted_responder_set_hash: ResponderSetHash::from_bytes([0x55; 64]),
        relationship_id: RelationshipId::from_bytes([0x66; 32]),
        intent,
        allowed_decisions: PermittedDecisions::new(&[Decision::Approve, Decision::Decline])
            .unwrap(),
        issued_at: UtcTime::from_unix_epoch(Duration::from_hours(500_000)),
        expires_at: UtcTime::from_unix_epoch(Duration::from_mins(30_000_005)),
        freshness: FreshnessProfile::Interactive,
        request_policy_version: PolicyVersion::new(3),
        request_policy_hash: PolicyHash::from_bytes([0x77; 64]),
    }
}

/// One encoded value of a field, for the mutation of a vector.
enum Value {
    Uint(u64),
    Bytes(Vec<u8>),
    Text(&'static str),
    Raw(Vec<u8>),
}

fn encode(value: &Value) -> Vec<u8> {
    let mut w = Writer::default();
    match value {
        Value::Uint(n) => w.uint(*n).unwrap(),
        Value::Bytes(b) => w.bytes(b).unwrap(),
        Value::Text(t) => w.text(t).unwrap(),
        Value::Raw(raw) => return raw.clone(),
    }
    w.finish()
}

fn map(fields: &[(u64, Value)]) -> Vec<u8> {
    let mut w = Writer::default();
    w.map(u64::try_from(fields.len()).unwrap()).unwrap();
    let mut bytes = w.finish();
    for (key, value) in fields {
        bytes.extend(encode(&Value::Uint(*key)));
        bytes.extend(encode(value));
    }
    bytes
}

fn beneficiary() -> Vec<(u64, Value)> {
    vec![
        (1, Value::Uint(1)),
        (2, Value::Text("GE29NB0000000101904917")),
        (3, Value::Text("Nino Beridze")),
    ]
}

fn claim_fields() -> Vec<(u64, Value)> {
    vec![
        (1, Value::Bytes(vec![0x44; 32])),
        (2, Value::Uint(1)),
        (3, Value::Bytes(vec![0x88; 32])),
        (4, Value::Uint(50_000)),
        (5, Value::Text("GEL")),
        (6, Value::Raw(map(&beneficiary()))),
        (7, Value::Text("Rent for December")),
        (8, Value::Uint(1)),
    ]
}

fn request_fields(intent_type: u64, intent: Vec<u8>) -> Vec<(u64, Value)> {
    vec![
        (1, Value::Uint(1)),
        (2, Value::Bytes(vec![0x11; 32])),
        (3, Value::Bytes(vec![0x22; 32])),
        (4, Value::Bytes(vec![0x33; 32])),
        (5, Value::Uint(7)),
        (6, Value::Bytes(vec![0x44; 32])),
        (7, Value::Bytes(vec![0x55; 64])),
        (8, Value::Bytes(vec![0x66; 32])),
        (9, Value::Uint(intent_type)),
        (10, Value::Uint(1)),
        (11, Value::Raw(intent)),
        (12, Value::Raw(vec![0x82, 0x01, 0x02])),
        (13, Value::Uint(1_800_000_000)),
        (14, Value::Uint(1_800_000_300)),
        (15, Value::Uint(1)),
        (16, Value::Uint(3)),
        (17, Value::Bytes(vec![0x77; 64])),
        (18, Value::Uint(1)),
        (19, Value::Uint(2)),
    ]
}

fn claim_request(edit: impl FnOnce(&mut Vec<(u64, Value)>)) -> Vec<u8> {
    let mut claim = claim_fields();
    edit(&mut claim);
    map(&request_fields(2, map(&claim)))
}

fn with_field(key: u64, value: Value) -> Vec<u8> {
    let mut fields = request_fields(2, map(&claim_fields()));
    fields.iter_mut().find(|(k, _)| *k == key).unwrap().1 = value;
    map(&fields)
}

#[test]
fn decodes_the_positive_vectors() {
    for (vector, intent) in [
        (CONTACT_CHECK, Intent::ContactCheck),
        (
            CLAIM_CONFIRMATION,
            Intent::ClaimConfirmation(claim_intent()),
        ),
    ] {
        let bytes = hex(vector);
        let expected = request(intent);
        assert_eq!(ApprovalRequest::decode(&bytes), Ok(expected.clone()));
        assert_eq!(expected.encode().unwrap(), bytes);
    }
}

#[test]
fn the_mutation_helper_builds_the_positive_vectors() {
    assert_eq!(map(&request_fields(1, map(&[]))), hex(CONTACT_CHECK));
    assert_eq!(claim_request(|_| {}), hex(CLAIM_CONFIRMATION));
}

#[test]
fn round_trips_each_decision_set_and_freshness() {
    for decisions in [
        &[Decision::Approve][..],
        &[Decision::Decline],
        &[Decision::Approve, Decision::Decline],
    ] {
        for freshness in [FreshnessProfile::Interactive, FreshnessProfile::Deferred] {
            let mut value = request(Intent::ClaimConfirmation(claim_intent()));
            value.allowed_decisions = PermittedDecisions::new(decisions).unwrap();
            value.freshness = freshness;
            let bytes = value.encode().unwrap();
            assert_eq!(ApprovalRequest::decode(&bytes), Ok(value));
        }
    }
}

#[test]
fn the_largest_claim_stays_within_the_limits() {
    let mut intent = claim_intent();
    let long = "a".repeat(CriticalText::MAX_LEN);
    intent.claim.payee_name = CriticalText::new(long.clone()).unwrap();
    intent.claim.purpose = CriticalText::new(long).unwrap();
    intent.claim.amount = Amount::new(u64::MAX, intent.claim.amount.currency()).unwrap();
    let bytes = request(Intent::ClaimConfirmation(intent.clone()))
        .encode()
        .unwrap();
    assert!(bytes.len() < 16 * 1024);
    assert_eq!(
        ApprovalRequest::decode(&bytes),
        Ok(request(Intent::ClaimConfirmation(intent)))
    );
}

#[test]
fn rejects_an_input_over_the_size_limit() {
    let mut bytes = hex(CONTACT_CHECK);
    bytes.resize(ApprovalRequest::MAX_LEN + 1, 0);
    assert_eq!(
        ApprovalRequest::decode(&bytes),
        Err(ErrorCategory::MalformedInput)
    );
}

/// Asserts that each named input is malformed.
fn assert_malformed(cases: Vec<(&str, Vec<u8>)>) {
    for (name, bytes) in cases {
        assert_eq!(
            ApprovalRequest::decode(&bytes),
            Err(ErrorCategory::MalformedInput),
            "{name}"
        );
    }
}

#[test]
fn rejects_a_malformed_structure() {
    let valid = hex(CLAIM_CONFIRMATION);
    let mut trailing = valid.clone();
    trailing.push(0x00);
    let mut missing = request_fields(2, map(&claim_fields()));
    missing.pop();
    let mut extra = request_fields(2, map(&claim_fields()));
    extra.push((20, Value::Uint(0)));
    let mut swapped = request_fields(2, map(&claim_fields()));
    swapped.swap(1, 2);
    let mut long_header = vec![0xB8, 0x13];
    long_header.extend_from_slice(&valid[1..]);
    let mut indefinite = vec![0xBF];
    indefinite.extend_from_slice(&valid[1..]);
    indefinite.push(0xFF);
    let mut tagged = vec![0xC0];
    tagged.extend_from_slice(&valid);

    assert_malformed(vec![
        ("empty", Vec::new()),
        ("trailing byte", trailing),
        ("missing field", map(&missing)),
        ("unknown field", map(&extra)),
        ("keys out of order", map(&swapped)),
        ("nonminimal map header", long_header),
        ("indefinite map", indefinite),
        ("tag", tagged),
    ]);
}

#[test]
fn rejects_malformed_requests_part_1() {
    assert_malformed(vec![
        ("protocol version 2", with_field(1, Value::Uint(2))),
        (
            "short request id",
            with_field(2, Value::Bytes(vec![0x11; 31])),
        ),
        (
            "long challenge",
            with_field(3, Value::Bytes(vec![0x22; 33])),
        ),
        ("text device id", with_field(4, Value::Text("device"))),
        (
            "nonminimal epoch",
            with_field(5, Value::Raw(vec![0x18, 0x07])),
        ),
        ("negative epoch", with_field(5, Value::Raw(vec![0x20]))),
        (
            "float epoch",
            with_field(5, Value::Raw(vec![0xF9, 0x47, 0x00])),
        ),
        (
            "short responder set hash",
            with_field(7, Value::Bytes(vec![0x55; 32])),
        ),
        ("intent type 0", with_field(9, Value::Uint(0))),
        ("intent type 7", with_field(9, Value::Uint(7))),
        ("intent type of another map", with_field(9, Value::Uint(1))),
        ("intent schema version 2", with_field(10, Value::Uint(2))),
        (
            "contact check with a field",
            map(&request_fields(1, map(&[(1, Value::Uint(1))]))),
        ),
        ("no decision", with_field(12, Value::Raw(vec![0x80]))),
        (
            "three decisions",
            with_field(12, Value::Raw(vec![0x83, 0x01, 0x02, 0x02])),
        ),
    ]);
}

#[test]
fn rejects_malformed_requests_part_2() {
    assert_malformed(vec![
        (
            "descending decisions",
            with_field(12, Value::Raw(vec![0x82, 0x02, 0x01])),
        ),
        (
            "repeated decision",
            with_field(12, Value::Raw(vec![0x82, 0x01, 0x01])),
        ),
        (
            "unknown decision",
            with_field(12, Value::Raw(vec![0x81, 0x03])),
        ),
        ("decision 0", with_field(12, Value::Raw(vec![0x81, 0x00]))),
        (
            "deadline at issue time",
            with_field(14, Value::Uint(1_800_000_000)),
        ),
        (
            "deadline before issue time",
            with_field(14, Value::Uint(1_799_999_999)),
        ),
        ("freshness 0", with_field(15, Value::Uint(0))),
        ("freshness 3", with_field(15, Value::Uint(3))),
        ("signature profile 2", with_field(18, Value::Uint(2))),
        ("encryption profile 3", with_field(19, Value::Uint(3))),
        (
            "other speaker",
            claim_request(|c| c[0].1 = Value::Bytes(vec![0x88; 32])),
        ),
        ("statement 2", claim_request(|c| c[1].1 = Value::Uint(2))),
        ("amount 0", claim_request(|c| c[3].1 = Value::Uint(0))),
        (
            "lowercase currency",
            claim_request(|c| c[4].1 = Value::Text("gel")),
        ),
        (
            "unknown currency",
            claim_request(|c| c[4].1 = Value::Text("ZZZ")),
        ),
    ]);
}

#[test]
fn rejects_malformed_requests_part_3() {
    assert_malformed(vec![
        (
            "long currency code",
            claim_request(|c| c[4].1 = Value::Text("GELL")),
        ),
        (
            "beneficiary kind 2",
            claim_request(|c| {
                let mut b = beneficiary();
                b[0].1 = Value::Uint(2);
                c[5].1 = Value::Raw(map(&b));
            }),
        ),
        (
            "account with a space",
            claim_request(|c| {
                let mut b = beneficiary();
                b[1].1 = Value::Text("GE29 NB00");
                c[5].1 = Value::Raw(map(&b));
            }),
        ),
        (
            "invisible payee name",
            claim_request(|c| {
                let mut b = beneficiary();
                b[2].1 = Value::Text("Nino\u{200B}Beridze");
                c[5].1 = Value::Raw(map(&b));
            }),
        ),
        (
            "purpose with a line break",
            claim_request(|c| c[6].1 = Value::Text("Rent\nfor December")),
        ),
        ("duplicate key", {
            let mut fields = request_fields(2, map(&claim_fields()));
            fields[2] = (2, Value::Bytes(vec![0x22; 32]));
            map(&fields)
        }),
    ]);
}

#[test]
fn rejects_malformed_requests_part_4() {
    assert_malformed(vec![
        (
            "tag inside a field",
            with_field(5, Value::Raw(vec![0xC1, 0x07])),
        ),
        ("nonminimal byte string header", {
            let mut long = vec![0x59, 0x00, 0x20];
            long.extend([0x22; 32]);
            with_field(3, Value::Raw(long))
        }),
        (
            "nonminimal text header",
            claim_request(|c| {
                c[4].1 = Value::Raw(vec![0x78, 0x03, b'G', b'E', b'L']);
            }),
        ),
        (
            "indefinite text",
            claim_request(|c| {
                c[4].1 = Value::Raw(vec![0x7F, 0x63, b'G', b'E', b'L', 0xFF]);
            }),
        ),
        ("indefinite byte string", {
            let mut raw = vec![0x5F, 0x58, 0x20];
            raw.extend([0x22; 32]);
            raw.push(0xFF);
            with_field(3, Value::Raw(raw))
        }),
        (
            "long account",
            claim_request(|c| {
                let mut b = beneficiary();
                b[1].1 = Value::Text("GE29NB00000001019049171234567890123");
                c[5].1 = Value::Raw(map(&b));
            }),
        ),
    ]);
}

#[test]
fn rejects_malformed_requests_part_5() {
    assert_malformed(vec![
        (
            "long payee name",
            claim_request(|c| {
                let mut b = beneficiary();
                b[2].1 = long_text();
                c[5].1 = Value::Raw(map(&b));
            }),
        ),
        ("long purpose", claim_request(|c| c[6].1 = long_text())),
        ("empty purpose", claim_request(|c| c[6].1 = Value::Text(""))),
        (
            "white space purpose",
            claim_request(|c| c[6].1 = Value::Text(" \u{00A0}")),
        ),
        (
            "formatting rules 2",
            claim_request(|c| c[7].1 = Value::Uint(2)),
        ),
        (
            "claim without rules",
            claim_request(|c| {
                c.pop();
            }),
        ),
    ]);
}

#[test]
fn rejects_unsupported_capabilities() {
    let cases = [
        map(&request_fields(6, map(&[]))),
        claim_request(|c| c[4].1 = Value::Text("XAU")),
    ];
    for bytes in cases {
        assert_eq!(
            ApprovalRequest::decode(&bytes),
            Err(ErrorCategory::UnsupportedCapability)
        );
    }
}

#[test]
fn encode_rejects_an_invalid_time() {
    let mut fraction = request(Intent::ContactCheck);
    fraction.issued_at = UtcTime::from_unix_epoch(Duration::from_millis(1_800_000_000_500));
    let mut late = request(Intent::ContactCheck);
    late.expires_at = late.issued_at;
    for value in [fraction, late] {
        assert_eq!(value.encode(), Err(ErrorCategory::MalformedInput));
    }
}

#[test]
fn debug_output_has_no_terms() {
    let text = format!("{:?}", request(Intent::ClaimConfirmation(claim_intent())));
    for term in ["Nino", "Rent", "GE29", "50000", "GEL"] {
        assert!(!text.contains(term), "the Debug output contains a term");
    }
}

#[test]
fn action_and_device_vectors_bind_each_intent_tag_to_its_schema() {
    let action = "a401010263416e610364476174650470323032382d30322d32392030393a3330";
    let device = format!("a2015820{}025840{}", "88".repeat(32), "99".repeat(64));
    for (tag, data) in [(3, action), (4, device.as_str()), (5, device.as_str())] {
        let bytes = map(&request_fields(tag, hex(data)));
        let decoded = ApprovalRequest::decode(&bytes).unwrap();
        match (tag, &decoded.intent) {
            (3, Intent::ActionApproval(scope)) => {
                assert_eq!(scope.kind, crate::ActionKind::CollectChild);
                assert_eq!(scope.subject.as_str(), "Ana");
                assert_eq!(scope.place.as_str(), "Gate");
                assert_eq!(scope.at_utc, "2028-02-29 09:30");
            }
            (4, Intent::DeviceAdmission(target)) | (5, Intent::DeviceRevocation(target)) => {
                assert_eq!(target.device.as_bytes(), &[0x88; 32]);
                assert_eq!(target.bundle.as_bytes(), &[0x99; 64]);
            }
            _ => unreachable!("the intent must match the selected tag"),
        }
        assert_eq!(decoded.encode().unwrap(), bytes);
    }
    for (tag, data) in [
        (3, device.clone()),
        (4, action.into()),
        (5, action.into()),
        (3, action.replace("a40101", "a40103")),
        (3, action.replace("0263416e61", "0263206e61")),
        (3, action.replace("0263416e61", "0263610a61")),
        (3, action.replace("036447617465", "026447617465")),
        (4, device.replace("015820", "01581f")),
        (5, device.replace("025840", "02583f")),
        (4, device.replace("88", "00")),
        (5, device.replace("99", "00")),
    ] {
        assert_eq!(
            ApprovalRequest::decode(&map(&request_fields(tag, hex(&data)))),
            Err(ErrorCategory::MalformedInput)
        );
    }
}

#[test]
fn family_action_dates_use_gregorian_minutes_in_utc() {
    let mut action = crate::FamilyAction {
        kind: crate::ActionKind::HandOverKeys,
        subject: CriticalText::new("Sasha".into()).unwrap(),
        place: CriticalText::new("A".repeat(128)).unwrap(),
        at_utc: "2000-02-29 23:59".into(),
    };
    assert!(action.validate().is_ok());
    for date in [
        "1969-12-31 23:59",
        "2100-02-29 00:00",
        "2027-04-31 00:00",
        "2027-00-01 01:00",
        "2027-01-00 12:00",
        "2027-01-01 24:00",
        "2027-01-01 23:60",
        "2027-01-01T12:00",
        "2027-01-01 12:00Z",
        "2027-1-01 12:00",
        "２０２７-01-01 12:00",
    ] {
        action.at_utc = date.to_owned();
        assert_eq!(action.validate(), Err(ErrorCategory::MalformedInput));
    }
    action.at_utc = "2028-02-29 09:30".to_owned();
    action.place = CriticalText::new("a".repeat(129)).unwrap();
    assert_eq!(
        request(Intent::ActionApproval(action)).encode(),
        Err(ErrorCategory::MalformedInput)
    );
}
