// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

use super::*;

#[test]
fn a_monotonic_reading_keeps_its_value_and_its_order() {
    let earlier = MonotonicTime::from_origin(Duration::from_millis(1_500));
    let later = MonotonicTime::from_origin(Duration::from_millis(1_501));
    assert_eq!(earlier.since_origin(), Duration::from_millis(1_500));
    assert!(earlier < later);
}

#[test]
fn a_utc_reading_keeps_its_value_and_its_order() {
    let earlier = UtcTime::from_unix_epoch(Duration::from_secs(1_796_000_000));
    let later = UtcTime::from_unix_epoch(Duration::from_secs(1_796_000_001));
    assert_eq!(
        earlier.since_unix_epoch(),
        Duration::from_secs(1_796_000_000)
    );
    assert!(earlier < later);
}
