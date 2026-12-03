// SPDX-License-Identifier: MPL-2.0

/// The description of the Rust core.
public struct CoreInfo: Sendable, Equatable {
    /// The version of the Rust core.
    public let coreVersion: String
    /// The cryptographic profiles that the core knows, in a fixed order.
    public let profiles: [CryptoProfile]

    /// Creates a description of the core.
    public init(coreVersion: String, profiles: [CryptoProfile]) {
        self.coreVersion = coreVersion
        self.profiles = profiles
    }
}

/// The description of one cryptographic profile (docs/CRYPTOGRAPHY.md §3).
public struct CryptoProfile: Sendable, Equatable, Identifiable {
    /// The identifier of the profile.
    public let id: ProfileID
    /// The task of the profile.
    public let purpose: ProfilePurpose
    /// The status of the profile in this version of the core.
    public let status: ProfileStatus

    /// Creates a description of a profile.
    public init(id: ProfileID, purpose: ProfilePurpose, status: ProfileStatus) {
        self.id = id
        self.purpose = purpose
        self.status = status
    }
}

/// The key of a cryptographic profile in the application: the name of the
/// profile in the specification, which is unique in the list of the core.
///
/// It is the only data of a profile that a navigation route contains
/// (docs/PLATFORM-STACK.md §4.5). It is not a wire identifier.
public struct ProfileID: Sendable, Hashable {
    /// The name of the profile in the specification, for example `Pact-Sign-1`.
    public let rawValue: String

    /// Creates an identifier from the name of a profile.
    public init(rawValue: String) {
        self.rawValue = rawValue
    }
}

/// The task of a profile.
public enum ProfilePurpose: Sendable, Equatable {
    case signature
    case capsuleEncryption
    case localStorageEncryption
}

/// The status of a profile in this version of the core.
public enum ProfileStatus: Sendable, Equatable {
    /// The specification describes the profile as a candidate. Its wire
    /// format is not frozen, and the core does not implement it.
    case candidate
    /// The core implements the candidate profile. Its format can change.
    case implementedCandidate
}
