// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactHandover
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// A capsule with correct framing. The core rejects other bytes before it looks for the contact.
    func framedCapsule(route: UInt8) -> Data {
        var bytes: [UInt8] = [0xA3, 0, 0xA4, 0, 1, 1, 2, 2, 0x58, 32]
        bytes += [UInt8](repeating: 7, count: 32)
        bytes += [3, 0x58, 32]
        bytes += [UInt8](repeating: route, count: 32)
        bytes += [1, 0x59, 0x04, 0x60]
        bytes += [UInt8](repeating: 1, count: 1120)
        bytes += [2, 0x50]
        bytes += [UInt8](repeating: 2, count: 16)
        return Data(bytes)
    }

    /// The route of a capsule selects a contact, but only the user starts the check (ADR-051).
    @MainActor
    struct SenderMatchTests {
        private let capsule = framedCapsule(route: 1)
        private let second = framedCapsule(route: 2)
        private let session = FakeJournalSession(
            contacts: [savedContact(1), savedContact(2)],
            hasIdentity: true
        )

        private func opened(sender: UInt8?, selected: UInt8? = nil) async -> SavedInbox {
            session.state.withLock { $0.sender = sender.map { Data([$0]) } }
            let model = SavedInbox(session: session)
            await model.update(.list)
            if let selected { await model.update(.select(Data([selected]))) }
            return model
        }

        private var text: String { CapsuleText.message(note: "Pact message", capsule) }
        private var reviewed: [Data] { session.state.withLock { $0.reviewed } }

        @Test func aCapsuleSelectsItsContactAndWaitsForTheUser() async throws {
            let model = await opened(sender: 2)
            #expect(model.receive(text: text))
            #expect(model.needsSender)
            await model.findSender()
            #expect(!model.needsSender)
            #expect(model.sender?.id == Data([2]))
            let inbox = try #require(model.inbox)
            #expect(inbox.selectedContact?.id == Data([2]))
            #expect(model.pending?.packet == capsule)
            #expect(reviewed.isEmpty)
            await model.verify(inbox)
            #expect(reviewed == [capsule])
            #expect(model.pending == nil)
            #expect(model.senderMatch == nil)
        }

        @Test func anUnknownRouteSelectsNothingAndCannotStartACheck() async throws {
            let model = await opened(sender: nil, selected: 1)
            #expect(model.receive(text: text))
            await model.findSender()
            #expect(model.senderMatch == .unknown)
            let inbox = try #require(model.inbox)
            #expect(inbox.selectedContact?.id == Data([1]))
            await model.verify(inbox)
            #expect(reviewed.isEmpty)
            #expect(model.pending != nil)
        }

        @Test func aKeyChangeOfTheSenderStopsTheSelection() async {
            session.state.withLock {
                $0.tasks = [RecoveryTask(relationship: Data([2]), kind: .rotation)]
            }
            let model = await opened(sender: 2)
            #expect(model.receive(text: text))
            await model.findSender()
            #expect(model.senderPaused)
            #expect(model.inbox == nil)
            #expect(reviewed.isEmpty)
        }

        @Test func aRemovedContactOfAWaitingCapsuleGivesTheReason() async {
            let model = await opened(sender: 2)
            #expect(model.receive(text: text))
            await model.findSender()
            session.state.withLock { $0.contacts.removeAll { $0.id == Data([2]) } }
            await model.update(.remove(Data([2])))
            #expect(model.sender == nil)
            #expect(model.pending?.packet == capsule)
            #expect(model.senderNotice != nil)
            #expect(reviewed.isEmpty)
        }

        @Test func aPasteForAnotherContactWaitsUntilTheUserSeesIt() async throws {
            let model = await opened(sender: 2, selected: 1)
            await model.paste(text, in: try #require(model.inbox))
            #expect(model.pending?.packet == capsule)
            #expect(reviewed.isEmpty)
            await model.findSender()
            #expect(model.inbox?.selectedContact?.id == Data([2]))
        }

        @Test func aSecondCapsuleNeverGoesToTheOpenContact() async throws {
            let model = await opened(sender: nil, selected: 1)
            #expect(model.receive(text: text))
            await model.findSender()
            session.state.withLock { $0.sender = Data([2]) }
            let inbox = try #require(model.inbox)
            await model.paste(CapsuleText.encode(second), in: inbox)
            #expect(model.fileWaiting)
            #expect(model.pending?.packet == capsule)
            model.pending = nil
            await model.open(second, in: inbox)
            #expect(model.pending?.packet == second)
            #expect(reviewed.isEmpty)
        }

        /// The core would refuse the capsule, and its message is about the open request.
        @Test func aPasteWithoutAMatchGivesTheReasonAndOpensNothing() async throws {
            let model = await opened(sender: nil, selected: 1)
            let inbox = try #require(model.inbox)
            await model.paste(text, in: inbox)
            #expect(inbox.message == .noMatch)
            #expect(reviewed.isEmpty)
            #expect(model.pending == nil)
            #expect(model.inbox === inbox)
            session.state.withLock { $0.sender = Data([1]) }
            await model.paste(text, in: inbox)
            #expect(inbox.message != .noMatch)
            #expect(reviewed == [capsule])
        }

        @Test func aWaitingMessageIsAboveTheActionsOfItsContact() async throws {
            let model = await opened(sender: 2)
            #expect(model.receive(text: text))
            await model.findSender()
            let inbox = try #require(model.inbox)
            func rows() throws -> [String] {
                try accessibilityLabels(
                    of: InboxScreen(model: inbox, onEndSession: nil, directory: model),
                    height: 956
                )
            }
            let waiting = try rows()
            let check = try #require(waiting.firstIndex(of: "Check message"), "\(waiting)")
            let action = try #require(waiting.firstIndex(of: "Send a contact check"))
            #expect(check < action, "\(waiting)")
            #expect(!waiting.contains("Open a .pact file"), "\(waiting)")
            model.pending = nil
            let discarded = try rows()
            #expect(!discarded.contains("Check message"), "\(discarded)")
            #expect(discarded.contains("Open a .pact file"), "\(discarded)")
        }

        @Test func theListScrollsToTheWaitingMessageAndToASecondOne() async {
            let model = await opened(sender: nil)
            #expect(model.waitingRow == nil)
            #expect(model.receive(text: text))
            #expect(model.waitingRow == nil)
            await model.findSender()
            #expect(model.waitingRow == SenderRows.notice)
            #expect(model.receive(text: text))
            #expect(model.waitingRow == FileWaitingNote.row)
            model.pending = nil
            #expect(model.waitingRow == nil)
            session.state.withLock { $0.sender = Data([2]) }
            #expect(model.receive(text: text))
            await model.findSender()
            #expect(model.waitingRow == SenderRows.contact)
        }

        @Test func aFailedLookupOfAPasteIsVisible() async throws {
            let model = await opened(sender: 1, selected: 1)
            session.state.withLock { $0.fails = true }
            let inbox = try #require(model.inbox)
            await model.paste(text, in: inbox)
            #expect(reviewed.isEmpty)
            #expect(model.inbox !== inbox || model.invalidFile)
        }

        @Test func aDraftOfAnotherContactStaysOpen() async throws {
            let model = await opened(sender: 2, selected: 1)
            let inbox = try #require(model.inbox)
            inbox.drafting = true
            #expect(model.receive(text: text))
            await model.findSender()
            #expect(model.inbox === inbox)
            #expect(model.sender?.id == Data([2]))
            #expect(!model.senderSelected)
            await model.verify(inbox)
            #expect(reviewed.isEmpty)
            await model.update(.select(Data([2])))
            #expect(model.senderSelected)
        }

        @Test func aPasteForTheSelectedContactOpensAtOnce() async throws {
            let model = await opened(sender: 1, selected: 1)
            await model.paste(text, in: try #require(model.inbox))
            #expect(model.pending == nil)
            #expect(reviewed == [capsule])
        }

        @Test func aFailedLookupAndALockDropTheCapsule() async {
            let model = await opened(sender: 2)
            #expect(model.receive(text: text))
            session.state.withLock { $0.fails = true }
            await model.findSender()
            #expect(model.pending == nil)
            session.state.withLock { $0.fails = false }
            await model.update(.list)
            #expect(!model.receive(text: "hello"))
            #expect(model.receive(text: text))
            #expect(model.pending?.packet == capsule)
            model.lock()
            #expect(model.pending == nil)
            #expect(!model.needsSender)
            #expect(!model.receive(text: text))
        }
    }
#endif
