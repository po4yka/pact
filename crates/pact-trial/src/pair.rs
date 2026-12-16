// SPDX-License-Identifier: MPL-2.0

//! The pinned identities of a paired contact. This is a candidate of
//! ADR-038. Step 2 of the trial path adds the request and the reply pins.

use pact_protocol::{
    PinnedSigningBundle, TrustHead,
    binding::{CapsuleBinding, Direction, Endpoint, Route},
};
use pact_types::{KeyBundleHash, MemberReference, PolicyHash, RelationshipId, RoutingReference};

/// The pinned data of one device of a pair.
pub(crate) struct Identity {
    pub(crate) member: MemberReference,
    pub(crate) endpoint: Endpoint,
    pub(crate) bundle: KeyBundleHash,
    pub(crate) signer_hash: KeyBundleHash,
    pub(crate) signer: PinnedSigningBundle,
    pub(crate) reference: RoutingReference,
    pub(crate) response: RoutingReference,
    pub(crate) generation: u64,
    pub(crate) management_hash: KeyBundleHash,
    pub(crate) head: TrustHead,
}

/// The local device and its peer, after the second comparison.
pub(crate) struct Pair {
    pub(crate) local: Identity,
    pub(crate) peer: Identity,
    pub(crate) relationship: RelationshipId,
    pub(crate) policy: PolicyHash,
}

impl Pair {
    /// Returns the route of a capsule. An outbound capsule goes from the
    /// local device to the peer.
    pub(crate) fn route(&self, direction: Direction, outbound: bool) -> Route {
        let (sender, receiver) = if outbound {
            (&self.local, &self.peer)
        } else {
            (&self.peer, &self.local)
        };
        Route {
            capsule: CapsuleBinding {
                reference: if direction == Direction::Request {
                    receiver.reference
                } else {
                    receiver.response
                },
                profile: 2,
            },
            direction,
            relationship: self.relationship,
            sender: sender.endpoint,
            recipient: receiver.endpoint,
            bundle: receiver.bundle,
            generation: receiver.generation,
        }
    }
}
