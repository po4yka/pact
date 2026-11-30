// SPDX-License-Identifier: MPL-2.0

import Observation
import PactCoreFFI

/// A destination of the About flow.
///
/// A route contains only opaque identifiers. The destination gets its data
/// from the Rust core (docs/PLATFORM-STACK.md §4.5).
public enum AboutRoute: Hashable, Sendable {
    case profile(ProfileID)
}

/// The owner of the navigation path of the About flow. A view changes the
/// path only through the router.
@Observable
public final class AboutRouter {
    public var path: [AboutRoute] = []

    public init() {}

    public func open(_ route: AboutRoute) {
        path.append(route)
    }
}
