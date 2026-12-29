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
///   new device, and a removal of the passcode deletes it (INVARIANTS.md,
///   invariant 12).
/// - With ``AccessPolicy/userPresence``, the `SecAccessControl` flag
///   `.userPresence`: each read of the data needs a biometric or the device
///   passcode. A change of the enrolled biometrics does not delete the item.
///   With ``AccessPolicy/unlockedDevice``, no flag: a read needs only an
///   unlocked device and shows no prompt. The vault rollback anchor uses it.
/// - Not synchronizable, so it does not go into iCloud Keychain.
///
/// On open, both the stored access control and the policy marker must match
/// the requested policy. The adapter writes nothing to a log.
public struct KeychainSecureStorage: SecureStorage {
    /// The Keychain service of the items of Pact.
    public static let defaultService = "dev.po4yka.pact.secure-storage"

    private static let slots = Dictionary(
        uniqueKeysWithValues: SecretItem.allCases.map { (account(of: $0), NSLock()) }
    )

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

    /// Runs `operation` under the lock of the slot of `item`. A deletion of the storage probe skips the prompt check, because Rust still removes its public probe value after an interrupted read.
    func withSlot<T>(
        _ item: SecretItem,
        deleting: Bool = false,
        _ operation: () throws(PactCoreError) -> T
    ) throws(PactCoreError) -> T {
        guard let lock = Self.slots[Self.account(of: item)] else { throw .internalFailure }
        lock.lock()
        defer { lock.unlock() }
        if !(deleting && item == .storageProbe) { try prompts.requireActive() }
        return try operation()
    }

    /// Checks the attributes without returning key data or allowing a prompt. iOS gives no attributes
    /// of an item with ``AccessPolicy/userPresence`` before the prompt, but the item exists.
    public func contains(_ item: SecretItem) throws(PactCoreError) -> Bool {
        try withSlot(item) { () throws(PactCoreError) in
            do throws(PactCoreError) {
                return try metadata(of: item) != nil
            } catch {
                guard error == .locked else { throw error }
                return true
            }
        }
    }

    /// Adds the Keychain item of `item`. No prompt shows. The call throws
    /// ``PactCoreError/unsupportedCapability`` if the device cannot evaluate
    /// device owner authentication, for example without a passcode.
    public func protect(
        _ item: SecretItem,
        policy: AccessPolicy,
        secret: Data
    ) throws(PactCoreError) -> ProtectionLevel {
        try withSlot(item) { () throws(PactCoreError) in
            let access = try Self.accessControl(for: policy)
            guard let count = item.byteCount else { throw .internalFailure }
            guard secret.count == count else { throw .malformedInput }
            try Self.requireDeviceOwnerAuthentication()
            var attributes = baseQuery(item)
            attributes[kSecAttrAccessControl] = access
            attributes[kSecAttrGeneric] = Self.marker(of: policy)
            attributes[kSecValueData] = secret
            let status = SecItemAdd(attributes as CFDictionary, nil)
            guard status == errSecSuccess else { throw Self.error(of: status) }
            return .keychain
        }
    }

    /// Checks the item without interaction before authorizing a read of that same item. iOS gives no
    /// attributes of an item with ``AccessPolicy/userPresence`` before the prompt. Then the same
    /// check runs on the item that the authorized read returns.
    public func open(_ item: SecretItem, policy: AccessPolicy) throws(PactCoreError) -> Data? {
        guard !Thread.isMainThread else { throw .internalFailure }
        return try withSlot(item) { () throws(PactCoreError) in
            let access = try Self.accessControl(for: policy)
            var reference: Data?
            do throws(PactCoreError) {
                guard let attributes = try metadata(of: item) else { return nil }
                reference = try Self.validate(attributes, policy: policy, access: access)
            } catch {
                guard error == .locked, policy == .userPresence else { throw error }
            }
            return try read(item, policy: policy, access: access, reference: reference)
        }
    }

