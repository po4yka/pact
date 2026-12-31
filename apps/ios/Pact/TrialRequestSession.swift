// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactPlatform
    import PactRequests
    import Synchronization

    /// What the signer needs for one decision: the prompt reason of each
    /// step, and the stream that tells the flow the current step.
    nonisolated struct TrialDecisionContext: Sendable {
        let reasons: [Int: String]
        let steps: AsyncStream<AuthorizationStep>.Continuation
    }

    /// A trial signer that takes part in decisions.
    nonisolated protocol TrialDecisionSigner: TrialSigner {
        /// Starts a decision.
        func begin(_ decision: TrialDecisionContext)
        /// Ends the decision and gives the failure that the signer saw.
        func finish() -> ApprovalError?
        /// Cancels the open prompt.
        func retire()
        /// Settles an unconfirmed biometric key before a pairing offers it (ADR-054). The call
        /// blocks its thread while a prompt shows.
        func confirmBiometricKey(reason: String) throws(BiometricKeyError)
    }

    /// The session of the inbox on the trial path (ADR-038). It makes the
    /// engine at the first use. Each failure of the core ends the engine.
    /// A saved session then reopens its journal, see ``replace(_:after:)``.
    /// Else the next call makes a new engine, which has no contact.
    nonisolated final class TrialRequestSession: PaymentSession {
        /// The number of system prompts of a decision: one for each signature,
        /// like the Android application.
        static let authorizationPrompts = 2

        let signer: any TrialDecisionSigner
        /// The device name in the first offer of this device when the user gives none.
        let deviceName: String
        let persistent: Bool
        let authorization = Mutex<JournalUnlock?>(nil)
        let engine = Mutex<(any TrialEngine)?>(nil)
        private let recovery = Mutex<(failed: any TrialEngine, task: Task<Void, Never>)?>(nil)

        init(
            signer: any TrialDecisionSigner,
            deviceName: String = TrialDeviceName.fallback,
            persistent: Bool = false,
            engine: (any TrialEngine)? = nil
        ) {
            self.signer = signer
            self.persistent = persistent
            self.deviceName = deviceName
            self.engine.withLock { $0 = engine }
        }

        /// The engine of this session. Pairing uses it.
        /// The check and the creation are in one lock, so that a `lock()`
        /// between them cannot keep a new engine, and two first calls make
        /// one engine.
        func currentEngine() throws(TrialFailure) -> any TrialEngine {
            try engine.withLock { current throws(TrialFailure) -> any TrialEngine in
                if let current { return current }
                guard !persistent else { throw .cancelled }
                let made = try TrialEngines.make(
                    signer: signer,
                    authorizationPrompts: Self.authorizationPrompts
                )
                current = made
                return made
            }
        }

        func hasContact() async -> Bool {
            guard let engine = engine.withLock({ $0 }) else { return false }
            return await engine.hasContact()
        }

        /// The core signs the request with the approval keys, so the
        /// request also asks for the system authorizations.
        func request() async throws(RequestFailure) -> Data {
            try await signRequest(reason: ApprovalPromptReason.contactCheck) {
                engine throws(TrialFailure) in
                try await engine.requestContactCheck()
            }
        }

        func preview(_ draft: PaymentDraft) async throws(RequestFailure) -> PaymentClaimText {
            guard let engine = engine.withLock({ $0 }) else { throw RequestFailure() }
            do {
                return try await engine.preview(draft)
            } catch {
                throw RequestFailure()
            }
        }

        func requestDeferred(_ payment: PaymentDraft?) async throws(RequestFailure) -> Data {
            let reason =
                payment == nil ? ApprovalPromptReason.contactCheck : ApprovalPromptReason.payment
            return try await signRequest(reason: reason) { engine throws(TrialFailure) in
                guard let saved = engine as? any SavedTrialEngine else { throw .unavailable }
                return try await saved.requestDeferred(payment)
            }
        }

        func requestPayment(_ draft: PaymentDraft) async throws(RequestFailure) -> Data {
            try await signRequest(reason: ApprovalPromptReason.payment) {
                engine throws(TrialFailure) in
                try await engine.requestPayment(draft)
            }
        }

        func signRequest(
            reason: String,
            _ make: (any TrialEngine) async throws(TrialFailure) -> Data
        ) async throws(RequestFailure) -> Data {
            let (_, continuation) = AsyncStream.makeStream(of: AuthorizationStep.self)
            signer.begin(
                TrialDecisionContext(reasons: [1: reason, 2: reason], steps: continuation)
            )
            defer { continuation.finish() }
            do throws(RequestFailure) {
                let packet = try await call(make)
                _ = signer.finish()
                return packet
            } catch {
                let failure = signer.finish()
                if error.reason == .outcomeUnknown { throw error }
                throw RequestFailure(failure ?? error.reason)
            }
        }

        func review(capsule: Data) async throws(RequestFailure) -> ApprovalReview {
            try await call { engine throws(TrialFailure) in
                try await engine.review(capsule: capsule)
            }
        }

        func accept(reply: Data) async throws(RequestFailure) -> ApprovalOutcome {
            try await call { engine throws(TrialFailure) in try await engine.accept(reply: reply) }
        }

        func decide(
            _ review: ApprovalReview,
            decision: ApprovalDecision,
            reason: @Sendable (AuthorizationStep) -> String,
            progress: @Sendable (AuthorizationStep) async -> Void
        ) async throws(ApprovalError) -> Data {
            let engine: any TrialEngine
            do {
                engine = try currentEngine()
            } catch {
                throw .unavailable
            }
            let total = max(review.authorizationPrompts, 1)
            var reasons: [Int: String] = [:]
            for position in 1...total {
                reasons[position] = reason(AuthorizationStep(position: position, total: total))
            }
            let (steps, continuation) = AsyncStream.makeStream(of: AuthorizationStep.self)
            signer.begin(TrialDecisionContext(reasons: reasons, steps: continuation))
            let operation = review.operationID
            let call = Task { () -> Result<Data, TrialFailure> in
                defer { continuation.finish() }
                do throws(TrialFailure) {
                    if decision == .approve, review.biometricKey == .skipped {
                        return .success(try await engine.approveWithoutBiometricKey(operation))
                    }
                    return .success(try await engine.decide(operation, decision: decision))
                } catch {
                    return .failure(error)
                }
            }
            for await step in steps {
                await progress(step)
            }
            let result = await call.value
            let signerFailure = signer.finish()
            switch result {
            case .success(let answer):
                return answer
            case .failure(let failure):
                await replace(engine, after: failure)
                if failure == .outcomeUnknown { throw .outcomeUnknown }
                throw signerFailure ?? ApprovalError(failure)
            }
        }

        /// Ends the session: the open prompt is cancelled, and the engine
        /// forgets the contact.
        func lock() {
            cancelUnlock()
            signer.retire()
            recovery.withLock { $0 = nil }
            let current = engine.withLock { current in
                defer { current = nil }
                return current
            }
            current?.lock()
        }

        private func call<Value>(
            _ body: (any TrialEngine) async throws(TrialFailure) -> Value
        ) async throws(RequestFailure) -> Value {
            let engine: any TrialEngine
            do {
                engine = try currentEngine()
            } catch {
                throw RequestFailure()
            }
            do {
                return try await body(engine)
            } catch {
                await replace(engine, after: error)
                throw RequestFailure(ApprovalError(error))
            }
        }

        /// The core closed the exchange of `failed`. A saved session continues from its committed
        /// journal under the same unlock. Calls that fail together share one reopening, because the
        /// old and the new engine have the same journal. After an unknown outcome, the user must
        /// unlock again.
        func replace(_ failed: any TrialEngine, after failure: TrialFailure) async {
            guard failure != .outcomeUnknown, let saved = failed as? any SavedTrialEngine else {
                return drop(failed)
            }
            let task = recovery.withLock { current in
                if let current, current.failed === failed { return current.task }
                let task = Task { await self.reopen(saved) }
                current = (failed, task)
                return task
            }
            await task.value
        }

        private func reopen(_ failed: any SavedTrialEngine) async {
            guard engine.withLock({ $0 === failed }) else { return }
            guard let next = try? await failed.reopened() else { return drop(failed) }
            let installed = engine.withLock { current in
                guard current === failed else { return false }
                current = next
                return true
            }
            if !installed { next.lock() }
        }

        /// Ends the session of `failed`, also when a parallel failure already reopened it.
        private func drop(_ failed: any TrialEngine) {
            let reopened = recovery.withLock { $0?.failed === failed }
            let current = engine.withLock { current -> (any TrialEngine)? in
                guard reopened || current === failed else { return nil }
                defer { current = nil }
                return current
            }
            current?.lock()
            failed.lock()
        }
    }

    /// The pairing of the trial path (ADR-049). Pairing and the inbox share
    /// the engine of the session. A failure of a call closes the exchange of
    /// the core, and a saved session reopens its journal with the last step.
    nonisolated extension TrialRequestSession: PairingSession {
        func normalizedDeviceName(_ raw: String) -> String? { TrialDeviceName.normalized(raw) }

        func currentPairing() async throws(PairingFailure) -> PairingProgress? {
            if persistent, engine.withLock({ $0 == nil }) {
                do { try await unlock(reason: ApprovalPromptReason.openJournal) } catch {
                    throw .failure
                }
            }
            return try await pairing { engine throws(TrialFailure) in
                try await engine.currentPairing()
            }
        }

        func startPairing(
            deviceName chosen: String?,
            choice: PairingChoice
        ) async throws(PairingFailure) -> PairingProgress {
            let name = chosen ?? deviceName
            try await confirmBiometricKey()
            return try await pairing { engine throws(TrialFailure) in
                try await engine.startPairing(deviceName: name, choice: choice)
            }
        }

        func joinPairing(
            deviceName chosen: String?,
            choice: PairingChoice,
            packet: Data
        ) async throws(PairingFailure) -> PairingProgress {
            let name = chosen ?? deviceName
            try await confirmBiometricKey()
            return try await pairing { engine throws(TrialFailure) in
                try await engine.joinPairing(deviceName: name, choice: choice, packet: packet)
            }
        }

        func receivePairing(_ packet: Data) async throws(PairingFailure) -> PairingProgress {
            try await pairing { engine throws(TrialFailure) in
                try await engine.receivePairing(packet)
            }
        }

        func confirmPairing(reason: String) async throws(PairingFailure) -> PairingProgress {
            let (_, continuation) = AsyncStream.makeStream(of: AuthorizationStep.self)
            signer.begin(TrialDecisionContext(reasons: [1: reason], steps: continuation))
            defer { continuation.finish() }
            do throws(PairingFailure) {
                let next = try await pairing { engine throws(TrialFailure) in
                    try await engine.confirmPairing()
                }
                _ = signer.finish()
                return next
            } catch {
                let failure = signer.finish()
                guard error != .outcomeUnknown, let failure else { throw error }
                throw failure == .cancelled ? .cancelled : .failure
            }
        }

        func closePairing() async throws(PairingFailure) {
            try await pairing { engine throws(TrialFailure) in try await engine.closePairing() }
        }

        func qrParts(_ message: PairingMessage, bytes: Data) throws(PairingFailure) -> any QrParts {
            do throws(TrialFailure) {
                return TrialQrPartsAdapter(try TrialQr.parts(TrialQrKind(message), bytes: bytes))
            } catch {
                throw PairingFailure(error)
            }
        }

        func qrReader(_ message: PairingMessage) throws(PairingFailure) -> any QrReader {
            do throws(TrialFailure) {
                return TrialQrReaderAdapter(try TrialQr.reader(TrialQrKind(message)))
            } catch {
                throw PairingFailure(error)
            }
        }

        private func pairing<Value>(
            _ body: (any TrialEngine) async throws(TrialFailure) -> Value
        ) async throws(PairingFailure) -> Value {
            let engine: any TrialEngine
            do {
                engine = try currentEngine()
            } catch {
                throw .failure
            }
            do {
                return try await body(engine)
            } catch {
                await replace(engine, after: error)
                throw PairingFailure(error)
            }
        }
    }

    /// The QR parts of the core for the pairing flow.
    nonisolated final class TrialQrPartsAdapter: QrParts {
        private let parts: any TrialQrParts

        init(_ parts: any TrialQrParts) {
            self.parts = parts
        }

        func next() throws(PairingFailure) -> String {
            do throws(TrialFailure) {
                return try parts.next()
            } catch {
                throw PairingFailure(error)
            }
        }
    }

    /// The QR reader of the core for the pairing flow.
    nonisolated final class TrialQrReaderAdapter: QrReader {
        private let reader: any TrialQrReader

        init(_ reader: any TrialQrReader) {
            self.reader = reader
        }

        func receive(_ text: String) throws(PairingFailure) -> QrProgress? {
            do throws(TrialFailure) {
                return try reader.receive(text).map(QrProgress.init)
            } catch {
                throw PairingFailure(error)
            }
        }

        func progress() throws(PairingFailure) -> QrProgress {
            do throws(TrialFailure) {
                return QrProgress(try reader.progress())
            } catch {
                throw PairingFailure(error)
            }
        }

        func message() throws(PairingFailure) -> Data? {
            do throws(TrialFailure) {
                return try reader.message()
            } catch {
                throw PairingFailure(error)
            }
        }

        func reset() throws(PairingFailure) {
            do throws(TrialFailure) {
                try reader.reset()
            } catch {
                throw PairingFailure(error)
            }
        }
    }

    nonisolated extension PairingFailure {
        init(_ failure: TrialFailure) {
            switch failure {
            case .rejected: self = .rejected
            case .unavailable: self = .unavailable
            case .cancelled: self = .cancelled
            case .outcomeUnknown: self = .outcomeUnknown
            default: self = .failure
            }
        }
    }

    nonisolated extension QrProgress {
        init(_ progress: TrialQrProgress) {
            self.init(read: progress.read, total: progress.total, complete: progress.complete)
        }
    }

    nonisolated extension TrialQrKind {
        init(_ message: PairingMessage) {
            switch message {
            case .offer: self = .offer
            case .confirmation: self = .confirmation
            }
        }
    }

    nonisolated extension ApprovalError {
        /// Maps a failure of the core when the signer saw none.
        init(_ failure: TrialFailure) {
            switch failure {
            case .cancelled: self = .cancelled
            case .stale: self = .expired
            case .unavailable: self = .unavailable
            case .rejected: self = .internalFailure
            case .outcomeUnknown: self = .outcomeUnknown
            case .internalFailure: self = .internalFailure
            case .notOpen(let date): self = .notOpen(date)
            }
        }
    }
#endif
