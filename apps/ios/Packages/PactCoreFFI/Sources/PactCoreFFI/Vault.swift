// SPDX-License-Identifier: MPL-2.0

/// A local vault action. The API accepts only inputs for the selected action.
public enum VaultAction: Sendable {
    case create
    case unlock
    case rotateDataKey
    case rotateRecipientSeed
    case verifyRecipientSeed
    case setLabel(String)
}

/// The immutable values that Rust returns after it verifies the committed vault.
public struct VaultStatus: Equatable, Sendable {
    /// The generation of the current data encryption key.
    public let keyGeneration: UInt64
    /// The label stored in the encrypted vault.
    public let label: String

    /// The generation of the current X-Wing recipient key.
    public let recipientGeneration: UInt64
    /// The former generation retained at the last check. This value grants no use of the key.
    public let retiringGeneration: UInt64?

    /// Creates a verified view model or a sample for a test.
    public init(
        keyGeneration: UInt64,
        label: String,
        recipientGeneration: UInt64,
        retiringGeneration: UInt64?
    ) {
        self.recipientGeneration = recipientGeneration
        self.retiringGeneration = retiringGeneration
        self.keyGeneration = keyGeneration
        self.label = label
    }
}

/// A sample of elapsed time during a single device boot.
public struct VaultBootTime: Sendable {
    /// The identifier assigned by the operating system to this boot.
    public let bootID: String
    /// The number of whole milliseconds since boot, including sleep.
    public let elapsedMillis: UInt64

    /// Creates a sample from the local operating system clock.
    public init(bootID: String, elapsedMillis: UInt64) {
        self.bootID = bootID
        self.elapsedMillis = elapsedMillis
    }
}

/// An action that can be offered before authentication.
public enum VaultEntry: Sendable, Equatable {
    case create, resume, unlock
}

/// One native handle to a Rust vault session.
public protocol PactVault: AnyObject, Sendable {
    /// Checks file and slot metadata without a prompt.
    func entry() async throws(PactCoreError) -> VaultEntry

    /// Completes an action on a background executor. It can show a system prompt.
    func perform(_ action: VaultAction) async throws(PactCoreError) -> VaultStatus

    /// Invalidates this handle synchronously, including any operation waiting for a prompt.
    func lock() throws(PactCoreError)
}
