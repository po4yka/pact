// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

use super::*;

#[test]
fn the_names_are_the_names_of_the_specification() {
    let names = ProfileId::ALL.map(ProfileId::name);
    assert_eq!(names, ["Pact-Sign-1", "Pact-Seal-2", "Pact-Vault-1"]);
}

#[test]
fn each_profile_has_its_own_purpose() {
    assert_eq!(ProfileId::PactSign1.purpose(), ProfilePurpose::Signature);
    assert_eq!(
        ProfileId::PactSeal2.purpose(),
        ProfilePurpose::CapsuleEncryption
    );
    assert_eq!(
        ProfileId::PactVault1.purpose(),
        ProfilePurpose::LocalStorageEncryption
    );
}

#[test]
fn only_the_vault_profile_has_a_local_implementation() {
    assert_eq!(
        ProfileId::ALL.map(ProfileId::status),
        [
            ProfileStatus::Candidate,
            ProfileStatus::Candidate,
            ProfileStatus::ImplementedCandidate
        ]
    );
}
