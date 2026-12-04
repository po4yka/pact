// SPDX-License-Identifier: MPL-2.0

internal import Foundation
internal import PactCoreBindings
internal import PactCoreRustFFI
internal import Synchronization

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

    func containsItem(item: PactCoreBindings.SecretItem) throws -> Bool {
        do {
            return try storage.contains(SecretItem(item))
        } catch {
            throw PactCoreBindings.PactError(error)
        }
    }

    func protectItem(
        item: PactCoreBindings.SecretItem,
        policy: PactCoreBindings.AccessPolicy,
        transfer: UInt64
    ) throws -> PactCoreBindings.ProtectionLevel {
        guard let count = SecretItem(item).byteCount else {
            throw PactCoreBindings.PactError.InternalFailure
        }
        var secret = Data(count: count)
        defer { secret.resetBytes(in: secret.indices) }
        let result = unsafe secret.withUnsafeMutableBytes {
            (bytes: UnsafeMutableRawBufferPointer) in
            unsafe pact_slot_read_v1(transfer, bytes.baseAddress, UInt32(bytes.count))
        }
        try checkTransfer(result)
        return try autoreleasepool {
            do throws(PactCoreError) {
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
    }

    func openItem(
        item: PactCoreBindings.SecretItem,
        policy: PactCoreBindings.AccessPolicy,
        transfer: UInt64
    ) throws -> Bool {
        let opened = try autoreleasepool {
            do throws(PactCoreError) {
                return try storage.open(SecretItem(item), policy: AccessPolicy(policy))
            } catch {
                throw PactCoreBindings.PactError(error)
            }
        }
        guard var secret = consume opened else { return false }
        defer { secret.resetBytes(in: secret.indices) }
        guard let count = SecretItem(item).byteCount else {
            throw PactCoreBindings.PactError.InternalFailure
        }
        guard secret.count == count else {
            throw PactCoreBindings.PactError.StorageFailure
        }
        let result = unsafe secret.withUnsafeBytes { (bytes: UnsafeRawBufferPointer) in
            unsafe pact_slot_write_v1(transfer, bytes.baseAddress, UInt32(bytes.count))
        }
        try checkTransfer(result)
        return true
    }

    private func checkTransfer(_ status: Int32) throws {
        switch status {
        case 0: return
        case 1: throw PactCoreBindings.PactError.StorageFailure
        default: throw PactCoreBindings.PactError.InternalFailure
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
        case .OutcomeUnknown: self = .outcomeUnknown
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
        case .outcomeUnknown: self = .OutcomeUnknown
        }
    }
}

extension SecretItem {
    /// The exact length of the value of this item, in bytes. The Rust core
    /// sets it for each transfer, and this table reads it from the core once.
    /// It is `nil` if the core cannot give it, and each caller then rejects
    /// the item.
    public var byteCount: Int? { Self.byteCounts[self] }

    private static let byteCounts: [SecretItem: Int] = {
        guard let lengths = try? PactCoreBindings.secretItemLengths() else { return [:] }
        let table = Dictionary(
            lengths.map { (SecretItem($0.item), Int($0.byteCount)) },
            uniquingKeysWith: { first, _ in first }
        )
        // An item that the core names twice has no single length.
        return table.count == lengths.count ? table : [:]
    }()

    init(_ item: PactCoreBindings.SecretItem) {
        switch item {
        case .vaultDekA: self = .vaultDekA
        case .vaultDekB: self = .vaultDekB
        case .recipientSeedA: self = .recipientSeedA
        case .recipientSeedB: self = .recipientSeedB
        case .storageProbe: self = .storageProbe
        case .vaultAnchorA: self = .vaultAnchorA
        case .vaultAnchorB: self = .vaultAnchorB
        }
    }
}

extension AccessPolicy {
    init(_ policy: PactCoreBindings.AccessPolicy) {
        switch policy {
        case .userPresence: self = .userPresence
        case .currentBiometry: self = .currentBiometry
        case .unlockedDevice: self = .unlockedDevice
        }
    }
}

extension PactCoreBindings.AccessPolicy {
    init(_ policy: AccessPolicy) {
        switch policy {
        case .userPresence: self = .userPresence
        case .currentBiometry: self = .currentBiometry
        case .unlockedDevice: self = .unlockedDevice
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
        case .implementedCandidate: self = .implementedCandidate
        }
    }
}

/// The hand-written boundary around an opaque Rust vault controller.
public final class RustPactVault: PactVault {
    private let controller: PactCoreBindings.VaultController
    private let cancelAuthorization: @Sendable () -> Void

    /// Creates the handle with a private directory and the platform providers.
    public init(
        directory: String,
        storage: any SecureStorage,
        protectFiles: @escaping @Sendable () throws(PactCoreError) -> Void,
        cancelAuthorization: @escaping @Sendable () -> Void
    ) throws(PactCoreError) {
        self.cancelAuthorization = cancelAuthorization
        controller = try callCore {
            try PactCoreBindings.VaultController(
                directory: directory,
                storage: SecureStorageBridge(storage),
                files: VaultFilesBridge(protectFiles)
            )
        }
    }

    /// Runs one action outside the main actor.
    @concurrent
    public func perform(_ action: VaultAction) async throws(PactCoreError) -> VaultStatus {
        let cancellationFailure = Mutex<PactCoreError?>(nil)
        let response = await withTaskCancellationHandler {
            Result { () throws(PactCoreError) -> VaultStatus in
                if Task.isCancelled { throw .cancelled }
                return try run(action)
            }
        } onCancel: {
            do throws(PactCoreError) {
                try self.lock()
            } catch let failure {
                cancellationFailure.withLock { $0 = failure }
            }
        }
        if Task.isCancelled {
            throw cancellationFailure.withLock { $0 } ?? .cancelled
        }
        return try response.get()
    }

    private func run(_ action: VaultAction) throws(PactCoreError) -> VaultStatus {
        try callCore {
            let result: PactCoreBindings.VaultStatus
            switch action {
            case .create: result = try controller.createVault()
            case .unlock: result = try controller.unlockVault()
            case .rotateDataKey: result = try controller.rotateDek()
            case .verifyRecipientSeed: result = try controller.verifyRecipientSeed()
            case .setLabel(let label): result = try controller.setVaultLabel(label: label)
            }
            return VaultStatus(keyGeneration: result.keyGeneration, label: result.label)
        }
    }

    /// Stops this session. Rust does not wait for an outstanding platform prompt.
    public func lock() throws(PactCoreError) {
        defer { cancelAuthorization() }
        try callCore { try controller.lockVault() }
    }
}

private final class VaultFilesBridge: PactCoreBindings.VaultFilesProvider {
    private let applyProtection: @Sendable () throws(PactCoreError) -> Void

    init(_ applyProtection: @escaping @Sendable () throws(PactCoreError) -> Void) {
        self.applyProtection = applyProtection
    }

    func protectFiles() throws {
        do {
            try applyProtection()
        } catch {
            throw PactCoreBindings.PactError(error)
        }
    }
}
