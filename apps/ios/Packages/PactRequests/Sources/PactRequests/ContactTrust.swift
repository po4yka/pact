// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    struct ContactTrust {
        let introduced: Set<Data>
        let history: [TrustHistory]

        static let empty = ContactTrust(introduced: [], history: [])

        static func read(_ session: any JournalSession) async throws -> ContactTrust {
            guard
                case .circle(let pins) = try await session.portable(
                    .circle,
                    deviceName: nil,
                    reason: ""
                ),
                case .trustHistory(let history) = try await session.portable(
                    .trustHistory,
                    deviceName: nil,
                    reason: ""
                )
            else { throw TrialFailure.rejected }
            return ContactTrust(
                introduced: Set(pins.filter(\.introduced).map(\.id)),
                history: history
            )
        }

        func restrictions(for contact: SavedContact) -> [TrustHistory] {
            history.filter { $0.localSecondary || $0.secondaryID == contact.fingerprint }
        }

        func paused(_ contact: SavedContact) -> Bool {
            restrictions(for: contact).contains { history in
                Self.suspended(history.status, permission: history.applied)
            }
        }

        static func suspended(_ status: TrustHistory.Status, permission: TrustEvent.Permission?)
            -> Bool
        {
            permission == .revoked || [.missing, .conflict, .rollback].contains(status)
        }

        /// True when this phone cannot propose a family action to the contact.
        func checksOnly(_ contact: SavedContact) -> Bool {
            contact.remote != nil || restrictions(for: contact).contains { $0.applied == .checks }
        }

        /// The access label. A remote contact after its wait has more than contact checks.
        func limited(_ contact: SavedContact) -> Bool {
            checksOnly(contact) && !contact.requestKinds.contains(.claimConfirmation)
        }
    }

    struct ContactTrustLabel: View {
        let contact: SavedContact
        let trust: ContactTrust
        var rotating = false
        /// Aligns the texts with the statuses where the label is not in a card.
        var textInset: CGFloat = 0

        var body: some View {
            let records = trust.restrictions(for: contact)
            if records.contains(where: { !$0.localSecondary && $0.applied == .revoked }) {
                StatusView(TrustStatePresentation.revoked.content)
            } else {
                if contact.remote == nil {
                    if trust.introduced.contains(contact.id) {
                        StatusView(RequesterTrust.introduced.presentation)
                    } else {
                        StatusView(RequesterTrust.verified.presentation)
                    }
                }
                if rotating || trust.paused(contact) {
                    StatusView(TrustStatePresentation.suspended.content)
                }
            }
            ForEach(records.indices, id: \.self) { index in
                let record = records[index]
                Group {
                    if record.localSecondary {
                        Text(requestsText("This policy applies to this phone."))
                    }
                    Text(record.assessment)
                    if record.applied == .checks { Text(TrustEvent.Permission.checks.title) }
                }
                .padding(.horizontal, textInset)
            }
        }
    }

#endif
