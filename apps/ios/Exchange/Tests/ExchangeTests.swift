// SPDX-License-Identifier: MPL-2.0

import CryptoKit
import ExchangeBindings
import Foundation
import PactCoreFFI
import Synchronization
import Testing

@testable import Stage

nonisolated final class TestSigner: ExchangeNative {
    private let source = Signer()
    private let manager = P256.Signing.PrivateKey()
    private let managerPQ: MLDSA87.PrivateKey
    private let classic = P256.Signing.PrivateKey()
    private let quantum: MLDSA87.PrivateKey

    init() throws {
        managerPQ = try MLDSA87.PrivateKey()
        quantum = try MLDSA87.PrivateKey()
    }

    func managementKeys() throws -> PublicKeys {
        PublicKeys(
            classic: manager.publicKey.x963Representation,
            quantum: managerPQ.publicKey.rawRepresentation
        )
    }

    func signManagementClassic(message: Data, progress: Authorization) throws -> Data {
        try manager.signature(for: message).derRepresentation
    }

    func signManagementQuantum(message: Data, progress: Authorization) throws -> Data {
        try managerPQ.signature(for: message)
    }

    func keys() throws -> PublicKeys {
        PublicKeys(
            classic: classic.publicKey.x963Representation,
            quantum: quantum.publicKey.rawRepresentation
        )
    }

    func signClassic(message: Data, progress: Authorization) throws -> Data {
        try classic.signature(for: message).derRepresentation
    }

    func signQuantum(message: Data, progress: Authorization) throws -> Data {
        try quantum.signature(for: message)
    }

    func clock() throws -> ExchangeClock {
        try source.clock()
    }

    func enroll(challenge: Data) throws -> [Data] { [] }

    func confirm(prompt: String, extra: Data, progress: Authorization) throws -> Data {
        throw ExchangeError.Unavailable
    }

    func signConfirmation() throws -> Data {
        throw ExchangeError.Unavailable
    }
}

nonisolated struct ExchangeTests {
    @Test(arguments: [true, false])
    func exchangeWithTestKeys(approve: Bool) throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let first = try create(in: folder, name: "first")
        let second = try create(in: folder, name: "second")
        defer {
            first.lock()
            second.lock()
        }

        try pair(first, second)
        let request = try first.request()
        try first.handoff(packet: request)
        let review = try second.review(capsule: request)
        #expect(review.contains("From paired device"))
        let deadline = try first.deadlineSeconds()
        #expect(try second.deadlineSeconds() == deadline)
        let packet = try second.reply(approve: approve)
        #expect(try second.reply(approve: approve) == packet)
        try second.handoff(packet: packet)
        let result = try first.accept(capsule: packet)
        #expect(result.decision == (approve ? .approved : .declined))
        #expect(result.deviceId.filter { $0 != " " }.count == 64)
        #expect(!result.trustedDisplay)
        #expect(throws: ExchangeError.Stale) { try first.accept(capsule: packet) }
    }

    @Test(arguments: [true, false])
    func keyUpdateBeforeRequestOrAfterReply(afterReply: Bool) throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let owner = try create(in: folder, name: "owner")
        let contact = try create(in: folder, name: "contact")
        defer {
            owner.lock()
            contact.lock()
        }
        try pair(owner, contact)
        if !afterReply { try update(owner, contact) }

        let request = try owner.request()
        try owner.handoff(packet: request)
        _ = try contact.review(capsule: request)
        let deadline = try owner.deadlineSeconds()
        let reply = try contact.reply(approve: true)
        try contact.handoff(packet: reply)
        let resend = try contact.resendReply()
        #expect(resend == reply)
        try contact.handoff(packet: resend)

        if afterReply {
            try update(owner, contact)
            #expect(try owner.deadlineSeconds() == deadline)
            #expect(throws: ExchangeError.Stale) { try contact.resendReply() }
        }
        let result = try owner.accept(capsule: reply)
        #expect(result.decision == .approved)
        #expect(!result.trustedDisplay)
        #expect(throws: ExchangeError.Stale) { try owner.accept(capsule: reply) }
    }

    @Test
    func aVerifiedProposalDuringReviewClosesTheRequest() throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let owner = try create(in: folder, name: "owner")
        let contact = try create(in: folder, name: "contact")
        defer {
            owner.lock()
            contact.lock()
        }
        try pair(owner, contact)
        let request = try owner.request()
        try owner.handoff(packet: request)
        _ = try contact.review(capsule: request)
        try update(owner, contact)
        #expect(throws: ExchangeError.Stale) { try contact.reply(approve: true) }
    }

    private func pair(_ first: Exchange, _ second: Exchange) throws {
        let a = try first.offer()
        let b = try second.offer()
        let firstCode = try first.compare(peer: b)
        #expect(try second.compare(peer: a) == firstCode)
        let c = try first.introduce()
        let d = try second.introduce()
        let secondCode = try first.inspect(introduction: d)
        #expect(try second.inspect(introduction: c) == secondCode)
        #expect(firstCode != secondCode)
        try first.pair()
        try second.pair()
    }

    private func update(_ owner: Exchange, _ contact: Exchange) throws {
        let proposal = try owner.rotateKey()
        try owner.handoffUpdate(packet: proposal)
        let challenge = try contact.challengeKey(packet: proposal)
        try contact.handoffUpdate(packet: challenge)
        let proof = try owner.proveKey(packet: challenge)
        try owner.handoffUpdate(packet: proof)
        try contact.acceptKey(packet: proof)
    }

    func create(in folder: URL, name: String, language: ExchangeLanguage = .english) throws
        -> Exchange
    {
        let directory = folder.appending(path: name)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        return try Exchange(
            native: TestSigner(),
            directory: directory.path,
            vault: trialVault(directory).trialController,
            language: language
        )
    }
}

nonisolated func trialVault(_ directory: URL, slots: TestSlots = TestSlots()) throws
    -> RustPactVault
{
    try RustPactVault(
        directory: directory.path,
        storage: slots,
        readBootTime: { VaultBootTime(bootID: "test", elapsedMillis: 42) },
        protectFiles: {}
    )
}

/// A memory-only platform key provider for the database integration test.
nonisolated final class TestSlots: SecureStorage {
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
