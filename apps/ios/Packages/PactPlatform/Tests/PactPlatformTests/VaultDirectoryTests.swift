// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import Synchronization
import Testing

@testable import PactPlatform

/// A memory-only platform key provider for the database integration test.
private final class TestSlots: SecureStorage {
    func cancelAuthorization() {}

    private let items = Mutex<[SecretItem: Data]>([:])

    /// The policy that the Rust core requires for each item.
    private static func policy(of item: SecretItem) -> AccessPolicy {
        switch item {
        case .vaultAnchorA, .vaultAnchorB: .unlockedDevice
        default: .userPresence
        }
    }

    func contains(_ item: SecretItem) -> Bool {
        items.withLock { $0[item] != nil }
    }

    func protect(
        _ item: SecretItem,
        policy: AccessPolicy,
        secret: Data
    ) throws(PactCoreError) -> ProtectionLevel {
        guard policy == Self.policy(of: item) else { throw .unsupportedCapability }
        let inserted = items.withLock {
            if $0[item] != nil { return false }
            $0[item] = secret
            return true
        }
        guard inserted else { throw .storageFailure }
        return .keychain
    }

    func open(_ item: SecretItem, policy: AccessPolicy) throws(PactCoreError) -> Data? {
        guard policy == Self.policy(of: item) else { throw .unsupportedCapability }
        return items.withLock { $0[item] }
    }

    func delete(_ item: SecretItem) throws(PactCoreError) {
        items.withLock { $0[item] = nil }
    }
}

@Suite struct VaultDirectoryTests {
    private func temporaryDirectory() -> URL {
        FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
    }

    #if targetEnvironment(simulator)
        private func simulatorSupportsCompleteDirectories() throws -> Bool {
            let probe = temporaryDirectory()
            let manager = FileManager.default
            try manager.createDirectory(
                at: probe,
                withIntermediateDirectories: true,
                attributes: [.protectionKey: FileProtectionType.complete]
            )
            defer { try? manager.removeItem(at: probe) }
            try manager.setAttributes(
                [.protectionKey: FileProtectionType.complete],
                ofItemAtPath: probe.path
            )
            let actual = try probe.resourceValues(forKeys: [.fileProtectionKey])
            return actual.fileProtection == .complete
        }
    #endif

