// SPDX-License-Identifier: MPL-2.0

//! The labels of the pairing and trust registries (`protocol/schemas`).

/// The label set of one protocol domain. Two domains never share a label, so
/// a hash or a signature of one domain has no meaning in another
/// (`docs/adr/0049-protocol-freeze.md`, decision 1).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Domain {
    /// The label of the device ID, or `None` if the device ID does not come
    /// from the keys.
    pub(crate) device_id: Option<&'static str>,
    pub(crate) device_bundle: &'static str,
    pub(crate) signing_bundle: &'static str,
    pub(crate) trust_state: &'static str,
    pub(crate) trust_policy: &'static str,
    pub(crate) relationship_policy: &'static str,
    pub(crate) trust_event: &'static str,
    pub(crate) self_revocation: &'static str,
    pub(crate) responder_set: &'static str,
    offer: &'static str,
    transcript: &'static str,
    admission: &'static str,
    signed_object: &'static str,
}

impl Domain {
    /// The candidate labels of the registries.
    pub const PRODUCTION: Self = Self {
        device_id: Some("Pact/DeviceId/1"),
        device_bundle: "Pact/DeviceKeyBundle/1",
        signing_bundle: "Pact/SigningBundle/1",
        trust_state: "Pact/TrustState/1",
        trust_policy: "Pact/TrustPolicy/1",
        relationship_policy: "Pact/RelationshipPolicy/1",
        trust_event: "Pact/TrustEvent/1",
        self_revocation: "Pact/SelfRevocation/1",
        responder_set: "Pact/ResponderSet/1",
        offer: "Pact/PairingOffer/1",
        transcript: "Pact/Pairing/1",
        admission: "Pact/Admission/1",
        signed_object: "Pact/SignedObject/1",
    };

    /// The labels of the trial. The bundle, the state and the event have
    /// version 2, because version 1 has the content of the trial card, of the
    /// trial device link and of the trial trust history. The trial card
    /// has its own rule for the device ID (`key-bundle.md`).
    #[cfg(feature = "trial")]
    pub const TRIAL: Self = Self {
        device_id: None,
        device_bundle: "Pact/Trial/DeviceKeyBundle/2",
        signing_bundle: "Pact/Trial/SigningBundle/1",
        trust_state: "Pact/Trial/TrustState/2",
        trust_policy: "Pact/Trial/TrustPolicy/1",
        relationship_policy: "Pact/Trial/RelationshipPolicy/1",
        trust_event: "Pact/Trial/TrustEvent/2",
        self_revocation: "Pact/Trial/SelfRevocation/1",
        responder_set: "Pact/Trial/ResponderSet/1",
        offer: "Pact/Trial/PairingOffer/1",
        transcript: "Pact/Trial/Pairing/1",
        admission: "Pact/Trial/Admission/1",
        signed_object: "Pact/Trial/SignedObject/1",
    };

    /// The label of a pairing offer.
    #[must_use]
    pub const fn offer(self) -> &'static str {
        self.offer
    }

    /// The label of a pairing transcript.
    #[must_use]
    pub const fn transcript(self) -> &'static str {
        self.transcript
    }

    /// The label of an admission transcript.
    #[must_use]
    pub const fn admission(self) -> &'static str {
        self.admission
    }

    /// The label of a signed object.
    #[must_use]
    pub const fn signed_object(self) -> &'static str {
        self.signed_object
    }
}
