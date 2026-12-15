// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SnapshotTesting
import SwiftUI
import Testing
import UIKit

@testable import PactVault

@Suite struct VaultAccessTests {
    @Test(arguments: [VaultEntry.create, .resume, .unlock])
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
            .navigationTitle("Vault")
        }
        verify(
            screen,
            name: String(describing: entry),
            dark: entry == .unlock,
            large: entry == .resume
        )
    }

    @Test func aStorageFailureShowsTheNextStep() {
        let screen = NavigationStack {
            VaultAccess(
                entry: nil,
                checking: false,
                failure: .storageFailure,
                readiness: VaultReadiness(authentication: .passcode, secureEnclaveAvailable: true),
                perform: { _ in },
                retry: {}
            )
            .navigationTitle("Vault")
        }
        verify(screen, name: "unavailable")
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
        let screen = NavigationStack {
            VaultScreen(model: model)
        }
        .environment(\.scenePhase, .active)
        verify(screen, name: "settings")
    }

    private func verify<Screen: View>(
        _ screen: Screen,
        name: String,
        dark: Bool = false,
        large: Bool = false,
        testName: String = #function
    ) {
        let traits = UITraitCollection { traits in
            traits.userInterfaceIdiom = .phone
            traits.displayScale = 3
            traits.horizontalSizeClass = .compact
            traits.verticalSizeClass = .regular
            traits.userInterfaceStyle = dark ? .dark : .light
            traits.preferredContentSizeCategory = large ? .accessibilityLarge : .large
        }
        let phone = ViewImageConfig(
            safeArea: UIEdgeInsets(top: 62, left: 0, bottom: 34, right: 0),
            size: CGSize(width: 440, height: 956),
            traits: traits
        )
        assertSnapshot(
            of: screen,
            as: .image(perceptualPrecision: 0.98, layout: .device(config: phone), traits: traits),
            named: name,
            testName: testName
        )
    }
}
