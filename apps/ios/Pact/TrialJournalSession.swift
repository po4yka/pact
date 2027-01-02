// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactPlatform
    import PactRequests
    import Synchronization

    nonisolated extension TrialRequestSession: JournalSession {
        func unlock(reason: String) async throws {
            guard persistent, let management = signer as? any TrialManagementSigner else {
                throw TrialFailure.unavailable
            }
            let prompt = JournalUnlock(reason: reason)
            authorization.withLock { $0 = prompt }
            defer {
                authorization.withLock { current in
                    if current === prompt { current = nil }
                }
                prompt.cancel()
            }
            let journal: DeviceJournal
            do {
                journal = try await Task.detached { try prompt.open() }.value
            } catch PactCoreError.cancelled {
                throw ApprovalError.cancelled
            }
            guard authorization.withLock({ $0 === prompt }) else {
                journal.close()
                throw ApprovalError.cancelled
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
                    await replace(saved, after: error)
                    throw ApprovalError(error)
                }
            }
            return try await signRevocation(saved, reason: reason)
        }

        func handoff() async throws -> Data? {
            guard let saved = engine.withLock({ $0 as? any SavedTrialEngine }) else {
                throw ApprovalError.cancelled
            }
            do throws(TrialFailure) {
                return try await saved.handoff()
            } catch {
                await replace(saved, after: error)
                throw ApprovalError(error)
            }
        }

        func previewAction(_ draft: ActionDraft) async throws(RequestFailure) -> ApprovalTerms {
            guard let engine = engine.withLock({ $0 as? any SavedTrialEngine }) else {
                throw RequestFailure(.unavailable)
            }
            do {
                return try await engine.previewAction(draft)
            } catch {
                if case .device = draft {} else if error == .rejected { throw RequestFailure() }
                await replace(engine, after: error)
                throw RequestFailure(error == .stale ? .unavailable : ApprovalError(error))
            }
        }

        func requestAction(_ terms: ApprovalTerms) async throws(RequestFailure) -> Data {
            try await signRequest(reason: ApprovalPromptReason.action) {
                engine throws(TrialFailure) in
                guard let saved = engine as? any SavedTrialEngine else { throw .unavailable }
                return try await saved.requestAction(terms)
            }
        }

        func requestTerms(_ draft: ActionDraft, deferred: Bool)
            async throws(RequestFailure) -> Data
        {
            try await signRequest(reason: ApprovalPromptReason.action) {
                engine throws(TrialFailure) in
                guard let saved = engine as? any SavedTrialEngine else { throw .unavailable }
                return try await saved.requestTerms(draft, deferred: deferred)
            }
        }

        func portable(
            _ action: PortableAction,
            deviceName chosen: String?,
            reason: String
        ) async throws -> PortableResult {
            guard let saved = engine.withLock({ $0 as? any SavedTrialEngine }) else {
                throw ApprovalError.cancelled
            }
            try await confirmBiometricKey(for: action, on: saved)
            let (_, continuation) = AsyncStream.makeStream(of: AuthorizationStep.self)
            defer { continuation.finish() }
            if action.signs {
                signer.begin(
                    TrialDecisionContext(reasons: [1: reason, 2: reason], steps: continuation)
                )
            }
            do throws(TrialFailure) {
                let result = try await saved.portable(
                    action,
                    deviceName: chosen ?? deviceName
                )
                if action.signs { _ = signer.finish() }
                return result
            } catch {
                let failure = action.signs ? signer.finish() : nil
                await replace(saved, after: error)
                if error == .outcomeUnknown { throw ApprovalError.outcomeUnknown }
                if failure == nil, error == .rejected { throw error }
                throw failure ?? ApprovalError(error)
            }
        }

        /// A new remote pairing offers the biometric key, so it gets the check of a pairing in
        /// person before its first file. A list or a resume would drop an expired invitation before
        /// its own message, so only the stage is read.
        private func confirmBiometricKey(
            for action: PortableAction,
            on saved: any SavedTrialEngine
        ) async throws {
            guard case .remote(let command, _, _, _) = action,
                command == .create || command == .open
            else { return }
            do throws(TrialFailure) {
                guard try await saved.remoteStage().isEmpty else { return }
            } catch {
                await replace(saved, after: error)
                throw ApprovalError(error)
            }
            if let failure = await checkBiometricKey() { throw ApprovalError(failure) }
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
                await replace(saved, after: error)
                if error == .outcomeUnknown { throw ApprovalError.outcomeUnknown }
                throw failure ?? ApprovalError(error)
            }
        }

        func cancelUnlock() {
            let prompt = authorization.withLock { current in
                defer { current = nil }
                return current
            }
            prompt?.cancel()
        }
    }
#endif
