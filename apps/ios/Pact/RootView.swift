// SPDX-License-Identifier: MPL-2.0

import PactAbout
import PactVault
import SwiftUI

enum RootTab: Hashable {
    case about, vault

    mutating func select(_ next: Self, vault: VaultModel) {
        if self == .vault && next != self { vault.lock() }
        self = next
    }
}

/// The app stores no navigation path and no private view state between launches.
struct RootView: View {
    let vault: VaultModel
    @State private var tab = RootTab.about

    var body: some View {
        let selection = Binding(get: { tab }, set: { tab.select($0, vault: vault) })
        TabView(selection: selection) {
            Tab("About", systemImage: "info.circle", value: RootTab.about) { AboutFlow() }
            Tab("Vault", systemImage: "lock", value: RootTab.vault) {
                NavigationStack { VaultScreen(model: vault) }
            }
        }
    }
}
