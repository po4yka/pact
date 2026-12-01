// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI

/// The composition root (docs/PLATFORM-STACK.md §4.6).
///
/// It creates each service one time. The application gives the services to
/// the view hierarchy through the environment. Pact uses no DI library. Tests
/// and previews create their own composition with fakes.
struct AppComposition {
    /// The Rust core.
    let core: any PactCore

    /// The composition of the real application.
    static let live = AppComposition(core: RustPactCore())

    /// The composition for a launch with the process arguments `arguments`.
    ///
    /// A debug build uses the fake core of the UI tests when the arguments
    /// contain ``UITestFakeCore/launchArgument``. A release build does not
    /// compile the fake core, so it always uses the live composition
    /// (AGENTS.md, invariant 10).
    static func forLaunch(
        arguments: [String] = ProcessInfo.processInfo.arguments
    ) -> AppComposition {
        #if DEBUG
            if arguments.contains(UITestFakeCore.launchArgument) {
                return AppComposition(core: UITestFakeCore())
            }
        #endif
        return live
    }
}
