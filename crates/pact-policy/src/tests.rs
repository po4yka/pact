// SPDX-License-Identifier: MPL-2.0

use super::*;

fn clock(boot: u8, elapsed: Duration) -> BootReading<u8> {
    BootReading { boot, elapsed }
}

#[test]
fn repeat_rotation_cannot_extend_the_original_cutoff() {
    let mut policy = RecipientKeyPolicy::for_new_key();
    assert_eq!(policy.access(None), RecipientKeyAccess::Current);
    policy.retire(Some(clock(1, Duration::from_hours(2))));
    policy.retire(Some(clock(1, Duration::from_hours(25))));
    let end = Duration::from_hours(26);
    let before = end.checked_sub(Duration::from_nanos(1)).unwrap();
    assert_eq!(
        policy.access(Some(&clock(1, before))),
        RecipientKeyAccess::ReceiveOnly
    );
    assert_eq!(
        policy.access(Some(&clock(1, end))),
        RecipientKeyAccess::Closed
    );
    policy.retire(Some(clock(1, end)));
    assert_eq!(
        policy.access(Some(&clock(1, end))),
        RecipientKeyAccess::Closed
    );
}

#[test]
fn a_clock_regression_after_cutover_is_terminal() {
    let mut policy = RecipientKeyPolicy::for_new_key();
    policy.retire(Some(clock(1, Duration::from_hours(1))));
    assert_eq!(
        policy.access(Some(&clock(1, Duration::from_hours(4)))),
        RecipientKeyAccess::ReceiveOnly
    );
    assert_eq!(
        policy.access(Some(&clock(1, Duration::from_hours(3)))),
        RecipientKeyAccess::Closed
    );
    assert_eq!(
        policy.access(Some(&clock(1, Duration::from_hours(5)))),
        RecipientKeyAccess::Closed
    );
}

#[test]
fn a_missing_reading_or_changed_boot_cannot_authorize_an_old_key() {
    for reading in [None, Some(clock(2, Duration::from_hours(4)))] {
        let mut policy = RecipientKeyPolicy::for_new_key();
        policy.retire(Some(clock(1, Duration::from_hours(3))));
        assert_eq!(policy.access(reading.as_ref()), RecipientKeyAccess::Closed);
    }
    let mut policy = RecipientKeyPolicy::<u8>::for_new_key();
    policy.retire(None);
    assert_eq!(
        policy.access(Some(&clock(1, Duration::ZERO))),
        RecipientKeyAccess::Closed
    );
}

#[test]
fn withdrawal_closes_both_active_and_retiring_keys() {
    for retiring in [false, true] {
        let mut policy = RecipientKeyPolicy::for_new_key();
        if retiring {
            policy.retire(Some(clock(1, Duration::ZERO)));
        }
        policy.close();
        policy.retire(Some(clock(1, Duration::ZERO)));
        assert_eq!(
            policy.access(Some(&clock(1, Duration::ZERO))),
            RecipientKeyAccess::Closed
        );
    }
}
