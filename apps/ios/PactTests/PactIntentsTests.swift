// SPDX-License-Identifier: MPL-2.0

import AppIntents
import PactCoreFFI
import PactVault
import Testing
import UIKit

@testable import Pact

/// The system interfaces of Pact carry no request or contact data (docs/ARCHITECTURE.md §16.3).
/// Two tests change the global ``VaultLocker/lock``, so the tests run one at a time.
@Suite(.serialized) struct PactIntentsTests {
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

    /// Each intent gives its description to the system. A description of a
    /// type other than `IntentDescription?` does not satisfy `AppIntent`, and the
    /// system then shows none.
    @Test func eachIntentGivesItsDescriptionToTheSystem() {
        #expect(systemDescription(of: OpenPactIntent.self) != nil)
        #expect(systemDescription(of: LockVaultIntent.self) != nil)
    }

    private func systemDescription<Intent: AppIntent>(of _: Intent.Type) -> IntentDescription? {
        Intent.description
    }

    @MainActor
    @Test func theLockIntentCallsTheLockHookAndOpensNothing() async throws {
        let appLock = VaultLocker.lock
        defer { VaultLocker.lock = appLock }
        var locks = 0
        VaultLocker.lock = { locks += 1 }
        _ = try await LockVaultIntent().perform()
        #expect(locks == 1)
    }

    #if DEBUG
        /// The launch path sets the lock hook. The lock intent then locks the
        /// vault that the scenes share, not a copy.
        @MainActor
        @Test func theLockHookOfTheLaunchLocksTheSharedVault() async throws {
            let appLock = VaultLocker.lock
            defer { VaultLocker.lock = appLock }
            let arguments = [
                "Pact", UITestFakeCore.launchArgument, "-PactUITestVault", "unlock",
            ]
            let composition = AppComposition.forLaunch(arguments: arguments)
            let delegate = PactAppDelegate(composition: composition)
            #expect(delegate.application(.shared, didFinishLaunchingWithOptions: nil))
            let vault = delegate.composition.vault
            vault.setScreenVisible(true)
            await vault.checkEntry()
            #expect(vault.entry == .unlock)

            _ = try await LockVaultIntent().perform()

            #expect(vault.entry == nil)
        }
    #endif
}
