// SPDX-License-Identifier: MPL-2.0

use crate::{DeviceEpoch, DeviceId, KeyBundleHash, RelationshipId, RoutingReference};

/// A device at a specific epoch.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Endpoint {
    /// Pinned device identity.
    pub device: DeviceId,
    /// Device epoch in the pinned bundle.
    pub epoch: DeviceEpoch,
}

/// Direction of an addressed approval message.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Direction {
    /// Initiator to responder.
    Request,
    /// Responder to initiator.
    Response,
}

/// Fields of the capsule header authenticated as associated data.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct CapsuleBinding {
    /// Opaque reference from the header.
    pub reference: RoutingReference,
    /// Encryption profile from the header.
    pub profile: u64,
}

/// The unique local route selected for a capsule.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Route {
    /// Reference and profile permitted by the route index.
    pub capsule: CapsuleBinding,
    /// Relationship of the device pair.
    pub relationship: RelationshipId,
    /// Roles of the endpoints.
    pub direction: Direction,
    /// Device allowed to send.
    pub sender: Endpoint,
    /// Device allowed to receive.
    pub recipient: Endpoint,
    /// Full recipient bundle hash used for HPKE.
    pub bundle: KeyBundleHash,
    /// Recipient encryption key generation used for HPKE.
    pub generation: u64,
}
