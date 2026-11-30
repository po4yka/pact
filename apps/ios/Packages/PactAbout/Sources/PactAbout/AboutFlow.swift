// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
public import SwiftUI

/// The About flow: a navigation stack with a typed path
/// (docs/PLATFORM-STACK.md §4.5).
///
/// The flow reads the Rust core from the environment. Without an injection,
/// the core is the fail-closed default, and each screen shows the
/// unsupported-capability error.
public struct AboutFlow: View {
    @Environment(\.pactCore) private var core
    @State private var router = AboutRouter()

    /// Creates the flow. It reads the Rust core from the environment.
    public init() {}

    /// The navigation stack of the flow.
    public var body: some View {
        @Bindable var router = router
        NavigationStack(path: $router.path) {
            AboutScreen(core: core) { profileID in
                router.open(.profile(profileID))
            }
            .navigationDestination(for: AboutRoute.self) { route in
                switch route {
                case .profile(let profileID):
                    ProfileScreen(profileID: profileID, core: core)
                }
            }
        }
    }
}
