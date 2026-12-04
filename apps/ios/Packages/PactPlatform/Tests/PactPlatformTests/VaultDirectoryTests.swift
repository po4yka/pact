// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import Synchronization
import Testing

@testable import PactPlatform

/// A memory-only platform key provider for the database integration test.
private final class TestSlots: SecureStorage {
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
            // A runtime can accept the attribute write without retaining Complete protection.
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
            protectFiles: { () throws(PactCoreError) in
                called.withLock { $0 = true }
                throw .storageFailure
            },
            cancelAuthorization: {}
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
        // File protection and key slots are test providers. The controller and its database
        // use the same linked Rust core as the application on both device and simulator.
        try await exerciseRustVault(in: directory, protect: {})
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
        func controller() throws -> RustPactVault {
            try RustPactVault(
                directory: directory.path,
                storage: slots,
                protectFiles: check,
                cancelAuthorization: {}
            )
        }
        let vault = try controller()
        #expect(try await vault.perform(.create).keyGeneration == 1)
        #expect(try await vault.perform(.setLabel("Example label")).label == "Example label")
        #expect(try await vault.perform(.verifyRecipientSeed).keyGeneration == 1)
        #expect(try await vault.perform(.rotateDataKey).keyGeneration == 2)
        try vault.lock()
        let reopened = try controller()
        let status = try await reopened.perform(.unlock)
        #expect(status == VaultStatus(keyGeneration: 2, label: "Example label"))
        #expect(try await reopened.perform(.verifyRecipientSeed) == status)
        try reopened.lock()
        let names = seen.withLock { $0 }
        #expect(
            names.isSuperset(of: [
                "vault.sqlite3", "vault.sqlite3-wal", "vault.sqlite3-shm", "vault.lock",
            ])
        )
    }
}
