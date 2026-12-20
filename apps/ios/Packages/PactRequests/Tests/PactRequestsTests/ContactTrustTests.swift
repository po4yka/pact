// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    @testable import PactCoreFFI
    import Testing

    @testable import PactRequests

    struct ContactTrustTests {
        private func history(
            version: UInt64,
            revocationOnly: Bool = false,
            events: [TrustEvent] = []
        ) -> TrustHistory {
            TrustHistory(
                primaryID: "A",
                primaryName: "Primary",
                secondaryID: "B",
                secondaryName: "Linked",
                canManage: true,
                revocationOnly: revocationOnly,
                localSecondary: false,
                status: .current,
                version: version,
                events: events
            )
        }

        @Test func previewIncludesStoredUpdatesThatFillingTheGapWouldActivate() {
            let later = TrustEvent(version: 4, permission: .revoked, packet: Data([4]))
            let incoming = TrustEvent(version: 3, permission: .checks, packet: Data([3]))
            let preview = history(version: 4, events: [later, incoming])
            let queued = preview.queuedEvents(in: [history(version: 2, events: [later])])
            #expect(queued.map(\.permission) == [.revoked])
            #expect(preview.queuedEvents(in: [history(version: 4)]).isEmpty)
        }

        @Test func aReservedRevocationCannotBeUsedForAnOrdinaryPolicyChange() {
            let link = history(version: 65, revocationOnly: true)
            #expect(link.availableChanges == [.revoked])
        }

        @Test func changesThatSuspendARequestStayVisibleUntilResolved() {
            for status in [TrustHistory.Status.missing, .rollback, .conflict] {
                #expect(ContactTrust.suspended(status, permission: .full))
            }
            #expect(ContactTrust.suspended(.blocked, permission: .revoked))
            #expect(!ContactTrust.suspended(.blocked, permission: .linked))
            #expect(!ContactTrust.suspended(.current, permission: .checks))
            #expect(!ContactTrust.suspended(.current, permission: .full))
        }
    }
#endif
