// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

extension EnvironmentValues {
    /// The Rust core of the view hierarchy.
    ///
    /// The composition root of the application sets the real core. The
    /// default value is a value type that fails closed
    /// (docs/PLATFORM-STACK.md §4.6).
    @Entry public var pactCore: any PactCore = UnavailablePactCore()
}
