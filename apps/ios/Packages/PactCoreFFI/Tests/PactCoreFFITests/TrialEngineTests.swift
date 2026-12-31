// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CryptoKit
    import Foundation
    import Synchronization
    import Testing

    @testable import PactCoreFFI

    /// A signer with software keys and no prompt. It records each step.
    nonisolated final class SoftwareTrialSigner: TrialManagementSigner {
        private let classic = P256.Signing.PrivateKey()
        private let quantum: MLDSA87.PrivateKey
        private let classicManagement = P256.Signing.PrivateKey()
        private let quantumManagement: MLDSA87.PrivateKey
        private let state = Mutex<(steps: [AuthorizationStep], cancelAt: Int?)>(([], nil))
        /// The biometric key of ADR-054, if this phone turned it on.
        private let biometric: (classic: P256.Signing.PrivateKey, quantum: MLDSA87.PrivateKey)?

        var steps: [AuthorizationStep] { state.withLock { $0.steps } }

        init(cancelAt: Int? = nil, biometricKey: Bool = false) throws {
            biometric =
                biometricKey ? (P256.Signing.PrivateKey(), try MLDSA87.PrivateKey()) : nil
            quantum = try MLDSA87.PrivateKey()
            quantumManagement = try MLDSA87.PrivateKey()
            state.withLock { $0.cancelAt = cancelAt }
        }

        func approvalKeys() throws(TrialFailure) -> TrialKeys {
            TrialKeys(
                classic: classic.publicKey.x963Representation,
                quantum: quantum.publicKey.rawRepresentation
            )
        }

        func managementKeys() throws(TrialFailure) -> TrialKeys {
            TrialKeys(
                classic: classicManagement.publicKey.x963Representation,
                quantum: quantumManagement.publicKey.rawRepresentation
            )
        }

        func managementClassic(_ message: Data, step: AuthorizationStep) throws(TrialFailure)
            -> Data
        {
            try record(step)
            do { return try classicManagement.signature(for: message).derRepresentation } catch {
                throw .unavailable
            }
        }

        func managementQuantum(_ message: Data, step: AuthorizationStep) throws(TrialFailure)
            -> Data
        {
            try record(step)
            do { return try quantumManagement.signature(for: message) } catch { throw .unavailable }
        }

        func signClassic(_ message: Data, step: AuthorizationStep) throws(TrialFailure) -> Data {
            try record(step)
            do { return try classic.signature(for: message).derRepresentation } catch {
                throw .unavailable
            }
        }

        func signQuantum(_ message: Data, step: AuthorizationStep) throws(TrialFailure) -> Data {
            try record(step)
            do { return try quantum.signature(for: message) } catch { throw .unavailable }
        }

        func biometricKeyProblem() -> BiometricKeyProblem { .off }

        func biometricKeys() throws(TrialFailure) -> TrialKeys? {
            biometric.map {
                TrialKeys(
                    classic: $0.classic.publicKey.x963Representation,
                    quantum: $0.quantum.publicKey.rawRepresentation
                )
            }
        }

        func signBiometricClassic(_ message: Data, step: AuthorizationStep)
            throws(TrialFailure) -> Data
        {
            try record(step)
            guard let biometric else { throw .unavailable }
            do { return try biometric.classic.signature(for: message).derRepresentation } catch {
                throw .unavailable
            }
        }

        func signBiometricQuantum(_ message: Data, step: AuthorizationStep)
            throws(TrialFailure) -> Data
        {
            try record(step)
            guard let biometric else { throw .unavailable }
            do { return try biometric.quantum.signature(for: message) } catch {
                throw .unavailable
            }
        }

        /// Forgets the steps of the pairing.
        func clear() { state.withLock { $0.steps = [] } }

        func cancel(at position: Int?) {
            state.withLock { $0.cancelAt = position }
        }

        private func record(_ step: AuthorizationStep) throws(TrialFailure) {
            let cancelled = state.withLock {
                $0.steps.append(step)
                return $0.cancelAt == step.position
            }
            if cancelled { throw .cancelled }
        }
    }

    @Suite(.enabled(if: TrialEngines.isCompiled, "Needs the trial XCFramework"))
    struct TrialEngineTests {
        let requesterSigner: SoftwareTrialSigner
        let answererSigner: SoftwareTrialSigner
        let requester: any TrialEngine
        let answerer: any TrialEngine

        init() throws {
            try self.init(answererBiometricKey: false)
        }

        private init(answererBiometricKey: Bool) throws {
            requesterSigner = try SoftwareTrialSigner()
            answererSigner = try SoftwareTrialSigner(biometricKey: answererBiometricKey)
            requester = try TrialEngines.make(signer: requesterSigner, authorizationPrompts: 2)
            answerer = try TrialEngines.make(signer: answererSigner, authorizationPrompts: 2)
        }

        /// The five codes of a pairing in person, with the values that the screen shows.
        private func pair() async throws {
            let first = try await requester.startPairing(
                deviceName: "Requester iPhone",
                choice: .newContact
            )
            #expect(first.shownCode == 1)
            #expect(first.peerName == nil && first.permissions.isEmpty)
            let second = try await answerer.joinPairing(
                deviceName: "Answerer iPhone",
                choice: .newContact,
                packet: first.packet
            )
            #expect(second.shownCode == 2)
            let review = try await requester.receivePairing(second.packet)
            #expect(review.stage == .review)
            #expect(review.peerName == "Answerer iPhone" && !review.peerVerified)
            #expect(review.permissions.count == 7)
            #expect(review.permissions.filter(\.deferred).count == 4)
            #expect(review.prompts == 4)
            let third = try await requester.confirmPairing()
            #expect(third.shownCode == 3)
            let answer = try await answerer.receivePairing(third.packet)
            #expect(answer.peerName == "Requester iPhone" && answer.peerVerified)
            #expect(answer.permissions == review.permissions)
            #expect(answer.prompts == 6)
            let fourth = try await answerer.confirmPairing()
            #expect(!(await answerer.hasContact()))
            let finish = try await requester.receivePairing(fourth.packet)
            #expect(finish.stage == .finish && finish.peerVerified && finish.prompts == 2)
            #expect(!(await requester.hasContact()))
            let last = try await requester.confirmPairing()
            #expect(last.shownCode == 5)
            #expect(try await answerer.receivePairing(last.packet).stage == .complete)
            #expect(try await answerer.currentPairing() == nil)
            try await requester.closePairing()
            #expect(try await requester.currentPairing() == nil)
            requesterSigner.clear()
            answererSigner.clear()
        }

        @Test func aContactCheckRunsFromEndToEnd() async throws {
            #expect(!(await requester.hasContact()))
            try await pair()
            #expect(await requester.hasContact())
            let capsule = try await requester.requestContactCheck()
            let review = try await answerer.review(capsule: capsule)
            #expect(review.terms == .contactCheck)
            #expect(review.requesterDevice == "Requester iPhone")
            #expect(review.requesterFingerprint == review.requester)
            #expect(review.requesterFingerprint != review.requesterDevice)
            #expect(review.authorizationPrompts == 2)
            #expect(review.permittedDecisions.contains(.approve))
            let reply = try await answerer.decide(review.operationID, decision: .approve)
            #expect(
                answererSigner.steps == [
                    AuthorizationStep(position: 1, total: 2),
                    AuthorizationStep(position: 2, total: 2),
                ]
            )
            let outcome = try await requester.accept(reply: reply)
            #expect(outcome.decision == .approve)
            #expect(outcome.headline == nil)
            #expect(outcome.facts.allSatisfy { $0.status == .confirmed })
        }

        @Test func theRequesterSeesWhichKeySignedAnApproval() async throws {
            let keyed = try TrialEngineTests(answererBiometricKey: true)
            try await keyed.pair()
            for biometric in [true, false] {
                let capsule = try await keyed.requester.requestContactCheck()
                let review = try await keyed.answerer.review(capsule: capsule)
                #expect(review.biometricKey == .ready)
                let reply =
                    biometric
                    ? try await keyed.answerer.decide(review.operationID, decision: .approve)
                    : try await keyed.answerer.approveWithoutBiometricKey(review.operationID)
                let outcome = try await keyed.requester.accept(reply: reply)
                #expect(
                    outcome.facts.contains(
                        ResultFact(
                            subject: .authorization(biometric: biometric),
                            status: biometric ? .stated : .needsAttention
                        )
                    )
                )
            }
        }

        @Test func exactPaymentTermsReachTheResponder() async throws {
            try await pair()
            var draft = PaymentDraft()
            draft.amount = "500,25"
            draft.currency = "GEL"
            draft.account = "ABCD1234"
            draft.beneficiary = "Ada"
            draft.purpose = "Rent"
            var rounded = draft
            rounded.amount = "500.256"
            await #expect(throws: TrialFailure.rejected) {
                try await requester.preview(rounded)
            }
            let expected = try await requester.preview(draft)
            #expect(expected.account == "ABCD 1234")
            let packet = try await requester.requestPayment(draft)
            let review = try await answerer.review(capsule: packet)
            #expect(review.terms == .claimConfirmation(expected))
            let answer = try await answerer.decide(review.operationID, decision: .decline)
            let outcome = try await requester.accept(reply: answer)
            #expect(outcome.decision == .decline)
        }

        @Test func aCancelledPromptEndsTheSession() async throws {
            try await pair()
            let capsule = try await requester.requestContactCheck()
            let review = try await answerer.review(capsule: capsule)
            answererSigner.cancel(at: 2)
            await #expect(throws: TrialFailure.cancelled) {
                try await answerer.decide(review.operationID, decision: .decline)
            }
            #expect(!(await answerer.hasContact()))
        }

        @Test func aLockEndsTheSessionAndLaterCallsAreCancelled() async throws {
            try await pair()
            requester.lock()
            #expect(!(await requester.hasContact()))
            await #expect(throws: TrialFailure.cancelled) {
                try await requester.requestContactCheck()
            }
        }

        @Test func aBrokenCapsuleIsRejectedAndEndsTheSession() async throws {
            try await pair()
            await #expect(throws: TrialFailure.self) {
                try await answerer.review(capsule: Data([1, 2, 3]))
            }
            #expect(!(await answerer.hasContact()))
        }

        @Test func aContactCheckNeedsAPair() async {
            await #expect(throws: TrialFailure.stale) {
                try await requester.requestContactCheck()
            }
        }
    }

    @Suite struct TrialBuildTests {
        /// The tests of a debug build run with the trial XCFramework, so the
        /// trial tests above never pass by being skipped.
        @Test func theDebugTestsHaveTheTrialPath() {
            #expect(TrialEngines.isCompiled)
        }
    }
#endif
