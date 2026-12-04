// SPDX-License-Identifier: MPL-2.0

use super::*;

const DEK: SecretItem = SecretItem::VaultDekA;
const ANCHOR: SecretItem = SecretItem::VaultAnchorA;

#[expect(
    unsafe_code,
    reason = "Exercise the C ABI with a borrowed destination."
)]
pub(in crate::storage) fn take(id: u64, dest: &mut [u8]) -> Result<(), PactError> {
    let len = u32::try_from(dest.len()).unwrap();
    // SAFETY: The slice covers the advertised length and is exclusively borrowed.
    let code = unsafe { pact_slot_read_v1(id, dest.as_mut_ptr(), len) };
    if code == 0 {
        Ok(())
    } else {
        Err(PactError::StorageFailure)
    }
}

#[expect(unsafe_code, reason = "Exercise the C ABI with a borrowed source.")]
pub(in crate::storage) fn supply(id: u64, bytes: &[u8]) -> Result<(), PactError> {
    let len = u32::try_from(bytes.len()).unwrap();
    // SAFETY: The slice covers the advertised length and is immutable during the call.
    let code = unsafe { pact_slot_write_v1(id, bytes.as_ptr(), len) };
    if code == 0 {
        Ok(())
    } else {
        Err(PactError::StorageFailure)
    }
}

#[test]
fn rejects_missing_duplicate_and_contradictory_results() {
    assert!(open(DEK, |_| Ok(true)).is_err());
    assert!(
        open(DEK, |id| {
            supply(id, &[1; 32])?;
            Ok(false)
        })
        .is_err()
    );
    assert!(
        open(DEK, |id| {
            supply(id, &[1; 32])?;
            assert!(supply(id, &[2; 32]).is_err());
            Ok(true)
        })
        .is_err()
    );
    assert!(
        protect(DEK, &SecretBytes::zeroed(32).unwrap(), |_| Ok(
            ProtectionLevel::Keychain
        ))
        .is_err()
    );
}

#[test]
#[expect(
    unsafe_code,
    reason = "Verify rejection before dereferencing null pointers."
)]
fn checks_null_size_and_direction_before_copy() {
    let secret = SecretBytes::zeroed(32).unwrap();
    for size in [0, 31, 33, 1025] {
        let mut dest = vec![17; size];
        assert!(
            protect(DEK, &secret, |id| {
                take(id, &mut dest)?;
                Ok(ProtectionLevel::Keychain)
            })
            .is_err()
        );
        assert!(dest.iter().all(|&b| b == 17));
        assert!(
            open(DEK, |id| {
                supply(id, &dest)?;
                Ok(true)
            })
            .is_err()
        );
    }
    assert!(
        open(DEK, |id| {
            // SAFETY: The ABI explicitly permits null for rejection.
            assert_eq!(unsafe { pact_slot_write_v1(id, std::ptr::null(), 32) }, 1);
            Ok(false)
        })
        .is_err()
    );
    assert!(
        protect(DEK, &secret, |id| {
            // SAFETY: The ABI explicitly permits null for rejection.
            let result = unsafe { pact_slot_read_v1(id, std::ptr::null_mut(), 32) };
            assert_eq!(result, 1);
            Ok(ProtectionLevel::Keychain)
        })
        .is_err()
    );
    assert!(
        open(DEK, |id| {
            let mut dest = [17; 32];
            assert!(take(id, &mut dest).is_err());
            assert_eq!(dest, [17; 32]);
            Ok(false)
        })
        .is_err()
    );
}

#[test]
fn expired_numbers_reentry_and_another_thread_cannot_take_a_secret() {
    let mut expired = 0;
    assert!(
        open(DEK, |id| {
            expired = id;
            Ok(false)
        })
        .unwrap()
        .is_none()
    );
    let secret = SecretBytes::from_vec(vec![7; 32]).unwrap();
    protect(DEK, &secret, |id| {
        assert!(open(DEK, |_| Ok(false)).is_err());
        assert!(take(expired, &mut [0; 32]).is_err());
        std::thread::spawn(move || assert!(take(id, &mut [0; 32]).is_err()))
            .join()
            .unwrap();
        let mut dest = [0; 32];
        take(id, &mut dest)?;
        assert_eq!(dest, [7; 32]);
        Ok(ProtectionLevel::Keychain)
    })
    .unwrap();
}

#[test]
fn cancellation_and_unwind_revoke_the_transfer() {
    assert!(matches!(
        open(DEK, |id| {
            supply(id, &[7; 32])?;
            Err(PactError::Cancelled)
        }),
        Err(PactError::Cancelled)
    ));
    assert!(
        std::panic::catch_unwind(|| {
            open(DEK, |id| {
                supply(id, &[7; 32])?;
                panic!("test callback")
            })
        })
        .is_err()
    );
    assert!(open(DEK, |_| Ok(false)).unwrap().is_none());
}

#[test]
fn each_item_moves_exactly_its_own_length() {
    for (item, len, other) in [(DEK, 32, 72), (ANCHOR, 72, 32)] {
        let secret = SecretBytes::from_vec(vec![9; len]).unwrap();
        protect(item, &secret, |id| {
            let mut dest = vec![0; len];
            take(id, &mut dest)?;
            assert!(dest.iter().all(|&b| b == 9));
            Ok(ProtectionLevel::Keychain)
        })
        .unwrap();
        let opened = open(item, |id| {
            supply(id, &vec![5; len])?;
            Ok(true)
        })
        .unwrap()
        .unwrap();
        assert_eq!(opened.expose_secret(), vec![5; len].as_slice());

        // A secret of the length of the other item fails before the callback.
        let wrong = SecretBytes::from_vec(vec![9; other]).unwrap();
        assert!(matches!(
            protect(item, &wrong, |_| panic!("the callback must not run")),
            Err(PactError::MalformedInput)
        ));
        // The native side cannot choose a different length in either direction.
        for size in [len - 1, len + 1, other] {
            let mut dest = vec![17; size];
            assert!(
                protect(item, &secret, |id| {
                    take(id, &mut dest)?;
                    Ok(ProtectionLevel::Keychain)
                })
                .is_err()
            );
            assert!(dest.iter().all(|&b| b == 17));
            assert!(
                open(item, |id| {
                    supply(id, &vec![5; size])?;
                    Ok(true)
                })
                .is_err()
            );
        }
    }
}
