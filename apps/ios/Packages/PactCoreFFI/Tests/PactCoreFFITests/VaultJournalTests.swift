// SPDX-License-Identifier: MPL-2.0

import PactCoreBindings
import Testing

@testable import PactCoreFFI

struct VaultJournalTests {
    @Test func committedStatesStayDistinct() {
        let phases: [JournalPhase] = [
            .awaitingReview, .awaitingReply, .approved, .declined, .cancelled, .expired,
            .invalidated,
        ]
        let allowed: [(JournalAccess, VaultContact.Access)] = [
            (.active, .active), (.suspended, .suspended), (.revoked, .revoked),
        ]
        for (source, expected) in allowed {
            let contact = JournalContact(
                label: "Local",
                access: source,
                trustHistory: [.active, source],
                operations: phases.map {
                    JournalOperation(
                        incoming: true,
                        deadline: 123,
                        phase: $0,
                        nextAction: .inspect,
                        bodiesRemoved: true
                    )
                }
            )
            let model = VaultContact(contact)
            #expect(model.label == "Local")
            #expect(model.access == expected)
            #expect(model.trustHistory == [.active, expected])
            #expect(model.operations.allSatisfy { $0.bodiesRemoved && $0.next == .inspect })
            #expect(model.operations.allSatisfy { $0.incoming && $0.deadline == 123 })
            #expect(
                model.operations.map(\.phase) == [
                    .awaitingReview, .awaitingReply, .approved, .declined, .cancelled, .expired,
                    .invalidated,
                ]
            )
        }
    }
}
