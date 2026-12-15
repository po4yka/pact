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
        let traits = UITraitCollection { traits in
            traits.userInterfaceIdiom = .phone
            traits.displayScale = 3
            traits.horizontalSizeClass = .compact
            traits.verticalSizeClass = .regular
            traits.userInterfaceStyle = entry == .unlock ? .dark : .light
            traits.preferredContentSizeCategory = entry == .resume ? .accessibilityLarge : .large
        }
        let phone = ViewImageConfig(
            safeArea: UIEdgeInsets(top: 62, left: 0, bottom: 34, right: 0),
            size: CGSize(width: 440, height: 956),
            traits: traits
        )
        assertSnapshot(
            of: screen,
            as: .image(perceptualPrecision: 0.98, layout: .device(config: phone), traits: traits),
            named: String(describing: entry)
        )
    }
}
