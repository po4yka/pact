// SPDX-License-Identifier: MPL-2.0

import CryptoKit
import ExchangeBindings
import Foundation
import LocalAuthentication
import Security
import Synchronization

private nonisolated final class Prompt: NSObject {
    let context = LAContext()

    @objc func cancel(_ notification: Notification) {
        context.invalidate()
    }
}

nonisolated final class Signer: ExchangeNative {
    enum Mode { case ephemeral, startAdmission, resumeAdmission }

    private struct State {
        var closed = false
        var report: (@Sendable (String) -> Void)?
        var mode = Mode.ephemeral
        var handles: EnclaveHandles?
        var management: EnclaveHandles?
    }

    private let state = Mutex(State())
    private let start = ContinuousClock.now
    private let notices = NotificationCenter()
    private static let cancellation = Notification.Name("ExchangeRetired")

    func observe(_ handler: (@Sendable (String) -> Void)?) {
        state.withLock { $0.report = handler }
    }

    func report(_ value: String) {
        let handler = state.withLock { $0.closed ? nil : $0.report }
        handler?(value)
    }

    func configure(_ mode: Mode) throws {
        try state.withLock {
            guard !$0.closed, $0.handles == nil, $0.management == nil else {
                throw ExchangeError.Cancelled
            }
            $0.mode = mode
        }
    }

    func invalidate() {
        state.withLock {
            $0.closed = true
            $0.handles = nil
            $0.management = nil
        }
        notices.post(name: Self.cancellation, object: nil)
    }

    func withContext<T>(_ action: (LAContext) throws -> T) throws -> T {
        let prompt = Prompt()
        prompt.context.touchIDAuthenticationAllowableReuseDuration = 0
        prompt.context.localizedReason = String(localized: "Authorize a Pact test key operation.")
        notices.addObserver(
            prompt,
            selector: #selector(Prompt.cancel),
            name: Self.cancellation,
            object: nil
        )
        defer {
            notices.removeObserver(prompt)
            prompt.context.invalidate()
        }
        guard !state.withLock({ $0.closed }) else { throw ExchangeError.Cancelled }
        do {
            let result = try action(prompt.context)
            guard !state.withLock({ $0.closed }) else { throw ExchangeError.Cancelled }
            return result
        } catch {
            if state.withLock({ $0.closed }) { throw ExchangeError.Cancelled }
            if let failure = error as? ExchangeError { throw failure }
            if let failure = error as? LAError {
                switch failure.code {
                case .userCancel, .appCancel, .systemCancel: throw ExchangeError.Cancelled
                default: break
                }
            }
            throw ExchangeError.Unavailable
        }
    }

    func checkHardware() throws {
        #if targetEnvironment(simulator)
            throw ExchangeError.Unavailable
        #else
            guard SecureEnclave.isAvailable else { throw ExchangeError.Unavailable }
        #endif
    }

    func keys() throws -> PublicKeys { try publicKeys(management: false) }

    func managementKeys() throws -> PublicKeys { try publicKeys(management: true) }

    private func publicKeys(management: Bool) throws -> PublicKeys {
        try checkHardware()
        let current = state.withLock { $0 }
        guard !current.closed else { throw ExchangeError.Cancelled }
        let handles: EnclaveHandles
        if current.mode == .ephemeral {
            let generated = try generate()
            handles = generated.0
            try state.withLock {
                guard !$0.closed else { throw ExchangeError.Cancelled }
                if management {
                    guard $0.management == nil else { throw ExchangeError.Rejected }
                    $0.management = handles
                } else {
                    guard $0.handles == nil else { throw ExchangeError.Rejected }
                    $0.handles = handles
                }
            }
            return generated.1
        } else if let stored = management ? current.management : current.handles {
            handles = stored
        } else {
            let set: AdmissionKeys
            if current.mode == .startAdmission {
                set = try AdmissionKeys(approval: generate().0, management: generate().0)
                try set.save()
            } else {
                set = try withContext { try AdmissionKeys.restore(using: $0) }
            }
            try state.withLock {
                guard !$0.closed else { throw ExchangeError.Cancelled }
                $0.handles = set.approval
                $0.management = set.management
            }
            handles = management ? set.management : set.approval
        }
        return try withContext { context in
            let classic = try SecureEnclave.P256.Signing.PrivateKey(
                dataRepresentation: handles.classic,
                authenticationContext: context
            )
            let quantum = try SecureEnclave.MLDSA87.PrivateKey(
                dataRepresentation: handles.quantum,
                authenticationContext: context
            )
            return PublicKeys(
                classic: classic.publicKey.x963Representation,
                quantum: quantum.publicKey.rawRepresentation
            )
        }
    }

    private func generate() throws -> (EnclaveHandles, PublicKeys) {
        guard
            let acl = SecAccessControlCreateWithFlags(
                nil,
                kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
                [.privateKeyUsage, .userPresence],
                nil
            )
        else { throw ExchangeError.Unavailable }
        let classic = try withContext { context in
            guard unsafe context.canEvaluatePolicy(.deviceOwnerAuthentication, error: nil)
            else { throw ExchangeError.Unavailable }
            return try SecureEnclave.P256.Signing.PrivateKey(
                accessControl: acl,
                authenticationContext: context
            )
        }
        let quantum = try withContext {
            try SecureEnclave.MLDSA87.PrivateKey(accessControl: acl, authenticationContext: $0)
        }
        return (
            EnclaveHandles(
                classic: classic.dataRepresentation,
                quantum: quantum.dataRepresentation
            ),
            PublicKeys(
                classic: classic.publicKey.x963Representation,
                quantum: quantum.publicKey.rawRepresentation
            )
        )
    }

    private func authorizedHandles(_ message: Data, management: Bool) throws -> EnclaveHandles {
        guard (1...65_536).contains(message.count) else { throw ExchangeError.Rejected }
        guard let handles = state.withLock({ management ? $0.management : $0.handles }) else {
            throw ExchangeError.Cancelled
        }
        return handles
    }

    func signClassic(message: Data, progress: Authorization) throws -> Data {
        try signClassic(message, progress: progress, management: false)
    }

    func signManagementClassic(message: Data, progress: Authorization) throws -> Data {
        try signClassic(message, progress: progress, management: true)
    }

    private func signClassic(_ message: Data, progress: Authorization, management: Bool) throws
        -> Data
    {
        let handles = try authorizedHandles(message, management: management)
        return try withContext { context in
            let purpose =
                management
                ? String(localized: "Sign this test with the P-256 management key.")
                : String(localized: "Sign this Pact test with P-256.")
            context.localizedReason = authorization(progress, purpose: purpose)
            let key = try SecureEnclave.P256.Signing.PrivateKey(
                dataRepresentation: handles.classic,
                authenticationContext: context
            )
            return try key.signature(for: message).derRepresentation
        }
    }

    func signQuantum(message: Data, progress: Authorization) throws -> Data {
        try signQuantum(message, progress: progress, management: false)
    }

    func signManagementQuantum(message: Data, progress: Authorization) throws -> Data {
        try signQuantum(message, progress: progress, management: true)
    }

    private func signQuantum(_ message: Data, progress: Authorization, management: Bool) throws
        -> Data
    {
        let handles = try authorizedHandles(message, management: management)
        return try withContext { context in
            let purpose =
                management
                ? String(localized: "Sign this test with the ML-DSA-87 management key.")
                : String(localized: "Sign this Pact test with ML-DSA-87.")
            context.localizedReason = authorization(progress, purpose: purpose)
            let key = try SecureEnclave.MLDSA87.PrivateKey(
                dataRepresentation: handles.quantum,
                authenticationContext: context
            )
            return try key.signature(for: message)
        }
    }

    private func authorization(_ progress: Authorization, purpose: String) -> String {
        let text = String(
            localized:
                "Authorization \(Int(progress.position)) of \(Int(progress.total)) · \(purpose)",
            locale: .current.latinDigits
        )
        report(text)
        return text
    }

    func clock() throws -> ExchangeClock {
        guard !state.withLock({ $0.closed }) else { throw ExchangeError.Cancelled }
        let elapsed = start.duration(to: .now).components
        guard let utc = UInt64(exactly: floor(Date.now.timeIntervalSince1970 * 1000)) else {
            throw ExchangeError.Stale
        }
        let millis =
            UInt64(elapsed.seconds) * 1000 + UInt64(elapsed.attoseconds / 1_000_000_000_000_000)
        return ExchangeClock(elapsedMillis: millis, utcMillis: utc)
    }

    func enroll(challenge: Data) throws -> [Data] { [] }

    func confirm(prompt: String, extra: Data, progress: Authorization) throws -> Data {
        throw ExchangeError.Unavailable
    }

    func signConfirmation() throws -> Data {
        throw ExchangeError.Unavailable
    }
}
