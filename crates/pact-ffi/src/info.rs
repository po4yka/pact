// SPDX-License-Identifier: MPL-2.0

//! The description of the core that the applications show.

use pact_types::ProfileId;

use crate::boundary::guard;
use crate::error::PactError;

/// The description of the core.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct CoreInfo {
    /// The version of the Rust core.
    pub core_version: String,
    /// The cryptographic profiles that the core knows, in a fixed order.
    pub profiles: Vec<ProfileDescriptor>,
}

/// The description of one cryptographic profile.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct ProfileDescriptor {
    /// The name of the profile in the specification, for example
    /// `Pact-Sign-1`. The name is unique in the list of profiles. It is not
    /// the wire identifier of the profile, which is not defined yet.
    pub name: String,
    /// The task of the profile.
    pub purpose: ProfilePurpose,
    /// The status of the profile in this version of the core.
    pub status: ProfileStatus,
}

/// The task of a profile.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum ProfilePurpose {
    /// The two signatures of a signed object.
    Signature,
    /// The encryption of a capsule for a recipient device.
    CapsuleEncryption,
    /// The encryption of the local records.
    LocalStorageEncryption,
}

/// The status of a profile in this version of the core.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum ProfileStatus {
    /// The specification describes the profile as a candidate. Its wire
    /// format is not frozen, and this version of the core does not implement
    /// it.
    Candidate,
}

impl From<pact_types::ProfilePurpose> for ProfilePurpose {
    fn from(purpose: pact_types::ProfilePurpose) -> Self {
        match purpose {
            pact_types::ProfilePurpose::Signature => Self::Signature,
            pact_types::ProfilePurpose::CapsuleEncryption => Self::CapsuleEncryption,
            pact_types::ProfilePurpose::LocalStorageEncryption => Self::LocalStorageEncryption,
        }
    }
}

impl From<pact_types::ProfileStatus> for ProfileStatus {
    fn from(status: pact_types::ProfileStatus) -> Self {
        match status {
            pact_types::ProfileStatus::Candidate => Self::Candidate,
        }
    }
}

impl From<ProfileId> for ProfileDescriptor {
    fn from(profile: ProfileId) -> Self {
        Self {
            name: profile.name().to_owned(),
            purpose: profile.purpose().into(),
            status: profile.status().into(),
        }
    }
}

/// Returns the version of the core and the profiles that it knows.
///
/// The call reads no state and needs no provider.
///
/// # Errors
///
/// Returns [`PactError::InternalFailure`] if the core fails internally.
#[uniffi::export]
pub fn core_info() -> Result<CoreInfo, PactError> {
    guard(|| {
        Ok(CoreInfo {
            core_version: env!("CARGO_PKG_VERSION").to_owned(),
            profiles: Vec::from(ProfileId::ALL.map(ProfileDescriptor::from)),
        })
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_core_reports_its_package_version() {
        let info = core_info().unwrap();
        assert_eq!(info.core_version, env!("CARGO_PKG_VERSION"));
    }

    #[test]
    fn the_core_reports_the_three_profiles_of_the_specification() {
        let info = core_info().unwrap();
        assert_eq!(
            info.profiles,
            [
                ProfileDescriptor {
                    name: "Pact-Sign-1".to_owned(),
                    purpose: ProfilePurpose::Signature,
                    status: ProfileStatus::Candidate,
                },
                ProfileDescriptor {
                    name: "Pact-Seal-1".to_owned(),
                    purpose: ProfilePurpose::CapsuleEncryption,
                    status: ProfileStatus::Candidate,
                },
                ProfileDescriptor {
                    name: "Pact-Vault-1".to_owned(),
                    purpose: ProfilePurpose::LocalStorageEncryption,
                    status: ProfileStatus::Candidate,
                },
            ]
        );
    }

    #[test]
    fn the_profile_names_are_unique() {
        let info = core_info().unwrap();
        for (index, profile) in info.profiles.iter().enumerate() {
            for other in &info.profiles[index + 1..] {
                assert_ne!(profile.name, other.name);
            }
        }
    }

    #[test]
    fn two_calls_give_the_same_description() {
        assert_eq!(core_info(), core_info());
    }
}
