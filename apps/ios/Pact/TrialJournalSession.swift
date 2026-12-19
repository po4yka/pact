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
            guard
                try await prompt.context.evaluatePolicy(
                    .deviceOwnerAuthentication,
                    localizedReason: reason
                )
            else { throw TrialFailure.cancelled }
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
                throw TrialFailure.cancelled
            }
            if case .createRevocation = action {
                let (_, continuation) = AsyncStream.makeStream(of: AuthorizationStep.self)
                signer.begin(
                    TrialDecisionContext(reasons: [1: reason, 2: reason], steps: continuation)
                )
                defer {
                    _ = signer.finish()
                    continuation.finish()
                }
                return try await saved.perform(action)
            }
            return try await saved.perform(action)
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
