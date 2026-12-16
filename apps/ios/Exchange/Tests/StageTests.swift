// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import Foundation
import LocalAuthentication
import PactCoreFFI
import Testing

@testable import Stage

@MainActor
struct StageTests {
    @Test
    func requestTimeUsesWholeMinutesAndClosesAtExpiry() {
        func status(_ now: TimeInterval) -> RemainingTime {
            RemainingTime(expiry: 300, at: Date(timeIntervalSince1970: now))
        }
        #expect(status(180) == .minutes(2))
        #expect(status(240) == .minutes(1))
        #expect(status(240.1) == .lessThanOneMinute)
        #expect(status(299.99) == .lessThanOneMinute)
        #expect(status(300) == .expired)
        #expect(status(301) == .expired)
        #expect(status(-1) == .expired)
    }

    #if targetEnvironment(simulator)
        @Test
        func aSimulatorCannotCreateAPairingOffer() throws {
            let directory = URL.temporaryDirectory.appending(path: UUID().uuidString)
            try FileManager.default.createDirectory(
                at: directory,
                withIntermediateDirectories: false
            )
            defer { try? FileManager.default.removeItem(at: directory) }
            let core = try Exchange(
                native: Signer(),
                directory: directory.path,
                vault: trialVault(directory).trialController,
                language: .english
            )
            #expect(throws: ExchangeError.Unavailable) { try core.offer() }
        }
    #endif

    @Test
    func aClosedSessionDiscardsLateAuthorizations() throws {
        let signer = Signer()
        #expect(throws: ExchangeError.Cancelled) {
            try signer.withContext { context in
                #expect(context.touchIDAuthenticationAllowableReuseDuration == 0)
                signer.invalidate()
                var error: NSError?
                let valid = unsafe context.canEvaluatePolicy(
                    .deviceOwnerAuthentication,
                    error: &error
                )
                #expect(!valid)
                #expect(error?.code == LAError.invalidContext.rawValue)
            }
        }
        #expect(throws: ExchangeError.Cancelled) { try signer.clock() }
    }

    @Test
    func aStaleScreenCannotStartAnOperation() {
        let model = StageModel()
        let original = model.generation
        model.end()
        model.run(.start, generation: original)
        #expect(!model.busy)
        #expect(model.step == .idle)
    }

    @Test
    func aCancelledWorkerCannotStartAnotherPairing() async {
        let session = Session()
        session.invalidate()
        await #expect(throws: ExchangeError.Cancelled) { try await session.run(.start) }
    }

    @Test
    func privateFileInputIsBoundedAndRejectsLinks() throws {
        let directory = URL.temporaryDirectory.appending(path: UUID().uuidString)
        let file = directory.appending(path: "in")
        #expect(throws: MissingInput.self) { try Files.read(file, limit: 2) }
        let link = directory.appending(path: "link")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: false)
        defer { try? FileManager.default.removeItem(at: directory) }
        try Data([1, 2]).write(to: file)
        try FileManager.default.createSymbolicLink(at: link, withDestinationURL: file)
        #expect(try Files.read(file, limit: 2) == Data([1, 2]))
        #expect(throws: ExchangeError.Storage) { try Files.read(file, limit: 1) }
        #expect(throws: ExchangeError.Storage) { try Files.read(link, limit: 2) }
    }
}
