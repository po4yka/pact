// SPDX-License-Identifier: MPL-2.0

import PactAbout
import PactVault
import SwiftUI

/// The app stores no navigation path and no private view state between launches.
struct RootView: View {
    let vault: VaultModel

    var body: some View {
        TabView {
            Tab("About", systemImage: "info.circle") { AboutFlow() }
            Tab("Vault", systemImage: "lock") {
                NavigationStack { VaultScreen(model: vault) }
            }
        }
    }
}
