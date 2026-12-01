// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// The application. Its life cycle is scene-based (docs/PLATFORM-STACK.md
/// §4.1): each window is a scene of the `WindowGroup`.
@main
struct PactApp: App {
    private let composition = AppComposition.forLaunch()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(\.pactCore, composition.core)
                // Each screen of Pact shows sensitive data, so the cover is on
                // the root of the scene (docs/ARCHITECTURE.md §13.8).
                .privacyCover()
        }
    }
}
