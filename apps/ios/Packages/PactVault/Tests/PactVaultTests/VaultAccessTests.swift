// SPDX-License-Identifier: MPL-2.0

import LocalAuthentication
@testable import PactCoreFFI
import SnapshotTesting
import SwiftUI
import Testing
import UIKit

@testable import PactVault

/// Rejects an entry check in a cancelled task, as the native call does.
private final class CancellableVault: PactVault {
    func entry() async throws(PactCoreError) -> VaultEntry {
        if Task.isCancelled { throw .cancelled }
        return .create
    }
    func reset() async throws(PactCoreError) { throw .unsupportedCapability }
    func perform(_ action: VaultAction) async throws(PactCoreError) -> VaultStatus {
        throw .unsupportedCapability
    }
    func prepareJournal() async throws(PactCoreError) -> VaultStatus {
        throw .unsupportedCapability
    }
    func lock() {}
}

@Suite struct VaultAccessTests {
    @Test func aCancelledViewTaskDoesNotFailTheEntryCheck() async {
        let model = VaultModel(cancelProbes: {}) { CancellableVault() }
        model.setScreenVisible(true)
        let check = Task { await model.checkEntry() }
        check.cancel()
        await check.value
        #expect(model.entry == .create)
        #expect(model.error == nil)
        #expect(!model.checking)
    }

    @Test(arguments: [VaultEntry.create, .resume, .unlock, .orphaned])
    func theNextActionAgreesWithItsSnapshot(entry: VaultEntry) {
        let screen = NavigationStack {
            VaultAccess(
                entry: entry,
                checking: false,
                failure: nil,
                readiness: VaultReadiness(
                    authentication: .passcode,
                    secureEnclaveAvailable: true
                ),
                perform: { _ in },
                retry: {}
            )
            .navigationTitle(Text(vaultText("Vault")))
        }
        verify(
            screen,
            name: String(describing: entry),
            dark: entry == .unlock,
            large: entry == .resume
        )
    }

    @Test func aMissingPasscodeNamesTheSettingsItem() {
        let screen = NavigationStack {
            VaultAccess(
                entry: .unlock,
                checking: false,
                failure: nil,
                readiness: VaultReadiness(
                    authentication: .needsPasscode,
                    secureEnclaveAvailable: true,
                    biometry: .faceID
                ),
                perform: { _ in },
                retry: {}
            )
            .navigationTitle(Text(vaultText("Vault")))
        }
        verify(screen, name: "light")
        verify(screen, name: "russian", dark: true, russian: true)
    }

    @Test(arguments: [PactCoreError.cancelled, .outcomeUnknown, .storageFailure])
    func anInterruptedActionShowsTheNextStep(failure: PactCoreError) {
        let screen = NavigationStack {
            VaultAccess(
                entry: nil,
                checking: false,
                failure: failure,
                readiness: VaultReadiness(authentication: .passcode, secureEnclaveAvailable: true),
                perform: { _ in },
                retry: {},
                signInCancelled: true
            )
            .navigationTitle(Text(vaultText("Vault")))
        }
        verify(screen, name: String(describing: failure), russian: failure != .storageFailure)
    }

    @Test func settingsShowThePendingChoiceAndLockAction() async throws {
        let handle = DelayedVault()
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        let open = try #require(model.start(.unlock))
        await handle.waitForRequest()
        await handle.finish(label: "Personal")
        await open.value
        model.selectName("Work")
        let screen = VaultScreen(model: model) { _ in Issue.record("Unexpected practice") }
            .environment(\.scenePhase, .active)
        verify(screen, name: "settings")
        verify(screen, name: "split", tablet: true, russian: true)
        verify(screen, name: "dynamic", large: true, russian: true)
        let status = try #require(model.status)
        let detail = NavigationStack {
            VaultDetail(model: model, status: status, panel: .incoming)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) { LockVaultButton(model: model) }
                }
        }
        .environment(\.scenePhase, .active)
        verify(detail, name: "incoming", dark: true, russian: true)
    }

    @Test func journalPreparationRequiresAnExplicitUpgrade() async throws {
        let handle = DelayedVault()
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        #expect(model.start(.prepareJournal) == nil)
        let open = try #require(model.start(.unlock))
        await handle.waitForRequest()
        await handle.finish()
        await open.value
        let status = try #require(model.status)
        let screen = NavigationStack {
            VaultDetail(model: model, status: status, panel: .journal)
        }.environment(\.scenePhase, .active)
        verify(screen, name: "prepare")
        verify(screen, name: "prepare-ru", dark: true, russian: true)
        let action = try #require(model.start(.prepareJournal))
        await handle.waitForRequest()
        #expect(model.start(.prepareJournal) == nil)
        await handle.finish(journal: [])
        await action.value
        #expect(model.status?.journal == [])
        #expect(model.start(.prepareJournal) == nil)
        model.lock()
        #expect(model.status == nil)
    }

    @Test func cleanupNeedsAnOpenJournalAndDropsLateResults() async throws {
        let handle = DelayedVault()
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        #expect(model.start(.cleanJournal) == nil)
        let open = try #require(model.start(.unlock))
        await handle.waitForRequest()
        let capacity = VaultCapacity(
            events: 940,
            eventLimit: 1024,
            reservedEvents: 10,
            bytes: 120000,
            byteLimit: 200000,
            reservedBytes: 1024,
            removableBytes: 500,
            retentionDays: 90,
            nearLimit: true
        )
        await handle.finish(journal: [], capacity: capacity)
        await open.value
        let status = try #require(model.status)
        let screen = NavigationStack {
            VaultDetail(model: model, status: status, panel: .journal)
        }.environment(\.scenePhase, .active)
        verify(screen, name: "capacity", russian: true)
        let action = try #require(model.start(.cleanJournal))
        await handle.waitForRequest()
        #expect(model.start(.cleanJournal) == nil)
        model.lock()
        await handle.finish(journal: [])
        await action.value
        #expect(model.status == nil)
        #expect(model.completed == nil)
    }

    private func verify<Screen: View>(
        _ screen: Screen,
        name: String,
        dark: Bool = false,
        large: Bool = false,
        tablet: Bool = false,
        russian: Bool = false,
        testName: String = #function
    ) {
        let traits = UITraitCollection { traits in
            traits.userInterfaceIdiom = tablet ? .pad : .phone
            traits.displayScale = tablet ? 2 : 3
            traits.horizontalSizeClass = tablet ? .regular : .compact
            traits.verticalSizeClass = .regular
            traits.userInterfaceStyle = dark ? .dark : .light
            traits.preferredContentSizeCategory = large ? .accessibilityLarge : .large
        }
        let device = ViewImageConfig(
            safeArea: UIEdgeInsets(
                top: tablet ? 24 : 62,
                left: 0,
                bottom: tablet ? 20 : 34,
                right: 0
            ),
            size: tablet ? CGSize(width: 1194, height: 834) : CGSize(width: 440, height: 956),
            traits: traits
        )
        assertSnapshot(
            of: screen.environment(\.locale, Locale(identifier: russian ? "ru" : "en")),
            as: .image(perceptualPrecision: 0.98, layout: .device(config: device), traits: traits),
            named: name,
            testName: testName
        )
    }
}
