// SPDX-License-Identifier: MPL-2.0

internal import CryptoKit
internal import CryptoTokenKit
internal import Dispatch
public import Foundation
public import LocalAuthentication
internal import Security
internal import Synchronization

/// Whether the biometric key of this device can sign (ADR-054).
public enum BiometricKeyState: Sendable, Equatable {
    /// This device has no biometric key.
    case absent
    /// The biometric set is the set of the creation of the key.
    case ready
    /// The biometric set differs from the set of the creation. Usually the key ended, but a major
    /// update of the system can change the value without a change of the set. Only the next
    /// signature tells.
    case unconfirmed
    /// The key cannot sign again.
    case ended
}

/// Why the biometric key gave no result.
public enum BiometricKeyError: Error, Sendable, Equatable {
    /// The biometric set changed, and the key cannot sign again.
    case ended
    /// The user, the system or the caller cancelled the prompt.
    case cancelled
    /// The system locked the biometrics after too many attempts.
    case lockedOut
    /// The user did not pass the biometric check.
    case notRecognized
    /// The device cannot do this now.
    case unavailable
}

/// The public keys of the biometric key: the SEC1 point of its P-256 key (65 bytes) and its
/// ML-DSA-87 key (2592 bytes).
public struct BiometricPublicKeys: Sendable, Equatable {
    /// The SEC1 point of the P-256 key.
    public let classic: Data
    /// The encoded ML-DSA-87 key.
    public let quantum: Data
}

/// The optional biometric approval key of ADR-054: a P-256 key and an ML-DSA-87 key of the Secure
/// Enclave that only a biometric of the current set opens. No passcode opens them. The other keys
/// of Pact are not changed by this type.
///
/// One Keychain item holds the handles of the two keys and the state hash of the biometric set.
/// The item needs no authentication to read; a handle is of no use without the biometric check of
/// the Secure Enclave.
public struct BiometricApprovalKey: Sendable {
    /// The Keychain service of the item of Pact. Tests use their own.
    public static let defaultService = "dev.po4yka.pact.biometric-key"

    struct Record: Codable, Equatable {
        let classic: Data
        let quantum: Data
        var biometrics: Data
        var ended = false
    }

    /// One lock for each write of the item. No prompt shows while it is held.
    private static let lock = NSLock()

    private let service: String

    /// Creates the adapter.
    ///
    /// - Parameter service: The Keychain service of the item.
    public init(service: String = Self.defaultService) {
        self.service = service
    }

    /// Makes the key and returns its public keys. No prompt shows. A key that did not end stays,
    /// and the call returns it, so that no call breaks the key that contacts hold. To replace a key
    /// that can still work, call ``delete()`` first. A new key needs an enrolled biometric.
    public func create() throws(BiometricKeyError) -> BiometricPublicKeys {
        Self.lock.lock()
        defer { Self.lock.unlock() }
        let now = Self.biometry()
        if let record = try read(),
            try Self.state(of: record, hash: now.hash, failure: now.failure) != .ended
        {
            return try Self.publicKeys(of: record)
        }
        if now.failure == .biometryLockout { throw .lockedOut }
        guard SecureEnclave.isAvailable, now.failure == nil, let hash = now.hash else {
            throw .unavailable
        }
        let access = try Self.accessControl()
        let record: Record
        do {
            record = Record(
                classic: try SecureEnclave.P256.Signing.PrivateKey(accessControl: access)
                    .dataRepresentation,
                quantum: try SecureEnclave.MLDSA87.PrivateKey(accessControl: access)
                    .dataRepresentation,
                biometrics: hash
            )
        } catch {
            throw .unavailable
        }
        let keys = try Self.publicKeys(of: record)
        try remove()
        try add(record)
        return keys
    }

    /// Tells whether the key exists and can sign. It shows no prompt. A lockout of the biometrics
    /// does not end the key.
    public func state() throws(BiometricKeyError) -> BiometricKeyState {
        guard let record = try read() else { return .absent }
        let now = Self.biometry()
        return try Self.state(of: record, hash: now.hash, failure: now.failure)
    }

