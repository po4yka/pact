// SPDX-License-Identifier: MPL-2.0

internal import Foundation
internal import PactCoreBindings

/// The ``PactCore`` that calls the Rust core through the generated UniFFI
/// bindings.
///
/// This file is the only hand-written source of the product that uses the
/// generated module. Each `switch`
/// over a generated type is exhaustive and has no `default` case, so a changed
/// binding is a compile error.
public struct RustPactCore: PactCore {
    /// Creates the core. The Rust library is part of the application.
    public init() {}

    /// The call into Rust blocks its thread, so it runs on the global
    /// concurrent executor and not on the actor of the caller.
    @concurrent
    public func coreInfo() async throws(PactCoreError) -> CoreInfo {
        try callCore { CoreInfo(try PactCoreBindings.coreInfo()) }
    }

    /// The probe blocks its thread, also during a system prompt, so it runs
    /// on the global concurrent executor and not on the actor of the caller.
    @concurrent
    public func probeSecureStorage(
        _ storage: any SecureStorage,
        policy: AccessPolicy
    ) async throws(PactCoreError) -> ProtectionLevel {
        try callCore {
            ProtectionLevel(
                try PactCoreBindings.probeSecureStorage(
                    provider: SecureStorageBridge(storage),
                    policy: PactCoreBindings.AccessPolicy(policy)
                )
            )
        }
    }
}

/// The generated provider interface over a hand-written ``SecureStorage``.
///
/// The Rust core calls it. It maps each ``PactCoreError`` to the generated
/// error, so the core gets the typed category.
final class SecureStorageBridge: PactCoreBindings.SecureStorageProvider {
    private let storage: any SecureStorage

    init(_ storage: any SecureStorage) {
        self.storage = storage
    }

    func protectItem(
        item: PactCoreBindings.SecretItem,
        policy: PactCoreBindings.AccessPolicy,
        secret: Data
    ) throws -> PactCoreBindings.ProtectionLevel {
        do {
            let level = try storage.protect(
                SecretItem(item),
                policy: AccessPolicy(policy),
                secret: secret
            )
            return PactCoreBindings.ProtectionLevel(level)
        } catch {
            throw PactCoreBindings.PactError(error)
        }
    }

    func openItem(
        item: PactCoreBindings.SecretItem,
        policy: PactCoreBindings.AccessPolicy
    ) throws -> Data? {
        do {
            return try storage.open(SecretItem(item), policy: AccessPolicy(policy))
        } catch {
            throw PactCoreBindings.PactError(error)
        }
    }

    func deleteItem(item: PactCoreBindings.SecretItem) throws {
        do {
            try storage.delete(SecretItem(item))
        } catch {
            throw PactCoreBindings.PactError(error)
        }
    }
}

/// Runs one call into the Rust core and maps each error of the bindings to a
/// ``PactCoreError``.
///
/// An error that is not the typed error of the bindings is an internal
/// failure. It is never a success.
func callCore<Value>(_ call: () throws -> Value) throws(PactCoreError) -> Value {
    do {
        return try call()
    } catch let error as PactCoreBindings.PactError {
        throw PactCoreError(error)
    } catch {
        throw .internalFailure
    }
}

extension PactCoreError {
    init(_ error: PactCoreBindings.PactError) {
        switch error {
        case .UnsupportedCapability: self = .unsupportedCapability
        case .Locked: self = .locked
        case .Cancelled: self = .cancelled
        case .InvalidEvidence: self = .invalidEvidence
        case .StaleState: self = .staleState
        case .StorageFailure: self = .storageFailure
        case .MalformedInput: self = .malformedInput
        case .InternalFailure: self = .internalFailure
        }
    }
}

extension PactCoreBindings.PactError {
    init(_ error: PactCoreError) {
        switch error {
        case .unsupportedCapability: self = .UnsupportedCapability
        case .locked: self = .Locked
        case .cancelled: self = .Cancelled
        case .invalidEvidence: self = .InvalidEvidence
        case .staleState: self = .StaleState
        case .storageFailure: self = .StorageFailure
        case .malformedInput: self = .MalformedInput
        case .internalFailure: self = .InternalFailure
        }
    }
}

extension SecretItem {
    init(_ item: PactCoreBindings.SecretItem) {
        switch item {
        case .vaultDek: self = .vaultDek
        case .storageProbe: self = .storageProbe
        }
    }
}

extension AccessPolicy {
    init(_ policy: PactCoreBindings.AccessPolicy) {
        switch policy {
        case .userPresence: self = .userPresence
        case .currentBiometry: self = .currentBiometry
        }
    }
}

extension PactCoreBindings.AccessPolicy {
    init(_ policy: AccessPolicy) {
        switch policy {
        case .userPresence: self = .userPresence
        case .currentBiometry: self = .currentBiometry
        }
    }
}

extension ProtectionLevel {
    init(_ level: PactCoreBindings.ProtectionLevel) {
        switch level {
        case .strongBox: self = .strongBox
        case .trustedEnvironment: self = .trustedEnvironment
        case .keychain: self = .keychain
        case .software: self = .software
        }
    }
}

extension PactCoreBindings.ProtectionLevel {
    init(_ level: ProtectionLevel) {
        switch level {
        case .strongBox: self = .strongBox
        case .trustedEnvironment: self = .trustedEnvironment
        case .keychain: self = .keychain
        case .software: self = .software
        }
    }
}

extension CoreInfo {
    init(_ info: PactCoreBindings.CoreInfo) {
        self.init(coreVersion: info.coreVersion, profiles: info.profiles.map(CryptoProfile.init))
    }
}

extension CryptoProfile {
    init(_ descriptor: PactCoreBindings.ProfileDescriptor) {
        self.init(
            id: ProfileID(rawValue: descriptor.name),
            purpose: ProfilePurpose(descriptor.purpose),
            status: ProfileStatus(descriptor.status)
        )
    }
}

extension ProfilePurpose {
    init(_ purpose: PactCoreBindings.ProfilePurpose) {
        switch purpose {
        case .signature: self = .signature
        case .capsuleEncryption: self = .capsuleEncryption
        case .localStorageEncryption: self = .localStorageEncryption
        }
    }
}

extension ProfileStatus {
    init(_ status: PactCoreBindings.ProfileStatus) {
        switch status {
        case .candidate: self = .candidate
        }
    }
}