    @Test func theDatabaseAndOpenSidecarsHaveTheRequiredAttributes() async throws {
        let directory = temporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        #if targetEnvironment(simulator)
            if try !simulatorSupportsCompleteDirectories() {
                #expect(throws: PactCoreError.storageFailure) {
                    try VaultDirectory.prepare(in: directory)
                }
                #expect(try FileManager.default.contentsOfDirectory(atPath: directory.path).isEmpty)
                return
            }
        #endif
        let files = try VaultDirectory.prepare(in: directory)
        try await exerciseRustVault(in: directory) { () throws(PactCoreError) in
            try files.protectFiles()
            do {
                let children = try FileManager.default.contentsOfDirectory(
                    at: directory,
                    includingPropertiesForKeys: nil
                )
                for child in children {
                    let actual = try child.resourceValues(forKeys: [
                        .fileProtectionKey, .isExcludedFromBackupKey,
                    ])
                    #expect(actual.fileProtection == .complete)
                    #expect(actual.isExcludedFromBackup == true)
                }
            } catch {
                throw .storageFailure
            }
        }
    }

    @Test func fileProtectionFailureStopsSetupBeforeWritingKeys() async throws {
        let directory = temporaryDirectory()
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let slots = TestSlots()
        let called = Mutex(false)
        let vault = try RustPactVault(
            directory: directory.path,
            storage: slots,
            readBootTime: DeviceBootClock.read,
            protectFiles: { () throws(PactCoreError) in
                called.withLock { $0 = true }
                throw .storageFailure
            }
        )
        await #expect(throws: PactCoreError.storageFailure) {
            try await vault.perform(.create)
        }
        let didCall = called.withLock { $0 }
        #expect(didCall)
        for item in SecretItem.allCases {
            #expect(!slots.contains(item))
        }
    }

    @Test func theRustVaultReopensTheRecordAndSeedAcrossRotation() async throws {
        let directory = temporaryDirectory()
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        try await exerciseRustVault(in: directory, protect: {})
    }

    @Test func recipientRotationSurvivesReopenUntilBootEvidenceIsLost() async throws {
        let directory = temporaryDirectory()
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let slots = TestSlots()
        let id = UUID().uuidString
        func controller(at elapsed: UInt64?) throws -> RustPactVault {
            try RustPactVault(
                directory: directory.path,
                storage: slots,
                readBootTime: { elapsed.map { VaultBootTime(bootID: id, elapsedMillis: $0) } },
                protectFiles: {}
            )
        }
        let initial = try controller(at: 100)
        #expect(try await initial.entry() == .create)
        _ = try await initial.perform(.create)
        let rotated = try await initial.perform(.rotateRecipientSeed)
        #expect(rotated.keyGeneration == 1)
        #expect(rotated.recipientGeneration == 2)
        #expect(rotated.retiringGeneration == 1)
        try initial.lock()
        let reopened = try controller(at: 120)
        #expect(try await reopened.entry() == .unlock)
        #expect(try await reopened.perform(.unlock) == rotated)
        let again = try await reopened.perform(.rotateRecipientSeed)
        #expect(again.recipientGeneration == 3)
        #expect(again.retiringGeneration == 2)
        try reopened.lock()
        let uncertain = try controller(at: nil)
        let closed = try await uncertain.perform(.unlock)
        #expect(closed.recipientGeneration == 3)
        #expect(closed.retiringGeneration == nil)
        #expect(!slots.contains(.recipientSeedB))
        #expect(try await uncertain.perform(.verifyRecipientSeed) == closed)
        try uncertain.lock()
    }

    private func exerciseRustVault(
        in directory: URL,
        protect: @escaping @Sendable () throws(PactCoreError) -> Void
    ) async throws {
        let slots = TestSlots()
        let seen = Mutex<Set<String>>([])
        let check = { @Sendable () throws(PactCoreError) -> Void in
            try protect()
            do {
                let names = try FileManager.default.contentsOfDirectory(atPath: directory.path)
                seen.withLock { $0.formUnion(names) }
            } catch {
                throw .storageFailure
            }
        }
        func controller() throws -> any PactVault {
            try RustPactVault(
                directory: directory.path,
                storage: slots,
                readBootTime: DeviceBootClock.read,
                protectFiles: check
            )
        }
        let vault = try controller()
        let rotated = try await prepareAndRotate(vault)
        try vault.lock()
        let reopened = try controller()
        let status = try await reopened.perform(.unlock)
        #expect(status == rotated)
        #expect(try await reopened.perform(.verifyRecipientSeed) == status)
        try reopened.lock()
        let names = seen.withLock { $0 }
        #expect(
            names.isSuperset(of: [
                "vault.sqlite3", "vault.sqlite3-wal", "vault.sqlite3-shm", "vault.lock",
            ])
        )
    }

    private func prepareAndRotate(_ vault: any PactVault) async throws -> VaultStatus {
        let created = try await vault.perform(.create)
        #expect(created.keyGeneration == 1)
        #expect(created.journal == nil)
        #expect(created.capacity == nil)
        let prepared = try await vault.perform(.prepareJournal)
        #expect(prepared.journal == [])
        let usage = try #require(prepared.capacity)
        #expect(usage.events == 0)
        #expect(usage.retentionDays == 90)
        #expect(usage.removableBytes == 0)
        #expect(try await vault.perform(.cleanJournal) == prepared)
        #expect(try await vault.perform(.setLabel("Example label")).label == "Example label")
        #expect(try await vault.perform(.verifyRecipientSeed).keyGeneration == 1)
        let rotated = try await vault.perform(.rotateDataKey)
        #expect(rotated.keyGeneration == 2)
        #expect(rotated.label == "Example label")
        #expect(rotated.recipientGeneration == 1)
        #expect(rotated.retiringGeneration == nil)
        #expect(rotated.journal == [])
        #expect(rotated.capacity == usage)
        return rotated
    }
}