    /// The public keys of the key. They say nothing about its state: offer them only after
    /// ``state()`` returns ``BiometricKeyState/ready``.
    public func publicKeys() throws(BiometricKeyError) -> BiometricPublicKeys {
        guard let record = try read() else { throw .unavailable }
        return try Self.publicKeys(of: record)
    }

    /// Signs `message` with the P-256 key after one biometric prompt. The call blocks its thread,
    /// which must not be the main thread.
    ///
    /// - Parameters:
    ///   - message: The bytes to sign.
    ///   - reason: The localized text of the prompt.
    ///   - context: A new context for this one signature. The caller invalidates it to cancel.
    /// - Returns: The DER signature.
    /// - Throws: ``BiometricKeyError``.
    public func signClassic(
        _ message: Data,
        reason: String,
        context: LAContext
    ) throws(BiometricKeyError) -> Data {
        try sign(reason: reason, context: context) { record in
            try SecureEnclave.P256.Signing.PrivateKey(
                dataRepresentation: record.classic,
                authenticationContext: context
            ).signature(for: message).derRepresentation
        }
    }

    /// Signs `message` with the ML-DSA-87 key after one biometric prompt, as ``signClassic``.
    public func signQuantum(
        _ message: Data,
        reason: String,
        context: LAContext
    ) throws(BiometricKeyError) -> Data {
        try sign(reason: reason, context: context) { record in
            try SecureEnclave.MLDSA87.PrivateKey(
                dataRepresentation: record.quantum,
                authenticationContext: context
            ).signature(for: message)
        }
    }

    /// Deletes the key. It is safe without a key, and no prompt shows.
    public func delete() throws(BiometricKeyError) {
        Self.lock.lock()
        defer { Self.lock.unlock() }
        try remove()
    }

    static func state(
        of record: Record,
        hash: Data?,
        failure: LAError.Code?
    ) throws(BiometricKeyError) -> BiometricKeyState {
        if record.ended || failure == .biometryNotEnrolled { return .ended }
        if let failure, failure != .biometryLockout { throw .unavailable }
        return hash == record.biometrics ? .ready : .unconfirmed
    }

