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

        func checksOnly(_ contact: SavedContact) -> Bool {
            contact.remote != nil || restrictions(for: contact).contains { $0.applied == .checks }
        }
    }

    struct ContactTrustLabel: View {
        let contact: SavedContact
        let trust: ContactTrust

        var body: some View {
            if contact.remote == nil {
                if trust.introduced.contains(contact.id) {
                    StatusView(RequesterTrust.introduced.presentation)
                } else {
                    StatusView(RequesterTrust.verified.presentation)
                }
            }
            let records = trust.restrictions(for: contact)
            ForEach(records.indices, id: \.self) { index in
                let record = records[index]
                if record.localSecondary {
                    Text(requestsText("This policy applies to this phone."))
                }
                Text(record.assessment)
                if record.applied == .checks { Text(TrustEvent.Permission.checks.title) }
                if record.applied == .revoked { Text(requestsText("Device revoked")) }
            }
            if !records.isEmpty {
                Text(requestsText("Open Link devices → Trust history to review signed changes."))
                    .font(.footnote)
            }
        }
    }

    struct RecoveryGuide: View {
        var body: some View {
            DisclosureGroup {
                Text(
                    requestsText(
                        "Before loss, save an encrypted archive and a signed revocation separately. Keep the archive key in a third place."
                    )
                )
                Text(
                    requestsText(
                        "After loss, restore the archive before pairing. Scan the paper copy or use the saved revocation file. Ask each contact to block the lost phone."
                    )
                )
                Text(
                    requestsText(
                        "If you still have the primary phone, open Link devices → Trust history to revoke a linked phone. Share the update only with contacts who know both phones."
                    )
                )
                Text(requestsText("A restored phone has a new identity. Pair again in person."))
            } label: {
                Text(requestsText("Prepare for or recover from phone loss"))
            }
        }
    }
#endif
