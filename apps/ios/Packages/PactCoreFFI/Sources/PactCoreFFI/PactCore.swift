// SPDX-License-Identifier: MPL-2.0

/// The Rust core of Pact, as the application sees it.
///
/// Each protocol and trust decision is in the Rust core. A view shows the
/// immutable values that this protocol returns (docs/ARCHITECTURE.md §4.2,
/// §15.5). Tests and previews use a fake of this protocol.
public protocol PactCore: Sendable {
    /// Returns the version of the core and the cryptographic profiles that it
    /// knows.
    func coreInfo() async throws(PactCoreError) -> CoreInfo
}

/// The fail-closed core.
///
/// Each call throws ``PactCoreError/unsupportedCapability``. It is the default
/// value of the environment key, so a missing injection rejects the operation
/// and does not use a weaker service (docs/PLATFORM-STACK.md §4.6).
public struct UnavailablePactCore: PactCore {
    /// Creates the fail-closed core.
    public init() {}

    /// Throws ``PactCoreError/unsupportedCapability``.
    public func coreInfo() async throws(PactCoreError) -> CoreInfo {
        throw .unsupportedCapability
    }
}
