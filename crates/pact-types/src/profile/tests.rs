// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

use super::*;

#[test]
fn the_names_are_the_names_of_the_specification() {
    let names = ProfileId::ALL.map(ProfileId::name);
    assert_eq!(names, ["Pact-Sign-1", "Pact-Seal-1", "Pact-Vault-1"]);
}

#[test]
fn each_profile_has_its_own_purpose() {
    assert_eq!(ProfileId::PactSign1.purpose(), ProfilePurpose::Signature);
    assert_eq!(
        ProfileId::PactSeal1.purpose(),
        ProfilePurpose::CapsuleEncryption
    );
    assert_eq!(
        ProfileId::PactVault1.purpose(),
        ProfilePurpose::LocalStorageEncryption
    );
}

#[test]
fn no_profile_is_reported_as_more_than_a_candidate() {
    for profile in ProfileId::ALL {
        assert_eq!(profile.status(), ProfileStatus::Candidate);
    }
}
