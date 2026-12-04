// SPDX-License-Identifier: MPL-2.0

public import Foundation
internal import LocalAuthentication
public import PactCoreFFI
internal import Security

/// The secure storage of the Rust core on iOS: one generic password item of
/// the data protection Keychain for each ``SecretItem``
/// (docs/ARCHITECTURE.md §13.3).
///
/// Each item has these attributes:
///
/// - `kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly`: the item needs a set
///   passcode and an unlocked device. It does not go into a backup or to a
///   new device, and a removal of the passcode deletes it (AGENTS.md,
///   invariant 12).
/// - With ``AccessPolicy/userPresence``, the `SecAccessControl` flag
///   `.userPresence`: each read of the data needs a biometric or the device
///   passcode. A change of the enrolled biometrics does not delete the item.
///   With ``AccessPolicy/unlockedDevice``, no flag: a read needs only an
///   unlocked device and shows no prompt. The vault rollback anchor uses it.
/// - Not synchronizable, so it does not go into iCloud Keychain.
///
/// The policy is stored in `kSecAttrGeneric`. An open with a different policy
/// is a rejection. The adapter writes nothing to a log.
public struct KeychainSecureStorage: SecureStorage {
    /// The Keychain service of the items of Pact.
    public static let defaultService = "dev.po4yka.pact.secure-storage"

    private let service: String
    private let promptReason: String
    private let prompts = KeychainPrompts()

    /// Creates the adapter.
    ///
    /// - Parameters:
    ///   - service: The Keychain service of the items. Tests use their own.
    ///   - promptReason: The localized text of the system prompt that opens
    ///     an item.
    public init(service: String = Self.defaultService, promptReason: String) {
        self.service = service
        self.promptReason = promptReason
    }

    /// Stops this adapter from opening another key and invalidates any outstanding prompt.
    public func cancelAuthorization() {
        prompts.cancel()
    }

    /// Checks the attributes without returning key data or allowing a prompt.
    public func contains(_ item: SecretItem) throws(PactCoreError) -> Bool {
        try prompts.requireActive()
        return try storedPolicyMarker(of: item) != nil
    }

    /// Adds the Keychain item of `item`. No prompt shows. The call throws
    /// ``PactCoreError/unsupportedCapability`` if the device cannot evaluate
    /// device owner authentication, for example without a passcode.
    public func protect(
        _ item: SecretItem,
        policy: AccessPolicy,
        secret: Data
    ) throws(PactCoreError) -> ProtectionLevel {
        try prompts.requireActive()
        let flags = try Self.accessFlags(for: policy)
        guard let count = item.byteCount else { throw .internalFailure }
        guard secret.count == count else { throw .malformedInput }
        try Self.requireDeviceOwnerAuthentication()
        guard
            let access = SecAccessControlCreateWithFlags(
                nil,
                kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
                flags,
                nil
            )
        else {
            throw .storageFailure
        }
        var attributes = baseQuery(item)
        attributes[kSecAttrAccessControl] = access
        attributes[kSecAttrGeneric] = Self.marker(of: policy)
        attributes[kSecValueData] = secret
        let status = SecItemAdd(attributes as CFDictionary, nil)
        guard status == errSecSuccess else {
            throw Self.error(of: status)
        }
        return .keychain
    }