    private func read(
        _ item: SecretItem,
        policy: AccessPolicy,
        access: SecAccessControl,
        reference: Data?
    ) throws(PactCoreError) -> Data {
        let context = LAContext()
        defer { context.invalidate() }
        context.touchIDAuthenticationAllowableReuseDuration = 0
        context.interactionNotAllowed = policy == .unlockedDevice
        context.localizedReason = promptReason
        let pending = KeychainPrompt(context: context)
        try prompts.register(pending)
        defer { prompts.remove(pending) }
        var query = readQuery(
            reference.map { [kSecValuePersistentRef: $0] } ?? baseQuery(item),
            context: context
        )
        query[kSecReturnData] = true
        var result: CFTypeRef?
        let status = unsafe SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess else { throw Self.error(of: status) }
        try prompts.requireActive()
        guard let attributes = result as? [CFString: Any] else { throw .storageFailure }
        return try copyValue(
            attributes,
            item: item,
            policy: policy,
            access: access,
            reference: reference
        )
    }

    func copyValue(
        _ attributes: [CFString: Any],
        item: SecretItem,
        policy: AccessPolicy,
        access: SecAccessControl,
        reference: Data?
    ) throws(PactCoreError) -> Data {
        guard let count = item.byteCount else { throw .internalFailure }
        guard attributes[kSecAttrService] as? String == service,
            attributes[kSecAttrAccount] as? String == Self.account(of: item),
            case let found = try Self.validate(attributes, policy: policy, access: access),
            reference == nil || found == reference,
            let data = attributes[kSecValueData] as? NSData, data.length == count
        else { throw .storageFailure }
        return unsafe Data(bytes: data.bytes, count: count)
    }

    /// Deletes the Keychain item of `item`. No prompt shows.
    public func delete(_ item: SecretItem) throws(PactCoreError) {
        try withSlot(item, deleting: true) { () throws(PactCoreError) in
            let status = SecItemDelete(baseQuery(item) as CFDictionary)
            guard status == errSecSuccess || status == errSecItemNotFound else {
                throw .storageFailure
            }
        }
    }

    private func metadata(of item: SecretItem) throws(PactCoreError) -> [CFString: Any]? {
        let context = LAContext()
        defer { context.invalidate() }
        context.interactionNotAllowed = true
        let query = readQuery(baseQuery(item), context: context)
        var result: CFTypeRef?
        let status = unsafe SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess else { throw Self.error(of: status) }
        guard let attributes = result as? [CFString: Any],
            attributes[kSecAttrGeneric] is Data
        else { throw .storageFailure }
        return attributes
    }

    private func readQuery(_ selector: [CFString: Any], context: LAContext) -> [CFString: Any] {
        var query = selector
        query[kSecUseDataProtectionKeychain] = true
        query[kSecReturnAttributes] = true
        query[kSecReturnPersistentRef] = true
        query[kSecMatchLimit] = kSecMatchLimitOne
        query[kSecUseAuthenticationContext] = context
        return query
    }

    static func accessControl(for policy: AccessPolicy) throws(PactCoreError) -> SecAccessControl {
        let flags = try accessFlags(for: policy)
        guard
            let access = SecAccessControlCreateWithFlags(
                nil,
                kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
                flags,
                nil
            )
        else { throw .storageFailure }
        return access
    }

    /// The share extension can write to the Keychain through the App Group, so
    /// an item of an App Group is not an item of Pact (ADR-056).
    ///
    /// `CFEqual` rejects the access control of a stored item with `.userPresence` on an iPhone,
    /// although its rules are the same. No public function reads the rules, so the check compares the
    /// descriptions, which contain each rule.
    static func validate(
        _ attributes: [CFString: Any],
        policy: AccessPolicy,
        access: SecAccessControl
    ) throws(PactCoreError) -> Data {
        guard (attributes[kSecAttrAccessGroup] as? String)?.hasPrefix("group.") != true,
            attributes[kSecAttrGeneric] as? Data == marker(of: policy),
            attributes[kSecAttrAccessible] as? String
                == kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly as String,
            attributes[kSecAttrSynchronizable] as? Bool == false,
            let actual = attributes[kSecAttrAccessControl],
            CFGetTypeID(actual as AnyObject) == SecAccessControlGetTypeID(),
            let rules = CFCopyDescription(actual as AnyObject) as String?,
            rules == CFCopyDescription(access) as String?,
            let reference = attributes[kSecValuePersistentRef] as? Data, !reference.isEmpty
        else { throw .storageFailure }
        return reference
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
