// SPDX-License-Identifier: MPL-2.0

//! The maps of the request types of ADR-053.

use pact_types::ErrorCategory;

use super::{Value, assert_malformed, map, request, request_fields};
use crate::request::{ApprovalRequest, CallChannel, Intent};
use crate::review::FreshnessProfile;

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
