// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import Foundation
import LocalAuthentication
import Security

/// CryptoKit wraps these key handles for the Secure Enclave on this device.
nonisolated struct EnclaveHandles: Codable, Sendable {
    let classic: Data
    let quantum: Data
}

nonisolated struct AdmissionKeys: Codable, Sendable {
    let approval: EnclaveHandles
    let management: EnclaveHandles

    private static let service = "dev.po4yka.pact.exchange.admission.handles"
    private static let account = "admission-signers-v1"
    private static let maximumSize = 256 * 1024

    private static var query: [CFString: Any] {
        [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: account,
            kSecAttrSynchronizable: false,
            kSecUseDataProtectionKeychain: true,
        ]
    }

    private static func access() throws -> SecAccessControl {
        guard
            let access = SecAccessControlCreateWithFlags(
                nil,
                kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
                .userPresence,
                nil
            )
        else { throw ExchangeError.Storage }
        return access
    }

    func save() throws {
        let encoder = PropertyListEncoder()
        encoder.outputFormat = .binary
        let bytes = try encoder.encode(self)
        guard bytes.count <= Self.maximumSize else { throw ExchangeError.Storage }
        var item = Self.query
        item[kSecAttrAccessControl] = try Self.access()
        item[kSecValueData] = bytes
        let status = SecItemAdd(item as CFDictionary, nil)
        if status == errSecDuplicateItem { throw ExchangeError.Stale }
        guard status == errSecSuccess else { throw Self.error(status) }
    }

    static func restore(using context: LAContext) throws -> Self {
        context.localizedReason = "Open the signing keys for this device admission."
        let probe = LAContext()
        probe.interactionNotAllowed = true
        defer { probe.invalidate() }
        var metadata = query
        metadata[kSecUseAuthenticationContext] = probe
        let reference = try checkedReference(in: lookup(metadata))

        let read: [CFString: Any] = [
            kSecValuePersistentRef: reference,
            kSecUseDataProtectionKeychain: true,
            kSecUseAuthenticationContext: context,
            kSecReturnData: true,
        ]
        let attributes = try lookup(read)
        guard try checkedReference(in: attributes) == reference,
            let data = attributes[kSecValueData] as? Data,
            (1...maximumSize).contains(data.count)
        else { throw ExchangeError.Storage }
        return try PropertyListDecoder().decode(Self.self, from: data)
    }

    private static func lookup(_ query: [CFString: Any]) throws -> [CFString: Any] {
        var item = query
        item[kSecReturnAttributes] = true
        item[kSecReturnPersistentRef] = true
        item[kSecMatchLimit] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = unsafe SecItemCopyMatching(item as CFDictionary, &result)
        guard status == errSecSuccess else { throw error(status) }
        guard let attributes = result as? [CFString: Any] else { throw ExchangeError.Storage }
        return attributes
    }

    static func checkedReference(in attributes: [CFString: Any]) throws -> Data {
        guard attributes[kSecAttrService] as? String == service,
            attributes[kSecAttrAccount] as? String == account,
            attributes[kSecAttrSynchronizable] as? Bool == false,
            attributes[kSecAttrAccessible] as? String
                == kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly as String,
            let acl = attributes[kSecAttrAccessControl],
            CFGetTypeID(acl as AnyObject) == SecAccessControlGetTypeID(),
            CFEqual(acl as AnyObject, try access()),
            let reference = attributes[kSecValuePersistentRef] as? Data, !reference.isEmpty
        else { throw ExchangeError.Storage }
        return reference
    }

    static func remove() throws {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw error(status) }
    }

    private static func error(_ status: OSStatus) -> ExchangeError {
        switch status {
        case errSecUserCanceled: .Cancelled
        case errSecInteractionNotAllowed, errSecNotAvailable, errSecAuthFailed: .Unavailable
        default: .Storage
        }
    }
}
