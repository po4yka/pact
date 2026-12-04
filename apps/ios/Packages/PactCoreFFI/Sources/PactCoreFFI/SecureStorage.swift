// SPDX-License-Identifier: MPL-2.0

public import Foundation

/// A secret that the platform secure storage keeps. The adapter maps each
/// item to a fixed name.
public enum SecretItem: Sendable, Equatable, CaseIterable {
    /// The vault DEK.
    case vaultDekA
    /// The second vault DEK slot.
    case vaultDekB
    /// The first X-Wing recipient seed slot.
    case recipientSeedA
    /// The second X-Wing recipient seed slot.
    case recipientSeedB
    /// The item of the storage probe. It holds a fixed value that is not
    /// secret.
    case storageProbe
    /// The vault rollback anchor of an odd manifest version. It is not
    /// secret.
    case vaultAnchorA
    /// The vault rollback anchor of an even manifest version.
    case vaultAnchorB

    /// The exact length of the value of this item. The Rust core sets the
    /// same length for each transfer.
    public var byteCount: Int {
        switch self {
        case .vaultDekA, .vaultDekB, .recipientSeedA, .recipientSeedB, .storageProbe: 32
        case .vaultAnchorA, .vaultAnchorB: 72
        }
    }
}

/// The access policy of an item (docs/ARCHITECTURE.md §13.3).
///
/// Each policy also binds the item to this device, needs a set device
/// passcode, and needs an unlocked device.
public enum AccessPolicy: Sendable, Equatable, CaseIterable {
    /// Each use needs a strong biometric or the device passcode
    /// (`SecAccessControl` `.userPresence`).
    case userPresence
    /// Each use needs a biometric of the current enrolled set. The adapters
    /// reject it as an unsupported capability.
    case currentBiometry
    /// Each use needs only an unlocked device; no prompt shows. The vault
    /// rollback anchor uses it.
    case unlockedDevice
}

/// Where the platform keeps the protection of an item, as the adapter reports
/// it. It is not verified hardware attestation.
public enum ProtectionLevel: Sendable, Equatable, CaseIterable {
    /// An Android Keystore key in a StrongBox secure element.
    case strongBox
    /// An Android Keystore key in the trusted execution environment.
    case trustedEnvironment
    /// An item of the iOS data protection Keychain.
    case keychain
    /// A key that only software protects. The core rejects it.
    case software
}

/// The native secure storage that the Rust core calls
/// (docs/ARCHITECTURE.md §15.2, `PlatformSecureStorage`).
///
/// The core calls each method synchronously from a background thread. A
/// method can show a system prompt and block that thread until the user
/// answers. An error is a rejection: an adapter does not fall back to weaker
/// protection (AGENTS.md, invariant 3). An adapter does not log the secret.
public protocol SecureStorage: Sendable {
    /// Checks the slot metadata without opening the secret or showing a prompt.
    func contains(_ item: SecretItem) throws(PactCoreError) -> Bool

    /// Keeps `secret` as `item` with `policy`. An item that exists is not
    /// replaced: the call throws ``PactCoreError/storageFailure``.
    ///
    /// Do not keep `secret`, or a `Data` that shares its storage, after the
    /// call returns. `Data` is copy-on-write: the bridge clears `secret` with
    /// `resetBytes` after this call, and a kept reference makes that clear
    /// change a new copy and leave the shared bytes.
    func protect(
        _ item: SecretItem,
        policy: AccessPolicy,
        secret: Data
    ) throws(PactCoreError) -> ProtectionLevel

    /// Opens `item` with `policy`. Returns `nil` if the item does not exist.
    /// A stored policy that is not `policy` throws
    /// ``PactCoreError/storageFailure``.
    ///
    /// Return a new `Data` that nothing else references, for example a copy
    /// of the Keychain result. The bridge clears it with `resetBytes`. For a
    /// shared buffer or a bridged immutable `NSData`, that clear changes only
    /// a new copy.
    func open(_ item: SecretItem, policy: AccessPolicy) throws(PactCoreError) -> Data?

    /// Deletes `item`. The delete of a missing item succeeds.
    func delete(_ item: SecretItem) throws(PactCoreError)
}
