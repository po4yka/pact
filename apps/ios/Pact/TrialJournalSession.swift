// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import LocalAuthentication
    import PactCoreFFI
    import PactRequests
    import Synchronization

    nonisolated extension TrialRequestSession: JournalSession {
        func unlock(reason: String) async throws {
            guard let journal, let management = signer as? any TrialManagementSigner else {
                throw TrialFailure.unavailable
            }
            let prompt = PromptHandle()
            authorization.withLock { $0 = prompt }
            defer {
                authorization.withLock { current in
                    if current === prompt { current = nil }
                }
                prompt.context.invalidate()
            }
            do {
                guard
                    try await prompt.context.evaluatePolicy(
                        .deviceOwnerAuthentication,
                        localizedReason: reason
                    )
                else { throw ApprovalError.cancelled }
            } catch let failure as LAError {
                throw ApprovalError(failure.code)
            }
            let made = try await TrialEngines.persistent(
                signer: management,
                journal: journal,
                authorizationPrompts: Self.authorizationPrompts
            )
            let installed = authorization.withLock { current in
                guard current === prompt else { return false }
                return engine.withLock { value in
                    guard value == nil else { return false }
                    value = made
                    return true
                }
            }
            if !installed {
                made.lock()
                throw TrialFailure.cancelled
            }
        }

        func perform(_ action: JournalAction, reason: String) async throws -> JournalSnapshot {
            guard let saved = engine.withLock({ $0 as? any SavedTrialEngine }) else {
                throw ApprovalError.cancelled
            }
            guard case .createRevocation = action else {
                do throws(TrialFailure) {
                    return try await saved.perform(action)
                } catch {
                    throw ApprovalError(error)
                }
            }
            return try await signRevocation(saved, reason: reason)
        }

        private func signRevocation(_ saved: any SavedTrialEngine, reason: String) async throws
            -> JournalSnapshot
        {
            let (_, continuation) = AsyncStream.makeStream(of: AuthorizationStep.self)
            signer.begin(
                TrialDecisionContext(reasons: [1: reason, 2: reason], steps: continuation)
            )
            defer { continuation.finish() }
            do throws(TrialFailure) {
                let result = try await saved.perform(.createRevocation)
                _ = signer.finish()
                return result
            } catch {
                let failure = signer.finish()
                if error == .outcomeUnknown { throw ApprovalError.outcomeUnknown }
                throw failure ?? ApprovalError(error)
            }
        }

        func cancelUnlock() {
            let prompt = authorization.withLock { current in
                defer { current = nil }
                return current
            }
            prompt?.context.invalidate()
        }
    }
#endif
