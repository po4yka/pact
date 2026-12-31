// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CryptoKit
    import Dispatch
    import Foundation
    import LocalAuthentication
    import PactCoreFFI
    import PactPlatform
    import Security
    import Synchronization

    /// The signer of the trial path (ADR-038). The Keychain holds the wrapped
    /// handles for both signing purposes. On the device the
    /// approval keys are Secure Enclave keys that need the user
    /// (`kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly`, `.userPresence`).
    /// Each signature asks the system for one authorization.
    nonisolated final class DeviceTrialSigner: TrialManagementSigner, TrialDecisionSigner {
        private enum ApprovalKeys {
            case enclave(
                classic: SecureEnclave.P256.Signing.PrivateKey,
                quantum: SecureEnclave.MLDSA87.PrivateKey
            )
            var publicKeys: TrialKeys {
                switch self {
                case .enclave(let classic, let quantum):
                    TrialKeys(
                        classic: classic.publicKey.x963Representation,
                        quantum: quantum.publicKey.rawRepresentation
                    )
                }
            }
        }

        private struct State {
            var approval: ApprovalKeys?
            var management: ApprovalKeys?
            var decision: TrialDecisionContext?
            var prompt: PromptHandle?
            var retired = false
            var failure: ApprovalError?
        }

        private let state = Mutex(State())
        /// The optional biometric key of ADR-054. The user makes it in the settings.
        private let biometric: BiometricApprovalKey

        init(biometric: BiometricApprovalKey = BiometricApprovalKey()) {
            self.biometric = biometric
        }

        func biometricKeys() throws(TrialFailure) -> TrialKeys? {
            do throws(BiometricKeyError) {
                switch try biometric.state() {
                case .ready, .unconfirmed:
                    let keys = try biometric.publicKeys()
                    return TrialKeys(classic: keys.classic, quantum: keys.quantum)
                case .absent, .ended:
                    return nil
                }
            } catch {
                throw .unavailable
            }
        }

        func biometricKeyProblem() -> BiometricKeyProblem {
            do throws(BiometricKeyError) {
                return try biometric.state() == .ended ? .ended : .off
            } catch {
                let usable = unsafe LAContext().canEvaluatePolicy(
                    .deviceOwnerAuthenticationWithBiometrics,
                    error: nil
                )
                return usable ? .unknown : .blocked
            }
        }

        /// Settles an unconfirmed biometric key with one passed Face ID or Touch ID check, before a
        /// pairing offers it. A signature of a fixed text that is no Pact object tells whether the
        /// key still signs.
        func confirmBiometricKey(reason: String) throws(BiometricKeyError) {
            switch try biometric.state() {
            case .absent, .ready:
                return
            case .ended:
                throw .ended
            case .unconfirmed:
                let prompt = PromptHandle()
                state.withLock {
                    $0.retired = false
                    $0.prompt = prompt
                }
                defer { state.withLock { $0.prompt = nil } }
                _ = try biometric.signClassic(
                    Data("Pact biometric key check".utf8),
                    reason: reason,
                    context: prompt.context
                )
            }
        }

        func signBiometricClassic(_ message: Data, step: AuthorizationStep)
            throws(TrialFailure) -> Data
        {
            try performBiometric(step) { reason, context throws(BiometricKeyError) in
                try biometric.signClassic(message, reason: reason, context: context)
            }
        }

        func signBiometricQuantum(_ message: Data, step: AuthorizationStep)
            throws(TrialFailure) -> Data
        {
            try performBiometric(step) { reason, context throws(BiometricKeyError) in
                try biometric.signQuantum(message, reason: reason, context: context)
            }
        }

        /// The biometric key shows its own prompt, which has no passcode button.
        private func performBiometric(
            _ step: AuthorizationStep,
            _ sign: (String, LAContext) throws(BiometricKeyError) -> Data
        ) throws(TrialFailure) -> Data {
            let (context, reason) = try announce(step)
            do throws(BiometricKeyError) {
                return try sign(reason, context)
            } catch {
                let failure = ApprovalError(error)
                throw record(failure, as: failure == .cancelled ? .cancelled : .unavailable)
            }
        }

        func approvalKeys() throws(TrialFailure) -> TrialKeys {
            try keys().publicKeys
        }

        func managementKeys() throws(TrialFailure) -> TrialKeys {
            try keys(management: true).publicKeys
        }

        func signClassic(_ message: Data, step: AuthorizationStep) throws(TrialFailure) -> Data {
            try performClassic(message, step: step, management: false)
        }

        func managementClassic(_ message: Data, step: AuthorizationStep) throws(TrialFailure)
            -> Data
        {
            try performClassic(message, step: step, management: true)
        }

        private func performClassic(_ message: Data, step: AuthorizationStep, management: Bool)
            throws(TrialFailure) -> Data
        {
            let context = try authorize(step)
            do {
                switch try keys(management: management) {
                case .enclave(let classic, _):
                    let key = try SecureEnclave.P256.Signing.PrivateKey(
                        dataRepresentation: classic.dataRepresentation,
                        authenticationContext: context
                    )
                    return try key.signature(for: message).derRepresentation
                }
            } catch {
                throw record(.authorizationUnavailable, as: .unavailable)
            }
        }

        func signQuantum(_ message: Data, step: AuthorizationStep) throws(TrialFailure) -> Data {
            try performQuantum(message, step: step, management: false)
        }

        func managementQuantum(_ message: Data, step: AuthorizationStep) throws(TrialFailure)
            -> Data
        {
            try performQuantum(message, step: step, management: true)
        }

        private func performQuantum(_ message: Data, step: AuthorizationStep, management: Bool)
            throws(TrialFailure) -> Data
        {
            let context = try authorize(step)
            do {
                switch try keys(management: management) {
                case .enclave(_, let quantum):
                    let key = try SecureEnclave.MLDSA87.PrivateKey(
                        dataRepresentation: quantum.dataRepresentation,
                        authenticationContext: context
                    )
                    return try key.signature(for: message)
                }
            } catch {
                throw record(.authorizationUnavailable, as: .unavailable)
            }
        }

        func begin(_ decision: TrialDecisionContext) {
            state.withLock {
                $0.decision = decision
                $0.failure = nil
                $0.retired = false
            }
        }

        func finish() -> ApprovalError? {
            state.withLock {
                $0.decision = nil
                $0.prompt = nil
                return $0.failure
            }
        }

        /// Cancels the open prompt. Each later step of the same decision fails
        /// at once, also a first step that did not start yet; the `begin` of
        /// a new decision clears the mark.
        func retire() {
            let prompt = state.withLock {
                $0.retired = true
                return $0.prompt
            }
            prompt?.context.invalidate()
        }

        private struct Handles: Codable {
            let classic: Data
            let quantum: Data
        }

        private func keys(management: Bool = false) throws(TrialFailure) -> ApprovalKeys {
            if let cached = state.withLock({ management ? $0.management : $0.approval }) {
                return cached
            }
            guard SecureEnclave.isAvailable else { throw .unavailable }
            let item = DeviceItem(account: management ? "management-v1" : "approval-v1")
            do {
                let keys: ApprovalKeys
                if let saved = try item.read() {
                    let handles = try PropertyListDecoder().decode(Handles.self, from: saved)
                    keys = .enclave(
                        classic: try SecureEnclave.P256.Signing.PrivateKey(
                            dataRepresentation: handles.classic
                        ),
                        quantum: try SecureEnclave.MLDSA87.PrivateKey(
                            dataRepresentation: handles.quantum
                        )
                    )
                } else {
                    keys = try Self.create(item)
                }
                state.withLock {
                    if management { $0.management = keys } else { $0.approval = keys }
                }
                return keys
            } catch {
                throw .unavailable
            }
        }

        private static func create(_ item: DeviceItem) throws -> ApprovalKeys {
            var error: Unmanaged<CFError>?
            guard
                let access = unsafe SecAccessControlCreateWithFlags(
                    nil,
                    kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
                    [.privateKeyUsage, .userPresence],
                    &error
                )
            else { throw TrialFailure.unavailable }
            let classic = try SecureEnclave.P256.Signing.PrivateKey(accessControl: access)
            let quantum = try SecureEnclave.MLDSA87.PrivateKey(accessControl: access)
            let handles = Handles(
                classic: classic.dataRepresentation,
                quantum: quantum.dataRepresentation
            )
            try item.add(PropertyListEncoder().encode(handles))
            return .enclave(classic: classic, quantum: quantum)
        }

        /// Shows the step and gives the context and the reason of its prompt.
        private func announce(_ step: AuthorizationStep) throws(TrialFailure) -> (LAContext, String)
        {
            let prompt = PromptHandle()
            let decision: TrialDecisionContext? = state.withLock {
                guard !$0.retired else { return nil }
                $0.prompt = prompt
                return $0.decision
            }
            guard let decision else { throw record(.cancelled, as: .cancelled) }
            decision.steps.yield(step)
            let reason = decision.reasons[step.position] ?? decision.reasons[1] ?? ""
            return (prompt.context, reason)
        }

        /// Shows the step, then one system prompt. It blocks the worker
        /// thread of the core until the prompt ends.
        private func authorize(_ step: AuthorizationStep) throws(TrialFailure) -> LAContext {
            let (context, reason) = try announce(step)
            let outcome = PromptOutcome()
            let done = DispatchSemaphore(value: 0)
            context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason) {
                success,
                error in
                outcome.set(success: success, code: (error as? LAError)?.code)
                done.signal()
            }
            done.wait()
            switch outcome.value {
            case nil: throw record(.internalFailure, as: .unavailable)
            case (true, _)?: return context
            case (false, let code)?:
                let code = code ?? .authenticationFailed
                throw record(ApprovalError(code), as: TrialFailure(code))
            }
        }

        /// Keeps the exact failure for the decision; the core gets its own kind.
        private func record(_ failure: ApprovalError, as trial: TrialFailure) -> TrialFailure {
            state.withLock { if $0.failure == nil { $0.failure = failure } }
            return trial
        }
    }

    /// The context of one system prompt. `retire` invalidates it from
    /// another thread; `LAContext.invalidate` is safe from any thread.
    nonisolated final class PromptHandle: @unchecked Sendable {
        let context = LAContext()
    }

    /// The result of one system prompt, which its completion handler sets.
    nonisolated final class PromptOutcome: Sendable {
        private let storage = Mutex<(success: Bool, code: LAError.Code?)?>(nil)

        var value: (success: Bool, code: LAError.Code?)? { storage.withLock { $0 } }

        func set(success: Bool, code: LAError.Code?) {
            storage.withLock { $0 = (success, code) }
        }
    }

    nonisolated extension ApprovalError {
        init(_ code: LAError.Code) {
            switch code {
            case .userCancel, .appCancel, .systemCancel, .userFallback: self = .cancelled
            case .biometryLockout: self = .lockedOut
            case .authenticationFailed: self = .authenticationFailed
            case .passcodeNotSet, .biometryNotAvailable, .biometryNotEnrolled, .notInteractive,
                .invalidContext:
                self = .authorizationUnavailable
            default: self = .authenticationFailed
            }
        }
    }

    nonisolated extension ApprovalError {
        init(_ error: BiometricKeyError) {
            switch error {
            case .ended: self = .biometricKeyEnded
            case .cancelled: self = .cancelled
            case .lockedOut: self = .lockedOut
            case .notRecognized: self = .authenticationFailed
            case .unavailable: self = .authorizationUnavailable
            }
        }
    }

    nonisolated extension TrialFailure {
        init(_ code: LAError.Code) {
            self = ApprovalError(code) == .cancelled ? .cancelled : .unavailable
        }
    }
#endif
