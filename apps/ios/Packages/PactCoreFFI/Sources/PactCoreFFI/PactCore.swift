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

    /// Cancels pending probes when the application locks.
    func cancelStorageProbes()

    /// Checks that `storage` works with `policy`, and returns the protection
    /// level that it reports (docs/CRYPTOGRAPHY.md §4.2).
    ///
    /// The Rust core keeps a fixed value that is not secret under
    /// ``SecretItem/storageProbe``, opens it, compares it, and deletes it.
    /// Supply a separate storage session for each probe. Cancellation retires that session.
    /// With ``AccessPolicy/userPresence``, the probe can show a system prompt.
    func probeSecureStorage(
        _ storage: any SecureStorage,
        policy: AccessPolicy
    ) async throws(PactCoreError) -> ProtectionLevel
}

/// The fail-closed core.
///
/// Each call throws ``PactCoreError/unsupportedCapability``. It is the default
/// value of the environment key, so a missing injection rejects the operation
/// and does not use a weaker service (docs/PLATFORM-STACK.md §4.6).
public struct UnavailablePactCore: PactCore {
    /// Creates the fail-closed core.
    public init() {}

    /// This core cannot start a probe.
    public func cancelStorageProbes() {}

    /// Throws ``PactCoreError/unsupportedCapability``.
    public func coreInfo() async throws(PactCoreError) -> CoreInfo {
        throw .unsupportedCapability
    }

    /// Throws ``PactCoreError/unsupportedCapability``.
    public func probeSecureStorage(
        _ storage: any SecureStorage,
        policy: AccessPolicy
    ) async throws(PactCoreError) -> ProtectionLevel {
        throw .unsupportedCapability
    }
}
