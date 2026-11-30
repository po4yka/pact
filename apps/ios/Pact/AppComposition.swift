// SPDX-License-Identifier: MPL-2.0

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
}
