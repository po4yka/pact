// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// The screen of a saved contact without an open request.
    @MainActor
    struct ContactScreenTests {
        private let contact = SavedContact(
            id: Data([1]),
            name: "Nino Beridze iPhone",
            fingerprint: "2ABB 36F1 76F5 4A93 9DFF 487D 7F9D 6AC1 "
                + "52DA A354 A0CA D884 8B69 6DCE 99EE 1186"
        )

        private func opened(
            _ permission: TrustEvent.Permission? = nil,
            contact other: SavedContact? = nil
        ) async throws -> (SavedInbox, InboxModel) {
            let contact = other ?? self.contact
            let session = FakeJournalSession(contacts: [contact], hasIdentity: true)
            session.state.withLock {
                if let permission {
                    $0.history = [
                        TrustHistory(
                            primaryID: "0000 0009",
                            primaryName: "Primary",
                            secondaryID: contact.fingerprint,
                            secondaryName: contact.name,
                            canManage: false,
                            revocationOnly: false,
                            localSecondary: false,
                            status: .current,
                            version: 2,
                            events: [TrustEvent(version: 2, permission: permission, packet: Data())]
                        )
                    ]
                }
            }
            let model = SavedInbox(session: session)
            await model.update(.list)
            session.state.withLock {
                $0.selected = ResumedContact(
                    contact: contact,
                    pending: false,
                    outgoing: nil,
                    review: nil,
                    reply: nil
                )
            }
            await model.update(.select(contact.id))
            return (model, try #require(model.inbox))
        }

        private func screen(_ model: SavedInbox, _ inbox: InboxModel) -> some View {
            InboxScreen(model: inbox, onEndSession: nil, directory: model, now: snapshotNow)
                .environment(\.nearbyScanner, PairingScanner { _ in EmptyView() })
        }

        private func labels(_ permission: TrustEvent.Permission? = nil) async throws -> [String] {
            let (model, inbox) = try await opened(permission)
            return try accessibilityLabels(of: screen(model, inbox), height: 1800)
        }

        @Test(arguments: SnapshotVariant.all)
        func theContactIsAboveItsActions(variant: SnapshotVariant) async throws {
            let (model, inbox) = try await opened()
            assertScreen(
                NavigationStack { screen(model, inbox) },
                variant,
                named: "contact-actions"
            )
        }

        @Test func eachActionIsInTheSectionOfItsPurpose() async throws {
            let shown = try await labels()
            let order = [
                "Nino Beridze iPhone", "Verified in person", "Send a contact check",
                "Other requests", "Send a 24-hour contact check", "Payment request",
                "Ask for approval", "Receive a request or an answer", "Paste from a message",
                "Open a .pact file", "Scan the request QR code", "Receive via Bluetooth",
            ]
            let places = order.map { shown.firstIndex(of: $0) ?? -1 }
            #expect(!places.contains(-1), "\(shown)")
            #expect(places == places.sorted(), "\(shown)")
            #expect(!shown.contains("No requests."), "\(shown)")
        }

        @Test func aContactForChecksOnlyHasNoOtherRequestType() async throws {
            let shown = try await labels(.checks)
            #expect(shown.contains("Send a 24-hour contact check"), "\(shown)")
            #expect(!shown.contains("Payment request"), "\(shown)")
            #expect(!shown.contains("Ask for approval"), "\(shown)")
            #expect(shown.contains("Open a .pact file"), "\(shown)")
        }

        @Test func theNewRequestTypesFollowWhatTheContactOpens() async throws {
            let rows = ["Ask to confirm a number or account", "Ask for a payment opinion"]
            var open = contact
            open.requestKinds = [.contactCheck, .detailsConfirmation, .paymentOpinion]
            var (model, inbox) = try await opened(contact: open)
            var shown = try accessibilityLabels(of: screen(model, inbox), height: 1800)
            for row in rows {
                #expect(shown.contains(row), "\(shown)")
            }

            var waiting = contact
            waiting.requestKinds = [.contactCheck]
            waiting.opensAt = snapshotNow.addingTimeInterval(3600)
            (model, inbox) = try await opened(contact: waiting)
            shown = try accessibilityLabels(of: screen(model, inbox), height: 1800)
            for row in rows {
                #expect(!shown.contains(row), "\(shown)")
            }
            #expect(shown.contains { $0.hasPrefix("Payment, number and account") }, "\(shown)")
        }

        @Test func aPausedContactHasNoAction() async throws {
            let shown = try await labels(.revoked)
            #expect(shown.contains { $0.hasPrefix("Requests with this contact are paused.") })
            for action in [
                "Send a contact check", "Other requests", "Receive a request or an answer",
                "Paste from a message", "Open a .pact file",
            ] {
                #expect(!shown.contains(action), "\(shown)")
            }
        }
    }
#endif
