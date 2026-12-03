// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

use pact_types::{
    CancellationGeneration, DeviceEpoch, OperationId, PayloadHash, PolicyVersion, SessionGeneration,
};

use super::*;

const UNSUPPORTED: ErrorCategory = ErrorCategory::UnsupportedCapability;

fn operation() -> KeyOperation {
    KeyOperation {
        token: OperationToken {
            operation_id: OperationId::from_bytes([1; 32]),
            session_generation: SessionGeneration::new(1),
            device_epoch: DeviceEpoch::new(1),
            policy_version: PolicyVersion::new(1),
            immutable_payload_hash: PayloadHash::from_bytes([2; 64]),
            cancellation_generation: CancellationGeneration::new(0),
        },
        key: KeyHandle::from_bytes([3; 32]),
        purpose: KeyPurpose::ApprovalSigning,
    }
}

#[test]
fn the_key_provider_rejects_each_call() {
    let provider: &dyn PlatformKeyProvider = &Unsupported;
    assert_eq!(provider.public_key(operation().key), Err(UNSUPPORTED));
    assert_eq!(
        provider.sign(&operation(), b"to be signed"),
        Err(UNSUPPORTED)
    );
}

#[test]
fn the_authorization_provider_does_not_authorize() {
    let provider: &dyn UserAuthorizationProvider = &Unsupported;
    assert_eq!(provider.authorize(&operation()), Err(UNSUPPORTED));
}

#[test]
fn the_secure_storage_rejects_each_call() {
    let storage: &dyn PlatformSecureStorage = &Unsupported;
    let secret = SecretBytes::from_vec(vec![1; 32]).unwrap();
    let item = SecretItem::VaultDekA;
    let policy = AccessPolicy::UserPresence;
    assert_eq!(storage.protect(item, policy, &secret), Err(UNSUPPORTED));
    assert_eq!(storage.open(item, policy).err(), Some(UNSUPPORTED));
    assert_eq!(storage.delete(item), Err(UNSUPPORTED));
}

#[test]
fn the_lifecycle_provider_reports_no_event() {
    let provider: &dyn LifecycleProvider = &Unsupported;
    assert_eq!(provider.next_event(), Err(UNSUPPORTED));
}

#[test]
fn the_clock_provider_gives_no_reading() {
    let provider: &dyn ClockProvider = &Unsupported;
    assert_eq!(provider.monotonic(), Err(UNSUPPORTED));
    assert_eq!(provider.utc(), Err(UNSUPPORTED));
}

#[test]
fn the_entropy_provider_does_not_change_the_buffer() {
    let provider: &dyn EntropyProvider = &Unsupported;
    let mut buffer = [0x5A_u8; 32];
    assert_eq!(provider.fill(&mut buffer), Err(UNSUPPORTED));
    assert_eq!(buffer, [0x5A_u8; 32]);
}

#[test]
fn each_routing_reference_uses_a_new_draw_from_the_provider() {
    use core::sync::atomic::{AtomicU8, Ordering};

    struct Draws(AtomicU8);
    impl EntropyProvider for Draws {
        fn fill(&self, destination: &mut [u8]) -> ProviderResult<()> {
            let byte = self.0.fetch_add(1, Ordering::Relaxed);
            destination.copy_from_slice(&[byte; RoutingReference::LEN]);
            Ok(())
        }
    }

    let entropy = Draws(AtomicU8::new(1));
    let first = new_routing_reference(&entropy).unwrap();
    let second = new_routing_reference(&entropy).unwrap();
    assert_eq!(first.as_bytes(), &[1; 32]);
    assert_eq!(second.as_bytes(), &[2; 32]);
    assert_eq!(format!("{first:?}"), "RoutingReference(..)");
    assert_eq!(new_routing_reference(&Unsupported), Err(UNSUPPORTED));
}

#[test]
fn the_transport_provider_delivers_nothing() {
    let provider: &dyn TransportProvider = &Unsupported;
    assert_eq!(provider.deliver(b"capsule"), Err(UNSUPPORTED));
}

#[test]
fn the_attestation_provider_gives_no_evidence() {
    let provider: &dyn AttestationProvider = &Unsupported;
    let challenge = Challenge::from_bytes([4; 32]);
    assert_eq!(
        provider.attest(operation().key, &challenge),
        Err(UNSUPPORTED)
    );
}

#[test]
fn the_fail_closed_provider_is_a_secure_storage_provider() {
    fn accept(_provider: &dyn PlatformSecureStorage) {}
    accept(&Unsupported);
}
