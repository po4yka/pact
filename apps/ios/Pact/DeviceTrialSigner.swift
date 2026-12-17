// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CryptoKit
    import Dispatch
    import Foundation
    import LocalAuthentication
    import PactCoreFFI
    import Security
    import Synchronization

    /// The signer of the trial path (ADR-038). The keys live in memory for
    /// the session only; nothing goes to disk. With the Secure Enclave, the
    /// approval keys are Secure Enclave keys that need the user
    /// (`kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly`, `.userPresence`).
    /// Each signature asks the system for one authorization.
    nonisolated final class DeviceTrialSigner: TrialSigner, TrialDecisionSigner {
        private enum ApprovalKeys {
            case enclave(
                classic: SecureEnclave.P256.Signing.PrivateKey,
                quantum: SecureEnclave.MLDSA87.PrivateKey
            )
            case software(classic: P256.Signing.PrivateKey, quantum: MLDSA87.PrivateKey)

            var publicKeys: TrialKeys {
                switch self {
                case .enclave(let classic, let quantum):
                    TrialKeys(
                        classic: classic.publicKey.x963Representation,
                        quantum: quantum.publicKey.rawRepresentation
                    )
                case .software(let classic, let quantum):
                    TrialKeys(
                        classic: classic.publicKey.x963Representation,
                        quantum: quantum.publicKey.rawRepresentation
                    )
                }
            }
        }

        private struct State {
            var approval: ApprovalKeys?
            var management: TrialKeys?
            var decision: TrialDecisionContext?
            var prompt: PromptHandle?
            var retired = false
            var failure: ApprovalError?
        }

        private let state = Mutex(State())

        func approvalKeys() throws(TrialFailure) -> TrialKeys {
            try keys().publicKeys
        }

        func managementKeys() throws(TrialFailure) -> TrialKeys {
            if let keys = state.withLock({ $0.management }) { return keys }
            do {
                let keys = TrialKeys(
                    classic: P256.Signing.PrivateKey().publicKey.x963Representation,
                    quantum: try MLDSA87.PrivateKey().publicKey.rawRepresentation
                )
                state.withLock { $0.management = keys }
                return keys
            } catch {
                throw .unavailable
            }
        }

        func signClassic(_ message: Data, step: AuthorizationStep) throws(TrialFailure) -> Data {
            let context = try authorize(step)
            do {
                switch try keys() {
                case .enclave(let classic, _):
                    let key = try SecureEnclave.P256.Signing.PrivateKey(
                        dataRepresentation: classic.dataRepresentation,
                        authenticationContext: context
                    )
                    return try key.signature(for: message).derRepresentation
                case .software(let classic, _):
                    return try classic.signature(for: message).derRepresentation
                }
            } catch {
                throw record(.authorizationUnavailable, as: .unavailable)
            }
        }

        func signQuantum(_ message: Data, step: AuthorizationStep) throws(TrialFailure) -> Data {
            let context = try authorize(step)
            do {
                switch try keys() {
                case .enclave(_, let quantum):
                    let key = try SecureEnclave.MLDSA87.PrivateKey(
                        dataRepresentation: quantum.dataRepresentation,
                        authenticationContext: context
                    )
                    return try key.signature(for: message)
                case .software(_, let quantum):
                    return try quantum.signature(for: message)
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

        private func keys() throws(TrialFailure) -> ApprovalKeys {
            if let keys = state.withLock({ $0.approval }) { return keys }
            let keys: ApprovalKeys
            do {
                if SecureEnclave.isAvailable {
                    var error: Unmanaged<CFError>?
                    guard
                        let access = unsafe SecAccessControlCreateWithFlags(
                            nil,
                            kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
                            [.privateKeyUsage, .userPresence],
                            &error
                        )
                    else { throw TrialFailure.unavailable }
                    keys = .enclave(
                        classic: try SecureEnclave.P256.Signing.PrivateKey(accessControl: access),
                        quantum: try SecureEnclave.MLDSA87.PrivateKey(accessControl: access)
                    )
                } else {
                    keys = .software(
                        classic: P256.Signing.PrivateKey(),
                        quantum: try MLDSA87.PrivateKey()
                    )
                }
            } catch {
                throw .unavailable
            }
            state.withLock { $0.approval = keys }
            return keys
        }

        /// Shows the step, then one system prompt. It blocks the worker
        /// thread of the core until the prompt ends.
        private func authorize(_ step: AuthorizationStep) throws(TrialFailure) -> LAContext {
            let prompt = PromptHandle()
            let context = prompt.context
            let decision: TrialDecisionContext? = state.withLock {
                guard !$0.retired else { return nil }
                $0.prompt = prompt
                return $0.decision
            }
            guard let decision else { throw record(.cancelled, as: .cancelled) }
            decision.steps.yield(step)
            let reason = decision.reasons[step.position] ?? decision.reasons[1] ?? ""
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

    nonisolated extension TrialFailure {
        init(_ code: LAError.Code) {
            self = ApprovalError(code) == .cancelled ? .cancelled : .unavailable
        }
    }
#endif
