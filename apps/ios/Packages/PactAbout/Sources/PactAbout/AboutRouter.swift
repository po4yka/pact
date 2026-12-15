// SPDX-License-Identifier: MPL-2.0

public import Observation
public import PactCoreFFI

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
    /// The current path of the flow. The first route is above the root screen.
    public var path: [AboutRoute] = []

    /// Creates a router with an empty path.
    public init() {}

    /// The split view and the compact stack use the same opaque selection.
    var selectedProfile: ProfileID? {
        if case .profile(let identifier) = path.last { return identifier }
        return nil
    }

    /// Replace the detail instead of building a stack of sibling profiles.
    func select(_ profile: ProfileID) {
        path = [.profile(profile)]
    }

    /// Shows the destination of `route` above the current screen.
    public func open(_ route: AboutRoute) {
        path.append(route)
    }
}
