// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// The status of a paused contact, the row that opens the reason, and the blocked devices.
    @MainActor
    struct ContactPauseTests {
        private let suspended = savedContact(1, "Trust iPhone")
        private let rotating = savedContact(2, "Key iPhone")
        private let ready = savedContact(3, "Ready iPhone")

        private func history(
            _ status: TrustHistory.Status = .missing,
            of contact: SavedContact? = nil,
            local: Bool = false,
            permission: TrustEvent.Permission? = nil
        ) -> TrustHistory {
            let linked = contact ?? suspended
            return
                TrustHistory(
                    primaryID: "0000 0009",
                    primaryName: "Primary",
                    secondaryID: linked.fingerprint,
                    secondaryName: linked.name,
                    canManage: false,
                    revocationOnly: false,
                    localSecondary: local,
                    status: status,
                    version: 2,
                    events: permission.map {
                        [TrustEvent(version: 2, permission: $0, packet: Data())]
                    } ?? []
                )
        }

        private func model(contacts: [SavedContact]? = nil) async -> SavedInbox {
            let session = FakeJournalSession(
                contacts: contacts ?? [suspended, rotating, ready],
                hasIdentity: true
            )
            session.state.withLock {
                $0.history = [history()]
                $0.tasks = [RecoveryTask(relationship: rotating.id, kind: .rotation)]
                $0.devices = [
                    device(4, "Lost phone", .allowed), device(5, "Old tablet", .linked),
                    device(6, "Work phone", .revoked), device(7, "First phone", .retired),
                    device(3, "Ready iPhone", .allowed, blocked: false),
                ]
            }
            let model = SavedInbox(session: session)
            await model.update(.list)
            return model
        }

        private func device(
            _ id: UInt8,
            _ name: String,
            _ removal: SavedDevice.Removal,
            blocked: Bool = true
        )
            -> SavedDevice
        {
            SavedDevice(
                id: Data([id]),
                name: name,
                fingerprint: "0000 000\(id)",
                blocked: blocked,
                removal: removal
            )
        }

        @Test func eachPauseOpensItsOwnReason() async throws {
            let model = await model()
            let snapshot = try #require(model.snapshot)
            func pause(_ contact: SavedContact, _ trust: ContactTrust) -> DirectoryRoute? {
                DirectoryRoute.pause(of: contact, trust: trust, snapshot: snapshot)
            }
            #expect(pause(suspended, model.trust) == .trust)
            #expect(pause(rotating, model.trust) == .keyChange(rotating.id))
            #expect(pause(ready, model.trust) == nil)
            let consistent = ContactTrust(introduced: [], history: [history(.current)])
            #expect(pause(suspended, consistent) == nil)
            let revoked = ContactTrust(
                introduced: [],
                history: [history(.current, permission: .revoked)]
            )
            #expect(pause(suspended, revoked) == .trust)
            #expect(pause(ready, revoked) == nil)
            let local = ContactTrust(introduced: [], history: [history(local: true)])
            #expect(pause(ready, local) == .trust)
        }

        @Test func theTrustHistoryComesBeforeAKeyChange() async throws {
            let snapshot = try #require(await model().snapshot)
            let both = ContactTrust(
                introduced: [],
                history: [history(.conflict, of: rotating)]
            )
            #expect(DirectoryRoute.pause(of: rotating, trust: both, snapshot: snapshot) == .trust)
        }

        @Test func eachRouteOpensItsScreen() async throws {
            let model = await model()
            let screens: [(DirectoryRoute, String)] = [
                (.trust, "Trust history and permissions"),
                (.keyChange(rotating.id), "Change receive key"),
                (.blocked, "Blocked devices"),
            ]
            for (route, title) in screens {
                let root = NavigationStack {
                    Color.clear.modifier(DirectoryRoutes(model: model, route: .constant(route)))
                }
                let host = UIHostingController(
                    rootView: root.environment(\.locale, Locale(identifier: "en"))
                )
                let window = windowWithoutScene(frame: CGRect(x: 0, y: 0, width: 440, height: 900))
                window.rootViewController = host
                window.isHidden = false
                defer { window.isHidden = true }
                window.layoutIfNeeded()
                for _ in 0..<50 where titles(in: host).last != title {
                    try await Task.sleep(for: .milliseconds(20))
                }
                #expect(titles(in: host).last == title)
            }
        }

        private func titles(in controller: UIViewController) -> [String] {
            let stack = controller as? UINavigationController
            return (stack?.viewControllers ?? []).compactMap(\.navigationItem.title)
                + controller.children.flatMap(titles(in:))
        }

        @Test func aFailedRemovalIsVisibleOnTheListOfBlockedDevices() async throws {
            let session = FakeJournalSession()
            session.state.withLock { $0.unlockFailure = .lockedOut }
            let failed = SavedInbox(session: session)
            await failed.update(.list)
            let failure = try #require(failed.failure)
            let snapshot = try #require(await model().snapshot)
            let labels = try accessibilityLabels(
                of: BlockedDevices(model: failed, snapshot: snapshot)
            )
            #expect(labels.contains(String(localized: failure)))
        }

        @Test(arguments: SnapshotVariant.all)
        func theRowsOfThePausedContacts(variant: SnapshotVariant) async throws {
            let model = await model()
            let snapshot = try #require(model.snapshot)
            let screen = List {
                ForEach(snapshot.contacts) { contact in
                    Section {
                        ContactTrustLabel(
                            contact: contact,
                            trust: model.trust,
                            rotating: snapshot.rotating(contact)
                        )
                        if let reason = DirectoryRoute.pause(
                            of: contact,
                            trust: model.trust,
                            snapshot: snapshot
                        ) {
                            PauseReason(contact: contact, reason: reason) {}
                        }
                    }
                }
            }
            .tint(Color(uiColor: .label))
            assertScreen(screen, variant, named: "paused-rows")
        }

        @Test(arguments: SnapshotVariant.all)
        func theBlockedDevices(variant: SnapshotVariant) async throws {
            let model = await model()
            let snapshot = try #require(model.snapshot)
            assertScreen(
                BlockedDevices(model: model, snapshot: snapshot),
                variant,
                named: "blocked-devices"
            )
        }

        @Test func theDirectoryShowsTheReasonOfEachPause() async {
            assertScreen(directory(await model()), .light, named: "paused-directory")
            let others = await model(contacts: [rotating, ready])
            assertScreen(directory(others), .light, named: "key-change-directory")
        }

        @Test func theDirectoryShowsTheNumberOfBlockedDevices() async {
            let model = await model(contacts: [])
            assertScreen(directory(model), .light, named: "blocked-row")
        }

        /// The image has no navigation bar: iOS 27.0 draws its glyphs in a different color.
        private func directory(_ model: SavedInbox) -> some View {
            SavedRequestsHost(
                model: model,
                scanner: PairingScanner { _ in EmptyView() },
                openSettings: {},
                showRequests: {}
            )
            .overlay(alignment: .top) {
                Color(uiColor: .systemGroupedBackground)
                    .frame(height: 120)
                    .ignoresSafeArea()
            }
        }
    }
#endif
