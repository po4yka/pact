// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import Testing

@testable import PactVault

@Suite struct VaultResetTests {
    @Test func keysWithoutAVaultStayUntilTheConfirmedReset() async {
        let handle = DelayedVault(.orphaned)
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        await model.checkEntry()
        #expect(model.entry == .orphaned)
        #expect(model.welcome == nil)
        #expect(model.start(.create) == nil)
        #expect(await handle.resets == 0)
        await model.deleteOrphanedKeys()
        #expect(await handle.resets == 1)
        #expect(model.entry == .create)
        #expect(model.welcome == .meet)
    }

    @Test(arguments: [VaultEntry.create, .resume, .unlock])
    func aResetNeedsKeysWithoutAVault(entry: VaultEntry) async {
        let handle = DelayedVault(entry)
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        await model.deleteOrphanedKeys()
        await model.checkEntry()
        await model.deleteOrphanedKeys()
        #expect(await handle.resets == 0)
        #expect(model.entry == entry)
    }

    @Test func aFailedResetReportsTheErrorAndOffersNoReset() async {
        let handle = DelayedVault(.orphaned, resetFailure: .locked)
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        await model.checkEntry()
        await model.deleteOrphanedKeys()
        #expect(model.error == .locked)
        #expect(model.entry == nil)
        #expect(!model.checking)
    }
}
