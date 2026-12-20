// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import Testing

    @testable import PactRequests

    struct ContactTrustTests {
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
