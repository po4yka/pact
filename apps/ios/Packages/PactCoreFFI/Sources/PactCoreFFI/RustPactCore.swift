// SPDX-License-Identifier: MPL-2.0

internal import Foundation
#if PACT_EXCHANGE
    public import PactCoreBindings
#else
    internal import PactCoreBindings
#endif
internal import PactCoreRustFFI

/// The ``PactCore`` that calls the Rust core through the generated UniFFI
/// bindings.
///
/// This file and `RustApprovals.swift` are the only hand-written sources of
/// the product that use the generated module. Each `switch`
/// over a generated type is exhaustive and has no `default` case, so a changed
/// binding is a compile error.
public final class RustPactCore: PactCore {
    private let probes = Authorizations<ProtectionLevel>()

    /// Creates the core. The Rust library is part of the application.
    public init() {}

    /// Reads core information independently of authorization prompts.
    public func coreInfo() async throws(PactCoreError) -> CoreInfo {
        try await BlockingCall<CoreInfo>().run(on: CoreQueues.information) {
            () throws(PactCoreError) in
            try callCore { CoreInfo(try PactCoreBindings.coreInfo()) }
        }
    }

    /// Interrupts pending probes and rejects their results.
    public func cancelStorageProbes() {
        probes.cancelAll(closing: false)
    }

    /// Runs a cancellable probe on the authorization queue.
    public func probeSecureStorage(
        _ storage: any SecureStorage,
        policy: AccessPolicy
    ) async throws(PactCoreError) -> ProtectionLevel {
        try await probes.run(interrupt: storage.cancelAuthorization) { () throws(PactCoreError) in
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
    private let actions = Authorizations<VaultStatus>()
    private let controller: PactCoreBindings.VaultController
    #if PACT_EXCHANGE
        /// Gives the Stage B exchange access to this vault through its Rust controller.
        public var trialController: PactCoreBindings.VaultController { controller }
    #endif
    private let cancelAuthorization: @Sendable () -> Void

    /// Creates the handle with a private directory and the platform providers.
    public init(
        directory: String,
        storage: any SecureStorage,
        readBootTime: @escaping @Sendable () -> VaultBootTime?,
        protectFiles: @escaping @Sendable () throws(PactCoreError) -> Void
    ) throws(PactCoreError) {
        cancelAuthorization = storage.cancelAuthorization
        controller = try callCore {
            try PactCoreBindings.VaultController(
                directory: directory,
                storage: SecureStorageBridge(storage),
                files: VaultFilesBridge(protectFiles),
                clock: VaultClockBridge(readBootTime)
            )
        }
    }

    /// Reads only the next action, without opening the vault.
    public func entry() async throws(PactCoreError) -> VaultEntry {
        try await BlockingCall<VaultEntry>().run(on: CoreQueues.information) {
            () throws(PactCoreError) in
            try callCore {
                switch try self.controller.vaultEntry() {
                case .create: VaultEntry.create
                case .resume: VaultEntry.resume
                case .unlock: VaultEntry.unlock
                case .orphaned: VaultEntry.orphaned
                }
            }
        }
    }

    /// Deletes the keys that have no vault. No prompt shows.
    public func reset() async throws(PactCoreError) {
        try await BlockingCall<Void>().run(on: CoreQueues.information) {
            () throws(PactCoreError) in
            try callCore { try self.controller.resetVault() }
        }
    }

    /// Runs one action outside the main actor.
    public func perform(_ action: VaultAction) async throws(PactCoreError) -> VaultStatus {
        try await actions.run(retire: lock) {
            () throws(PactCoreError) in try self.run(action)
        }
    }

    private func run(_ action: VaultAction) throws(PactCoreError) -> VaultStatus {
        try callCore {
            let result: PactCoreBindings.VaultStatus
            switch action {
            case .prepareJournal: result = try controller.prepareJournal()
            case .cleanJournal: result = try controller.cleanJournal()
            case .create: result = try controller.createVault()
            case .unlock: result = try controller.unlockVault()
            case .rotateDataKey: result = try controller.rotateDek()
            case .rotateRecipientSeed: result = try controller.rotateRecipientSeed()
            case .verifyRecipientSeed: result = try controller.verifyRecipientSeed()
            case .setLabel(let label): result = try controller.setVaultLabel(label: label)
            }
            return VaultStatus(result)
        }
    }

    /// Explicit local upgrade. Never opens a trial journal.
    public func prepareJournal() async throws(PactCoreError) -> VaultStatus {
        try await actions.run(retire: lock) {
            () throws(PactCoreError) in
            try callCore { VaultStatus(try self.controller.prepareJournal()) }
        }
    }

    /// Stops this session. Rust does not wait for an outstanding platform prompt.
    public func lock() throws(PactCoreError) {
        actions.cancelAll(closing: true)
        defer { cancelAuthorization() }
        try callCore { try controller.lockVault() }
    }
}

private final class VaultClockBridge: PactCoreBindings.VaultClockProvider {
    private let sample: @Sendable () -> VaultBootTime?

    init(_ sample: @escaping @Sendable () -> VaultBootTime?) {
        self.sample = sample
    }

    func readBootTime() -> PactCoreBindings.VaultBootTime? {
        sample().map {
            PactCoreBindings.VaultBootTime(bootId: $0.bootID, elapsedMillis: $0.elapsedMillis)
        }
    }

    func readUnixSeconds() throws -> UInt64 {
        guard let seconds = UInt64(exactly: Date().timeIntervalSince1970.rounded(.down)) else {
            throw PactCoreBindings.PactError.StaleState
        }
        return seconds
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