    /// The reason of a signature that failed after the person passed the biometric check. Check 1
    /// of ADR-054 saw a key that ended fail with the error `CryptoTokenKit` -3, and the SDK also
    /// has an error for an invalidated device key. The key is reported as ended only with one of
    /// them and a changed biometric set, so that neither alone costs the person a good key.
    static func failure(of error: any Error, setChanged: Bool) -> BiometricKeyError {
        if let error = error as? LAError { return Self.error(of: error.code) }
        let details = error as NSError
        guard setChanged, details.domain == TKErrorDomain else { return .unavailable }
        if details.code == TKError.Code.corruptedData.rawValue { return .ended }
        if #available(iOS 27.0, *), details.code == TKError.Code.invalidatedDeviceKey.rawValue {
            return .ended
        }
        return .unavailable
    }

    static func error(of code: LAError.Code) -> BiometricKeyError {
        switch code {
        case .userCancel, .appCancel, .systemCancel, .userFallback, .invalidContext: .cancelled
        case .biometryLockout: .lockedOut
        case .biometryNotEnrolled: .ended
        case .authenticationFailed: .notRecognized
        default: .unavailable
        }
    }

    static func accessControl() throws(BiometricKeyError) -> SecAccessControl {
        guard
            let access = SecAccessControlCreateWithFlags(
                nil,
                kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
                [.privateKeyUsage, .biometryCurrentSet],
                nil
            )
        else { throw .unavailable }
        return access
    }

    private func sign(
        reason: String,
        context: LAContext,
        _ signature: (Record) throws -> Data
    ) throws(BiometricKeyError) -> Data {
        guard !Thread.isMainThread, var record = try read() else { throw .unavailable }
        if record.ended { throw .ended }
        let now = Self.biometry()
        if let failure = now.failure { throw Self.error(of: failure) }
        context.localizedFallbackTitle = ""
        context.touchIDAuthenticationAllowableReuseDuration = 0
        try Self.authorize(context, reason: reason)
        let changed = now.hash != record.biometrics
        do {
            let result = try signature(record)
            if changed, let hash = now.hash {
                record.biometrics = hash
                keep(record)
            }
            return result
        } catch {
            let failure = Self.failure(of: error, setChanged: changed)
            if failure == .ended {
                record.ended = true
                keep(record)
            }
            throw failure
        }
    }

    private static func authorize(
        _ context: LAContext,
        reason: String
    ) throws(BiometricKeyError) {
        let access = try accessControl()
        let outcome = BiometricOutcome()
        let done = DispatchSemaphore(value: 0)
        context.evaluateAccessControl(access, operation: .useKeySign, localizedReason: reason) {
            success,
            error in
            outcome.set(success ? nil : (error as? LAError)?.code ?? .authenticationFailed)
            done.signal()
        }
        done.wait()
        if let code = outcome.failure { throw error(of: code) }
    }

    private static func biometry() -> (hash: Data?, failure: LAError.Code?) {
        let context = LAContext()
        defer { context.invalidate() }
        var error: NSError?
        let usable = unsafe context.canEvaluatePolicy(
            .deviceOwnerAuthenticationWithBiometrics,
            error: &error
        )
        let failure =
            usable
            ? nil : error.flatMap { LAError.Code(rawValue: $0.code) } ?? .biometryNotAvailable
        return (context.domainState.biometry.stateHash, failure)
    }

    private static func publicKeys(
        of record: Record
    ) throws(BiometricKeyError) -> BiometricPublicKeys {
        do {
            return BiometricPublicKeys(
                classic: try SecureEnclave.P256.Signing.PrivateKey(
                    dataRepresentation: record.classic
                ).publicKey.x963Representation,
                quantum: try SecureEnclave.MLDSA87.PrivateKey(
                    dataRepresentation: record.quantum
                ).publicKey.rawRepresentation
            )
        } catch {
            throw .unavailable
        }
    }

    private var query: [CFString: Any] {
        [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: "approval",
            kSecAttrSynchronizable: false,
            kSecUseDataProtectionKeychain: true,
        ]
    }

    /// Refuses an item of an App Group, because the share extension can write one (ADR-056).
    func read() throws(BiometricKeyError) -> Record? {
        var item = query
        item[kSecReturnAttributes] = true
        item[kSecReturnData] = true
        item[kSecMatchLimit] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = unsafe SecItemCopyMatching(item as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let attributes = result as? [CFString: Any],
            (attributes[kSecAttrAccessGroup] as? String)?.hasPrefix("group.") != true,
            let data = attributes[kSecValueData] as? Data,
            let record = try? PropertyListDecoder().decode(Record.self, from: data)
        else { throw .unavailable }
        return record
    }

    private func remove() throws(BiometricKeyError) {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw .unavailable }
    }

    /// Writes `record` over the item of the same key only, because another call can replace the key
    /// during a prompt.
    func keep(_ record: Record) {
        Self.lock.lock()
        defer { Self.lock.unlock() }
        guard let current = try? read(), current.classic == record.classic,
            current.quantum == record.quantum
        else { return }
        try? update(record)
    }

    func add(_ record: Record) throws(BiometricKeyError) {
        var item = query
        item[kSecAttrAccessible] = kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly
        item[kSecValueData] = try Self.encoded(record)
        guard SecItemAdd(item as CFDictionary, nil) == errSecSuccess else { throw .unavailable }
    }

    private func update(_ record: Record) throws(BiometricKeyError) {
        let attributes = [kSecValueData: try Self.encoded(record)]
        guard SecItemUpdate(query as CFDictionary, attributes as CFDictionary) == errSecSuccess
        else { throw .unavailable }
    }

    private static func encoded(_ record: Record) throws(BiometricKeyError) -> Data {
        do {
            return try PropertyListEncoder().encode(record)
        } catch {
            throw .unavailable
        }
    }
}

/// The result of one biometric prompt, which its completion handler sets.
private final class BiometricOutcome: Sendable {
    private let storage = Mutex<LAError.Code?>(nil)

    var failure: LAError.Code? { storage.withLock { $0 } }

    func set(_ code: LAError.Code?) {
        storage.withLock { $0 = code }
    }
}