    /// Checks the stored policy without a prompt, then reads the data. With
    /// ``AccessPolicy/userPresence`` the read shows the system prompt for a
    /// biometric or the passcode; with ``AccessPolicy/unlockedDevice`` it
    /// shows no prompt.
    public func open(_ item: SecretItem, policy: AccessPolicy) throws(PactCoreError) -> Data? {
        // The read blocks until the user answers the prompt; on the main thread it would block
        // the UI that shows the prompt.
        try prompts.requireActive()
        guard !Thread.isMainThread else {
            throw .internalFailure
        }
        _ = try Self.accessFlags(for: policy)
        guard let storedPolicy = try storedPolicyMarker(of: item) else {
            return nil
        }
        guard storedPolicy == Self.marker(of: policy) else {
            throw .storageFailure
        }
        let context = LAContext()
        let pending = KeychainPrompt(context: context)
        try prompts.register(pending)
        defer { prompts.remove(pending) }
        context.localizedReason = promptReason
        var query = baseQuery(item)
        query[kSecReturnData] = true
        query[kSecMatchLimit] = kSecMatchLimitOne
        query[kSecUseAuthenticationContext] = context
        var result: CFTypeRef?
        let status = unsafe SecItemCopyMatching(query as CFDictionary, &result)
        switch status {
        case errSecSuccess:
            guard let count = item.byteCount else { throw .internalFailure }
            guard let data = result as? NSData, data.length == count else {
                throw .storageFailure
            }
            // Give the bridge an owned buffer that it can clear after the transfer.
            return unsafe Data(bytes: data.bytes, count: count)
        case errSecItemNotFound:
            return nil
        default:
            throw Self.error(of: status)
        }
    }

    /// Deletes the Keychain item of `item`. No prompt shows.
    public func delete(_ item: SecretItem) throws(PactCoreError) {
        try prompts.requireActive()
        let status = SecItemDelete(baseQuery(item) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else {
            throw .storageFailure
        }
    }

    /// Reads the policy marker of `item` without its data, so no prompt
    /// shows. Returns `nil` if the item does not exist.
    private func storedPolicyMarker(of item: SecretItem) throws(PactCoreError) -> Data? {
        let context = LAContext()
        context.interactionNotAllowed = true
        var query = baseQuery(item)
        query[kSecReturnAttributes] = true
        query[kSecMatchLimit] = kSecMatchLimitOne
        query[kSecUseAuthenticationContext] = context
        var result: CFTypeRef?
        let status = unsafe SecItemCopyMatching(query as CFDictionary, &result)
        switch status {
        case errSecSuccess:
            guard let attributes = result as? [CFString: Any],
                let marker = attributes[kSecAttrGeneric] as? Data
            else {
                throw .storageFailure
            }
            return marker
        case errSecItemNotFound:
            return nil
        default:
            throw Self.error(of: status)
        }
    }

    private func baseQuery(_ item: SecretItem) -> [CFString: Any] {
        [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: Self.account(of: item),
            kSecAttrSynchronizable: false,
            kSecUseDataProtectionKeychain: true,
        ]
    }

    static func account(of item: SecretItem) -> String {
        switch item {
        case .vaultDekA: "vault-dek"
        case .vaultDekB: "vault-dek-b"
        case .recipientSeedA: "recipient-seed-a"
        case .recipientSeedB: "recipient-seed-b"
        case .storageProbe: "storage-probe"
        case .vaultAnchorA: "vault-anchor-a"
        case .vaultAnchorB: "vault-anchor-b"
        }
    }

    static func marker(of policy: AccessPolicy) -> Data {
        switch policy {
        case .userPresence: Data("user-presence".utf8)
        case .currentBiometry: Data("current-biometry".utf8)
        case .unlockedDevice: Data("unlocked-device".utf8)
        }
    }

    /// The `SecAccessControl` flags of `policy`. ``AccessPolicy/currentBiometry``
    /// is not implemented and fails closed.
    static func accessFlags(
        for policy: AccessPolicy
    ) throws(PactCoreError) -> SecAccessControlCreateFlags {
        switch policy {
        case .userPresence: .userPresence
        case .unlockedDevice: []
        case .currentBiometry: throw .unsupportedCapability
        }
    }

    /// Rejects the operation if the device has no passcode, so no item is
    /// created that the device cannot protect.
    private static func requireDeviceOwnerAuthentication() throws(PactCoreError) {
        let context = LAContext()
        guard unsafe context.canEvaluatePolicy(.deviceOwnerAuthentication, error: nil) else {
            throw .unsupportedCapability
        }
    }

    static func error(of status: OSStatus) -> PactCoreError {
        switch status {
        case errSecUserCanceled, errSecAuthFailed: .cancelled
        case errSecInteractionNotAllowed: .locked
        default: .storageFailure
        }
    }
}
