// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactRequests
    import Synchronization

    /// A journal in memory for the UI tests. The simulator has no passcode, so it cannot open the
    /// journal of the device.
    nonisolated final class UITestJournal: TrialJournal {
        private let state = Mutex(Data())

        func load() throws -> Data { state.withLock { $0 } }

        func commit(expected: Data, next: Data) throws {
            try state.withLock {
                guard $0 == expected else { throw TrialFailure.stale }
                $0 = next
            }
        }

        func bootID() -> String { "ui-test" }
        func close() {}
    }

    /// The saved inbox of the UI tests: the engine of the core with a journal in memory, and the
    /// in-process peer, which reads each code that this phone shows.
    nonisolated final class UITestSavedSession: JournalSession {
        /// With this argument, each revocation that the user confirms fails.
        private static let failureArgument = "-PactUITestRevocationFails"

        private let base: TrialRequestSession
        private let pairing: UITestPairingSession
        private let signer: PromptFreeTrialSigner
        private let journal = UITestJournal()

        init(base: TrialRequestSession, signer: PromptFreeTrialSigner, peer: UITestPairingPeer) {
            self.base = base
            self.signer = signer
            pairing = UITestPairingSession(base: base, peer: peer)
        }

        func unlock(reason: String) async throws {
            let made = try await TrialEngines.persistent(
                signer: signer,
                journal: journal,
                authorizationPrompts: TrialRequestSession.authorizationPrompts
            )
            base.engine.withLock { $0 = made }
        }

        func perform(_ action: JournalAction, reason: String) async throws -> JournalSnapshot {
            if case .applyRevocation = action,
                ProcessInfo.processInfo.arguments.contains(Self.failureArgument)
            {
                throw TrialFailure.stale
            }
            return try await base.perform(action, reason: reason)
        }

        func handoff() async throws -> Data? { try await base.handoff() }

        func portable(
            _ action: PortableAction,
            deviceName: String?,
            reason: String
        ) async throws -> PortableResult {
            try await base.portable(action, deviceName: deviceName, reason: reason)
        }

        func normalizedDeviceName(_ raw: String) -> String? { base.normalizedDeviceName(raw) }

        func currentPairing() async throws(PairingFailure) -> PairingProgress? {
            if base.engine.withLock({ $0 == nil }) {
                do { try await unlock(reason: "") } catch { throw .failure }
            }
            return try await pairing.currentPairing()
        }

        func startPairing(
            deviceName: String?,
            choice: PairingChoice
        ) async throws(PairingFailure) -> PairingProgress {
            try await pairing.startPairing(deviceName: deviceName, choice: choice)
        }

        func joinPairing(
            deviceName: String?,
            choice: PairingChoice,
            packet: Data
        ) async throws(PairingFailure) -> PairingProgress {
            try await pairing.joinPairing(deviceName: deviceName, choice: choice, packet: packet)
        }

        func receivePairing(_ packet: Data) async throws(PairingFailure) -> PairingProgress {
            try await pairing.receivePairing(packet)
        }

        func confirmPairing(reason: String) async throws(PairingFailure) -> PairingProgress {
            try await pairing.confirmPairing(reason: reason)
        }

        func closePairing() async throws(PairingFailure) { try await pairing.closePairing() }

        func qrParts(_ message: PairingMessage, bytes: Data) throws(PairingFailure) -> any QrParts {
            try pairing.qrParts(message, bytes: bytes)
        }

        func qrReader(_ message: PairingMessage) throws(PairingFailure) -> any QrReader {
            try pairing.qrReader(message)
        }

        func lock() { base.lock() }

        func hasContact() async -> Bool { await base.hasContact() }

        func request() async throws(RequestFailure) -> Data { try await base.request() }

        func review(capsule: Data) async throws(RequestFailure) -> ApprovalReview {
            try await base.review(capsule: capsule)
        }

        func accept(reply: Data) async throws(RequestFailure) -> ApprovalOutcome {
            try await base.accept(reply: reply)
        }

        func decide(
            _ review: ApprovalReview,
            decision: ApprovalDecision,
            reason: @Sendable (AuthorizationStep) -> String,
            progress: @Sendable (AuthorizationStep) async -> Void
        ) async throws(ApprovalError) -> Data {
            try await base.decide(review, decision: decision, reason: reason, progress: progress)
        }

        func preview(_ draft: PaymentDraft) async throws(RequestFailure) -> PaymentClaimText {
            try await base.preview(draft)
        }

        func requestDeferred(_ payment: PaymentDraft?) async throws(RequestFailure) -> Data {
            try await base.requestDeferred(payment)
        }

        func requestPayment(_ draft: PaymentDraft) async throws(RequestFailure) -> Data {
            try await base.requestPayment(draft)
        }

        func previewAction(_ draft: ActionDraft) async throws(RequestFailure) -> ApprovalTerms {
            try await base.previewAction(draft)
        }

        func requestAction(_ terms: ApprovalTerms) async throws(RequestFailure) -> Data {
            try await base.requestAction(terms)
        }

        func requestTerms(_ draft: ActionDraft, deferred: Bool)
            async throws(RequestFailure) -> Data
        {
            try await base.requestTerms(draft, deferred: deferred)
        }
    }
#endif
