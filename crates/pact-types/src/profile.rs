// SPDX-License-Identifier: MPL-2.0

//! The cryptographic profiles that the core knows.

/// A cryptographic profile of the specification (`docs/CRYPTOGRAPHY.md` §3).
///
/// A profile has a fixed composition. A value outside this list is an
/// unknown profile, and an unknown profile is rejected
/// (`docs/CRYPTOGRAPHY.md` §3.6).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum ProfileId {
    /// `Pact-Sign-1`: signed objects (`docs/CRYPTOGRAPHY.md` §7).
    PactSign1,
    /// `Pact-Seal-1`: capsule encryption (`docs/CRYPTOGRAPHY.md` §8).
    PactSeal1,
    /// `Pact-Vault-1`: local storage encryption (`docs/CRYPTOGRAPHY.md` §9).
    PactVault1,
}

impl ProfileId {
    /// All profiles of the specification.
    pub const ALL: [Self; 3] = [Self::PactSign1, Self::PactSeal1, Self::PactVault1];

    /// The name of the profile in the specification.
    ///
    /// The name is for display. Each wire format specifies its identifier
    /// separately (see `docs/CAPSULE-FORMAT.md` for the capsule candidate).
    #[must_use]
    pub const fn name(self) -> &'static str {
        match self {
            Self::PactSign1 => "Pact-Sign-1",
            Self::PactSeal1 => "Pact-Seal-1",
            Self::PactVault1 => "Pact-Vault-1",
        }
    }

    /// The task of the profile.
    #[must_use]
    pub const fn purpose(self) -> ProfilePurpose {
        match self {
            Self::PactSign1 => ProfilePurpose::Signature,
            Self::PactSeal1 => ProfilePurpose::CapsuleEncryption,
            Self::PactVault1 => ProfilePurpose::LocalStorageEncryption,
        }
    }

    /// The status of the profile in this version of the core.
    #[must_use]
    pub const fn status(self) -> ProfileStatus {
        match self {
            Self::PactSign1 | Self::PactSeal1 => ProfileStatus::Candidate,
            Self::PactVault1 => ProfileStatus::ImplementedCandidate,
        }
    }
}

/// The task of a profile.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum ProfilePurpose {
    /// The two signatures of a signed object.
    Signature,
    /// The encryption of a capsule for a recipient device.
    CapsuleEncryption,
    /// The encryption of the local records.
    LocalStorageEncryption,
}

/// The status of a profile in this version of the core.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum ProfileStatus {
    /// The specification describes the profile as a candidate. Its wire
    /// format is not frozen, and this version of the core does not implement
    /// it. The core does no cryptographic operation with a candidate profile.
    Candidate,
    /// The core implements this candidate for local use. Its format is under review.
    ImplementedCandidate,
}

#[cfg(test)]
mod tests;
