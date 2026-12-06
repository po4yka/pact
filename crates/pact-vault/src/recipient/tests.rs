// SPDX-License-Identifier: MPL-2.0

use super::*;
use pact_types::{
    CapsuleBinding, DeviceEpoch, DeviceId, Direction, Endpoint, KeyBundleHash, RelationshipId,
    RoutingReference,
};

fn route(version: u8) -> Route {
    let endpoint = |id| Endpoint {
        device: DeviceId::from_bytes([id; 32]),
        epoch: DeviceEpoch::new(1),
    };
    Route {
        capsule: CapsuleBinding {
            reference: RoutingReference::from_bytes([version; 32]),
            profile: 2,
        },
        relationship: RelationshipId::from_bytes([6; 32]),
        direction: Direction::Response,
        sender: endpoint(4),
        recipient: endpoint(5),
        bundle: KeyBundleHash::from_bytes([version; 64]),
        generation: u64::from(version),
    }
}

fn binding(version: u8) -> Binding {
    Binding {
        generation: u64::from(version),
        seed: [version; 64],
        public: digest(&[version; 1216]),
    }
}

#[test]
fn cutover_invalidates_queued_routes_across_relationships() -> Result<()> {
    let mut pins = Index::initial(binding(1));
    let old = route(1);
    let mut sibling = old;
    sibling.relationship = RelationshipId::from_bytes([8; 32]);
    sibling.capsule.reference = RoutingReference::from_bytes([9; 32]);
    for r in [old, sibling] {
        pins.register(r, Side::Outgoing, &[1; 1216])?;
        pins.outgoing(&r)?;
    }
    assert!(!pins.register(old, Side::Outgoing, &[1; 1216])?);
    let successor = route(2);
    assert!(
        pins.register(successor, Side::Outgoing, &[1; 1216])
            .is_err()
    );
    pins.register(successor, Side::Outgoing, &[2; 1216])?;
    for r in [old, sibling] {
        assert_eq!(pins.outgoing(&r), Err(STALE));
        assert!(pins.register(r, Side::Outgoing, &[1; 1216]).is_err());
    }
    pins.outgoing(&successor)
}

#[test]
fn unknown_clock_or_reboot_closes_all_inbound_routes_permanently() -> Result<()> {
    let start = BootTime {
        boot: [1; 32],
        millis: 5,
    };
    for bad in [
        None,
        Some(BootTime {
            boot: [2; 32],
            ..start
        }),
        Some(BootTime { millis: 4, ..start }),
    ] {
        let mut pins = Index::initial(binding(1));
        let old = route(1);
        pins.register(old, Side::Incoming, &[1; 1216])?;
        pins.activate(binding(2), Some(start))?;
        assert_eq!(pins.incoming(&old)?.generation, 1);
        assert!(pins.register(old, Side::Incoming, &[1; 1216]).is_err());
        assert!(pins.observe(bad));
        assert!(!pins.observe(Some(start)));
        assert!(pins.incoming(&old).is_err());
    }
    Ok(())
}
