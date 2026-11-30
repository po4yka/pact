// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI

/// The application. Its life cycle is scene-based (docs/PLATFORM-STACK.md
/// §4.1): each window is a scene of the `WindowGroup`.
@main
struct PactApp: App {
    private let composition = AppComposition.live

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(\.pactCore, composition.core)
        }
    }
}
