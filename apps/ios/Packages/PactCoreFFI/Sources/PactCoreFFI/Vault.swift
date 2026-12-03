// SPDX-License-Identifier: MPL-2.0

/// A local vault action. The API accepts only inputs for the selected action.
public enum VaultAction: Sendable {
    case create
    case unlock
    case rotateDataKey
    case verifyRecipientSeed
    case setLabel(String)
}

/// The immutable values that Rust returns after it verifies the committed vault.
public struct VaultStatus: Equatable, Sendable {
    /// The generation of the current data encryption key.
    public let keyGeneration: UInt64
    /// The label stored in the encrypted vault.
    public let label: String

    /// Creates a verified view model or a sample for a test.
    public init(keyGeneration: UInt64, label: String) {
        self.keyGeneration = keyGeneration
        self.label = label
    }
}

/// One native handle to a Rust vault session.
public protocol PactVault: AnyObject, Sendable {
    /// Completes an action on a background executor. It can show a system prompt.
    func perform(_ action: VaultAction) async throws(PactCoreError) -> VaultStatus

    /// Invalidates this handle synchronously, including any operation waiting for a prompt.
    func lock() throws(PactCoreError)
}
