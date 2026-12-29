// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactHandover
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// The capsule of the share extension in the application (ADR-056).
    @MainActor
    struct SharedHandoverTests {
        private let file = FileManager.default.temporaryDirectory.appending(path: "\(UUID()).pact")
        private let model = SavedInbox(
            session: FakeJournalSession(contacts: [savedContact(1)], hasIdentity: true)
        )
        private var waits: Bool { FileManager.default.fileExists(atPath: file.path()) }

        private func share(_ capsule: Data) throws {
            #expect(try SharedCapsule.save(CapsuleText.encode(capsule), to: file))
        }

        private func finishReading() async throws {
            while model.readingFile { try await Task.sleep(for: .milliseconds(5)) }
        }

        private func remove() { try? FileManager.default.removeItem(at: file) }

        @Test func aLockDoesNotLoseTheMessage() async throws {
            defer { remove() }
            try share(framedCapsule(route: 1))
            #expect(model.receiveShared(file))
            try await finishReading()
            #expect(model.pending?.packet == framedCapsule(route: 1))
            model.lock()
            #expect(model.pending?.packet == framedCapsule(route: 1))
            #expect(waits)
            #expect(!model.receiveShared(file))
            model.finishPending()
            #expect(model.pending == nil)
            #expect(!waits)
        }

        @Test func aLockDuringTheReadKeepsTheFile() async throws {
            defer { remove() }
            try share(framedCapsule(route: 1))
            #expect(model.receiveShared(file))
            model.lock()
            #expect(model.pending == nil)
            #expect(waits)
            #expect(model.receiveShared(file))
            try await finishReading()
            #expect(model.pending != nil)
        }

        @Test func aNewerMessageComesAfterTheWaitingOne() async throws {
            defer { remove() }
            try share(framedCapsule(route: 1))
            #expect(model.receiveShared(file))
            try await finishReading()
            try share(framedCapsule(route: 2))
            #expect(!model.receiveShared(file))
            #expect(!model.fileWaiting)
            model.finishPending()
            try await finishReading()
            #expect(model.pending?.packet == framedCapsule(route: 2))
            #expect(waits)
        }

        @Test func anOpenedFileGoesFirst() async throws {
            defer { remove() }
            let opened = try TrialTransfer.file(framedCapsule(route: 1), revocation: false)
            model.receive(bytes: opened)
            try share(framedCapsule(route: 2))
            #expect(!model.receiveShared(file))
            #expect(model.pending?.packet == framedCapsule(route: 1))
            model.lock()
            #expect(model.pending == nil)
            #expect(waits)
        }

        @Test func bytesWithoutAMessageAreRemovedOnce() async throws {
            defer { remove() }
            try share(Data([1, 2, 3]))
            #expect(model.receiveShared(file))
            try await finishReading()
            #expect(model.pending == nil)
            #expect(model.invalidFile)
            #expect(!waits)
            #expect(!model.receiveShared(file))
        }
    }
#endif
