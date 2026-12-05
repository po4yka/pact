// SPDX-License-Identifier: MPL-2.0

import CryptoKit
import ExchangeBindings
import Foundation
import Testing

@testable import Stage

private nonisolated final class TestSigner: ExchangeNative {
    private let clock = Signer()
    private let classic = P256.Signing.PrivateKey()
    private let quantum: MLDSA87.PrivateKey

    init() throws {
        quantum = try MLDSA87.PrivateKey()
    }

    func keys() throws -> PublicKeys {
        PublicKeys(
            classic: classic.publicKey.x963Representation,
            quantum: quantum.publicKey.rawRepresentation
        )
    }

    func signClassic(message: Data) throws -> Data {
        try classic.signature(for: message).derRepresentation
    }

    func signQuantum(message: Data) throws -> Data {
        try quantum.signature(for: message)
    }

    func elapsedMillis() throws -> UInt64 {
        try clock.elapsedMillis()
    }

    func enroll(challenge: Data) throws -> [Data] { [] }

    func confirm(prompt: String, extra: Data) throws -> Data {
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
        #expect(result.contains(approve ? "confirmed" : "declined"))
        #expect(result.contains("No trusted display proof"))
        #expect(throws: ExchangeError.Stale) { try first.accept(capsule: packet) }
    }

    private func create(in folder: URL, name: String) throws -> Exchange {
        let directory = folder.appending(path: name)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        return try Exchange(native: TestSigner(), directory: directory.path)
    }
}
