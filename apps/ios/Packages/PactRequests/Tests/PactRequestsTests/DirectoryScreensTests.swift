// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// The screens that the rows of the contact list open.
    @MainActor
    struct DirectoryScreensTests {
        private let fingerprint =
            "2ABB36F1 76F54A93 9DFF487D 7F9D6AC1 52D0A354 A0CAD884 8B696DCE 99EE1186"

        private func model() async -> SavedInbox { await modelAndSession().0 }

        private func modelAndSession() async -> (SavedInbox, FakeJournalSession) {
            var contact = SavedContact(
                id: Data([1]),
                name: "Nino Beridze iPhone",
                fingerprint: fingerprint
            )
            contact.localAlias = "Nino, work"
            let session = FakeJournalSession(contacts: [contact], hasIdentity: true)
            session.state.withLock {
                $0.records = [
                    JournalRecord(
                        relationship: contact.id,
                        device: contact.name,
                        fingerprint: fingerprint,
                        incoming: true,
                        created: Date(timeIntervalSince1970: 1_800_000_000),
                        status: .declined,
                        intent: .contactCheck,
                        extra: nil,
                        payment: nil,
                        remote: nil
                    )
                ]
                $0.tasks = [
                    RecoveryTask(relationship: contact.id, kind: .review),
                    RecoveryTask(relationship: contact.id, kind: .rotation),
                ]
            }
            let model = SavedInbox(session: session)
            await model.update(.list)
            return (model, session)
        }

        private func tasks(_ model: SavedInbox, close: @escaping () -> Void = {}) -> some View {
            RecoveryTasks(
                model: model,
                showRequests: {},
                openRemote: {},
                openDevices: {},
                close: close
            )
        }

        @Test(arguments: SnapshotVariant.all)
        func theDetailsOfAContact(variant: SnapshotVariant) async {
            let screen = details(await model())
            assertScreen(screen, variant, named: "contact-details")
        }

        @Test(arguments: SnapshotVariant.all)
        func theExchangesToContinue(variant: SnapshotVariant) async {
            let screen = tasks(await model()).environment(\.scenePhase, .active)
            assertScreen(screen, variant, named: "continue-exchange")
        }

        @Test func aLockRemovesTheNamesFromTheScreens() async throws {
            let model = await model()
            let details = details(model)
            #expect(try accessibilityLabels(of: details, height: 900).contains("Nino, work"))
            #expect(try accessibilityLabels(of: tasks(model), height: 900).contains("Nino, work"))
            model.lock()
            #expect(try !accessibilityLabels(of: details, height: 900).contains("Nino, work"))
            #expect(try !accessibilityLabels(of: tasks(model), height: 900).contains("Nino, work"))
        }

        /// Shows the screen above a root, runs the change, and waits until the screen closes.
        private func closes(
            _ screen: (@escaping () -> Void) -> some View,
            after change: () async -> Void
        ) async throws -> Bool {
            let stack = PushedScreen()
            stack.screen = AnyView(screen { stack.isOpen = false })
            let host = UIHostingController(rootView: PushedView(stack: stack))
            let window = windowWithoutScene(frame: CGRect(x: 0, y: 0, width: 440, height: 900))
            window.rootViewController = host
            window.isHidden = false
            defer { window.isHidden = true }
            window.layoutIfNeeded()
            try await Task.sleep(for: .milliseconds(600))
            #expect(navigationController(in: host)?.viewControllers.count == 2)
            await change()
            for _ in 0..<40 where stack.isOpen { try await Task.sleep(for: .milliseconds(50)) }
            let navigation = try #require(navigationController(in: host))
            for _ in 0..<40 where navigation.viewControllers.count > 1 {
                try await Task.sleep(for: .milliseconds(50))
            }
            return !stack.isOpen && navigation.viewControllers.count == 1
        }

        private func navigationController(in parent: UIViewController) -> UINavigationController? {
            if let found = parent as? UINavigationController { return found }
            return parent.children.lazy.compactMap(navigationController(in:)).first
        }

        private func details(_ model: SavedInbox, close: @escaping () -> Void = {})
            -> ContactDetails
        {
            ContactDetails(
                model: model,
                id: Data([1]),
                enlarge: { _ in },
                revoke: { _ in },
                close: close
            )
        }

        @Test func aFileClosesTheScreensAboveTheList() async throws {
            for change: (SavedInbox) -> Void in [
                { $0.invitation = Data([7]) }, { $0.receive(bytes: Data([7])) },
            ] {
                let first = await model()
                #expect(try await closes({ details(first, close: $0) }) { change(first) })
                let second = await model()
                #expect(try await closes({ tasks(second, close: $0) }) { change(second) })
            }
        }

        @Test func aDraftStaysOpenAndClosesAtItsEnd() async throws {
            let draft = DraftState()
            #expect(
                try await !closes({ DraftView(draft: draft, close: $0) }) {
                    draft.arrival = Arrival(invalid: true)
                }
            )
            let ended = DraftState()
            #expect(
                try await closes({ DraftView(draft: ended, close: $0) }) {
                    ended.arrival = Arrival(invalid: true)
                    try? await Task.sleep(for: .milliseconds(100))
                    ended.stays = false
                }
            )
        }

        @Test func theListOfExchangesClosesAfterTheLastOne() async throws {
            let (model, session) = await modelAndSession()
            #expect(
                try await closes({ tasks(model, close: $0) }) {
                    session.state.withLock { $0.tasks = [] }
                    await model.update(.list)
                }
            )
        }

        @Test func theDetailsCloseWhenTheContactLeaves() async throws {
            let (model, session) = await modelAndSession()
            #expect(
                try await closes({ details(model, close: $0) }) {
                    session.state.withLock { $0.contacts = [] }
                    await model.update(.list)
                }
            )
        }
    }

    @MainActor
    @Observable
    private final class PushedScreen {
        var isOpen = true
        var screen = AnyView(EmptyView())
    }

    private struct PushedView: View {
        @Bindable var stack: PushedScreen

        var body: some View {
            NavigationStack {
                Color.clear.navigationDestination(isPresented: $stack.isOpen) {
                    stack.screen
                }
            }
        }
    }

    @MainActor
    @Observable
    private final class DraftState {
        var arrival: Arrival?
        var stays = true
    }

    private struct DraftView: View {
        let draft: DraftState
        let close: () -> Void

        var body: some View {
            Color.clear.modifier(
                LeavesForFile(arrival: draft.arrival, stays: draft.stays, close: close)
            )
        }
    }
#endif
