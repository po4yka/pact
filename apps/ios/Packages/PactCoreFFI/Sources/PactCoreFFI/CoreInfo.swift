// SPDX-License-Identifier: MPL-2.0

/// The description of the Rust core.
public struct CoreInfo: Sendable, Equatable {
    /// The version of the Rust core.
    public let coreVersion: String
    /// The cryptographic profiles that the core knows, in a fixed order.
    public let profiles: [CryptoProfile]

    public init(coreVersion: String, profiles: [CryptoProfile]) {
        self.coreVersion = coreVersion
        self.profiles = profiles
    }
}

/// The description of one cryptographic profile (docs/CRYPTOGRAPHY.md §3).
public struct CryptoProfile: Sendable, Equatable, Identifiable {
    public let id: ProfileID
    public let purpose: ProfilePurpose
    public let status: ProfileStatus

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
    public let rawValue: String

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
}
