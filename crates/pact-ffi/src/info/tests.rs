// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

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
                name: "Pact-Seal-2".to_owned(),
                purpose: ProfilePurpose::CapsuleEncryption,
                status: ProfileStatus::Candidate,
            },
            ProfileDescriptor {
                name: "Pact-Vault-1".to_owned(),
                purpose: ProfilePurpose::LocalStorageEncryption,
                status: ProfileStatus::ImplementedCandidate,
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
