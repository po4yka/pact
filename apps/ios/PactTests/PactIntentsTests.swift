// SPDX-License-Identifier: MPL-2.0

import AppIntents
import Testing

@testable import Pact

/// The system interfaces of Pact carry no request or contact data (docs/ARCHITECTURE.md §16.3).
@Suite struct PactIntentsTests {
    @Test func pactHasOnlyTheOpenAndLockShortcuts() {
        #expect(PactShortcuts.appShortcuts.count == 2)
    }

    @Test func theIntentsHaveNoParameters() {
        let children =
            Mirror(reflecting: OpenPactIntent()).children.map { $0.value }
            + Mirror(reflecting: LockVaultIntent()).children.map { $0.value }
        for value in children {
            #expect(!String(describing: type(of: value)).contains("IntentParameter"))
        }
    }

    @Test func onlyTheOpenIntentOpensPact() {
        #expect(OpenPactIntent.supportedModes == .foreground(.immediate))
        #expect(LockVaultIntent.supportedModes == .background)
    }

    @MainActor
    @Test func theLockIntentLocksTheSharedVaultAndOpensNothing() async throws {
        let appLock = VaultLocker.lock
        defer { VaultLocker.lock = appLock }
        var locks = 0
        VaultLocker.lock = { locks += 1 }
        _ = try await LockVaultIntent().perform()
        #expect(locks == 1)
    }
}
