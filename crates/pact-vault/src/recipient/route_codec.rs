// SPDX-License-Identifier: MPL-2.0

use pact_codec::{Reader, Writer};
use pact_types::{
    CapsuleBinding, DeviceEpoch, DeviceId, Direction, Endpoint, ErrorCategory, KeyBundleHash,
    RelationshipId, Route, RoutingReference,
};

use super::routes::{Entry, Side};

impl Entry {
    pub(super) fn write(&self, w: &mut Writer) -> Result<(), ErrorCategory> {
        let route = self.route;
        w.array(12)?;
        w.bytes(&self.public)?;
        w.uint(u64::from(self.side == Side::Outgoing))?;
        w.uint(u64::from(route.direction == Direction::Response))?;
        w.bytes(route.relationship.as_bytes())?;
        for endpoint in [route.sender, route.recipient] {
            w.bytes(endpoint.device.as_bytes())?;
            w.uint(endpoint.epoch.get())?;
        }
        w.uint(route.capsule.profile)?;
        w.bytes(route.capsule.reference.as_bytes())?;
        w.bytes(route.bundle.as_bytes())?;
        w.uint(route.generation)
    }

    pub(super) fn read(r: &mut Reader<'_>) -> Result<Self, ErrorCategory> {
        r.array(12)?;
        let public = r.fixed()?;
        let side = match r.uint()? {
            0 => Side::Incoming,
            1 => Side::Outgoing,
            _ => return Err(ErrorCategory::InvalidEvidence),
        };
        let direction = match r.uint()? {
            0 => Direction::Request,
            1 => Direction::Response,
            _ => return Err(ErrorCategory::InvalidEvidence),
        };
        let relationship = RelationshipId::from_bytes(r.fixed()?);
        let mut endpoint = || -> Result<_, ErrorCategory> {
            Ok(Endpoint {
                device: DeviceId::from_bytes(r.fixed()?),
                epoch: DeviceEpoch::new(r.uint()?),
            })
        };
        Ok(Self {
            side,
            public,
            route: Route {
                direction,
                relationship,
                sender: endpoint()?,
                recipient: endpoint()?,
                capsule: CapsuleBinding {
                    profile: r.uint()?,
                    reference: RoutingReference::from_bytes(r.fixed()?),
                },
                bundle: KeyBundleHash::from_bytes(r.fixed()?),
                generation: r.uint()?,
            },
        })
    }
}
