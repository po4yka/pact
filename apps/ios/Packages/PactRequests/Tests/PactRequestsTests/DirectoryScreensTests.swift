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

        private func manage(_ model: SavedInbox, close: @escaping () -> Void = {}) -> some View {
            ManagePanel(
                model: model,
                showRequests: nil,
                openDevices: {},
                openCircle: {},
                openArchive: {},
                close: close
            )
            .environment(\.nearbyScanner, PairingScanner { _ in EmptyView() })
        }

        private func newPhone() async -> SavedInbox {
            let model = SavedInbox(session: FakeJournalSession())
            await model.update(.list)
            return model
        }

        @Test(arguments: SnapshotVariant.all)
        func theToolsForDevicesAndRecovery(variant: SnapshotVariant) async {
            assertScreen(manage(await model()), variant, named: "manage-devices")
        }

        @Test(arguments: SnapshotVariant.all)
        func theToolsOnANewPhone(variant: SnapshotVariant) async {
            assertScreen(manage(await newPhone()), variant, named: "manage-new-phone")
        }

        @Test func aNewPhoneShowsOnlyTheToolsThatWorkBeforeThePairing() async throws {
            let tools = [
                "Link my devices", "Trust history", "Change receive key", "Introduce",
                "Trust circle",
            ]
            let archive = ["Create encrypted archive", "Recovered data"]
            let always = ["Scan emergency copy", "Notifications"]
            let every = tools + archive + ["Restore archive"] + always
            func shown(_ model: SavedInbox) throws -> [String] {
                let labels = try accessibilityLabels(of: manage(model), height: 1400)
                return every.filter { tool in labels.contains { $0.hasPrefix(tool) } }
            }
            #expect(try shown(await model()) == tools + archive + always)
            #expect(try shown(await newPhone()) == ["Restore archive"] + always)
            let blocked = SavedInbox(session: FakeJournalSession(hasIdentity: true))
            await blocked.update(.list)
            #expect(
                try shown(blocked) == ["Link my devices", "Trust history", "Trust circle"]
                    + archive + always
            )
        }

        @Test func aLockClosesTheShareSheet() async throws {
            let model = await model()
            let host = UIHostingController(
                rootView: SavedRequestsHost(
                    model: model,
                    scanner: PairingScanner { _ in EmptyView() },
                    openSettings: {},
                    showRequests: {}
                )
            )
            let window = windowWithoutScene(frame: CGRect(x: 0, y: 0, width: 440, height: 900))
            window.rootViewController = host
            window.isHidden = false
            defer { window.isHidden = true }
            window.layoutIfNeeded()
            let presenter = SharePresenterSpy()
            let sheet = PresentedShareSheet(activityItems: ["file"], applicationActivities: nil)
            sheet.presenter = presenter
            SharePresenter.present(sheet, above: presenter)
            #expect(presenter.sheet === sheet)
            model.lock()
            for _ in 0..<40 where presenter.sheet != nil {
                try await Task.sleep(for: .milliseconds(50))
            }
            #expect(presenter.sheet == nil)
        }

        @Test func aLockEmptiesTheToolsForDevices() async throws {
            let model = await model()
            model.lock()
            #expect(
                try !accessibilityLabels(of: manage(model), height: 900)
                    .contains { $0.hasPrefix("Create encrypted archive") }
            )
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
                let third = await model()
                #expect(try await closes({ manage(third, close: $0) }) { change(third) })
                let fourth = await model()
                #expect(
                    try await closes({ RevocationCheck(model: fourth, close: $0) }) {
                        change(fourth)
                    }
                )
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

    /// A test window has no scene, so UIKit shows no sheet in it. This controller records the calls.
    private final class SharePresenterSpy: UIViewController {
        var sheet: UIViewController?

        override func present(
            _ controller: UIViewController,
            animated: Bool,
            completion: (() -> Void)? = nil
        ) {
            sheet = controller
        }

        override func dismiss(animated: Bool, completion: (() -> Void)? = nil) {
            sheet = nil
        }
    }

    private final class PresentedShareSheet: UIActivityViewController {
        var presenter: UIViewController?

        override var presentingViewController: UIViewController? { presenter }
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
