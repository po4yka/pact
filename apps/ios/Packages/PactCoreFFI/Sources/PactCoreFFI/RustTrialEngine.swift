// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    internal import Dispatch
    internal import Foundation
    internal import PactTrialBindings

    /// The trial session of the Rust core. A serial queue runs each call, so
    /// a blocking authorization prompt never blocks the main thread.
    final class RustTrialEngine: TrialEngine {
        let management: (any TrialManagementSigner)?
        let exchange: TrialExchange
        let signer: any TrialSigner
        let authorizationPrompts: Int
        let journal: (any TrialJournal)?
        private let queue = DispatchQueue(label: "dev.po4yka.pact.trial", qos: .userInitiated)

        init(signer: any TrialSigner, authorizationPrompts: Int, journal: (any TrialJournal)? = nil)
            throws(TrialFailure)
        {
            guard let prompts = UInt8(exactly: authorizationPrompts) else { throw .rejected }
            do {
                self.journal = journal
                self.authorizationPrompts = authorizationPrompts
                management = signer as? any TrialManagementSigner
                self.signer = signer
                let native = TrialNativeBridge(signer: signer)
                exchange = try TrialExchange.persistent(
                    native: native,
                    authorizationPrompts: prompts,
                    store: JournalBridge(journal ?? MemoryJournal())
                )
            } catch {
                throw TrialFailure(error)
            }
        }

        static func normalizedDeviceName(_ raw: String) -> String? {
            trialDeviceName(raw: raw)
        }

        func currentPairing() async throws(TrialFailure) -> PairingProgress? {
            try await run { try $0.currentPairing().map(PairingProgress.init) }
        }

        func startPairing(
            deviceName: String,
            choice: PairingChoice
        ) async throws(TrialFailure) -> PairingProgress {
            try await run {
                PairingProgress(
                    try $0.startPairing(deviceName: deviceName, choice: TrialPairingChoice(choice))
                )
            }
        }

        func joinPairing(
            deviceName: String,
            choice: PairingChoice,
            packet: Data
        ) async throws(TrialFailure) -> PairingProgress {
            try await run {
                PairingProgress(
                    try $0.joinPairing(
                        deviceName: deviceName,
                        choice: TrialPairingChoice(choice),
                        packet: packet
                    )
                )
            }
        }

        func receivePairing(_ packet: Data) async throws(TrialFailure) -> PairingProgress {
            try await run { PairingProgress(try $0.receivePairing(packet: packet)) }
        }

        func confirmPairing() async throws(TrialFailure) -> PairingProgress {
            guard let management else { throw .unavailable }
            return try await run {
                PairingProgress(try $0.confirmPairing(signer: ManagementBridge(management)))
            }
        }

        func closePairing() async throws(TrialFailure) {
            try await run { try $0.closePairing() }
        }

        func hasContact() async -> Bool {
            (try? await run { try $0.contact() != nil }) ?? false
        }

        func requestContactCheck() async throws(TrialFailure) -> Data {
            try await run { try $0.request(intent: .contactCheck) }
        }

        func preview(_ draft: PaymentDraft) async throws(TrialFailure) -> PaymentClaimText {
            try await run { _ in
                PaymentClaimText(try trialPaymentPreview(payment: TrialPayment(draft)))
            }
        }

        func requestPayment(_ draft: PaymentDraft) async throws(TrialFailure) -> Data {
            try await run { try $0.requestPayment(payment: TrialPayment(draft)) }
        }

        func review(capsule: Data) async throws(TrialFailure) -> ApprovalReview {
            let signer = signer
            return try await run { ApprovalReview(try $0.review(capsule: capsule), signer: signer) }
        }

        func decide(
            _ operation: OperationID,
            decision: ApprovalDecision
        ) async throws(TrialFailure) -> Data {
            let value: TrialDecision =
                switch decision {
                case .approve: .approve
                case .decline: .decline
                }
            return try await run { try $0.decide(operationId: operation.bytes, decision: value) }
        }

        func accept(reply: Data) async throws(TrialFailure) -> ApprovalOutcome {
            try await run { ApprovalOutcome(try $0.accept(reply: reply)) }
        }

        func lock() {
            exchange.lock()
            journal?.close()
        }

        func run<Value: Sendable>(
            _ call: @escaping @Sendable (TrialExchange) throws -> Value
        ) async throws(TrialFailure) -> Value {
            let exchange = exchange
            let result: Result<Value, TrialFailure> = await withCheckedContinuation { waiter in
                queue.async {
                    do {
                        waiter.resume(returning: .success(try call(exchange)))
                    } catch {
                        waiter.resume(returning: .failure(TrialFailure(error)))
                    }
                }
            }
            return try result.get()
        }
    }

    /// Passes the callbacks of the core to the signer of the application.
    private final class TrialNativeBridge: TrialNative {
        private let signer: any TrialSigner

        init(signer: any TrialSigner) {
            self.signer = signer
        }

        func keys() throws -> TrialPublicKeys {
            try bridged { () throws(TrialFailure) in TrialPublicKeys(try signer.approvalKeys()) }
        }

        func managementKeys() throws -> TrialPublicKeys {
            try bridged { () throws(TrialFailure) in TrialPublicKeys(try signer.managementKeys()) }
        }

        func signClassic(message: Data, step: TrialStep) throws -> Data {
            try bridged { () throws(TrialFailure) in
                try signer.signClassic(message, step: AuthorizationStep(step))
            }
        }

        func signQuantum(message: Data, step: TrialStep) throws -> Data {
            try bridged { () throws(TrialFailure) in
                try signer.signQuantum(message, step: AuthorizationStep(step))
            }
        }

        func biometricKeys() throws -> TrialPublicKeys? {
            try bridged { () throws(TrialFailure) in
                try signer.biometricKeys().map(TrialPublicKeys.init)
            }
        }

        func signBiometricClassic(message: Data, step: TrialStep) throws -> Data {
            try bridged { () throws(TrialFailure) in
                try signer.signBiometricClassic(message, step: AuthorizationStep(step))
            }
        }

        func signBiometricQuantum(message: Data, step: TrialStep) throws -> Data {
            try bridged { () throws(TrialFailure) in
                try signer.signBiometricQuantum(message, step: AuthorizationStep(step))
            }
        }

        func clock() throws -> TrialClock {
            TrialClock(
                elapsedMillis: Self.monotonicMillis(),
                utcMillis: UInt64(max(0, Date().timeIntervalSince1970 * 1000))
            )
        }

        /// Gives the core its own error for a failure of the signer.
        private func bridged<Value>(_ body: () throws(TrialFailure) -> Value) throws -> Value {
            do {
                return try body()
            } catch {
                throw TrialError(error)
            }
        }

        /// Milliseconds since boot, sleep included, like `ContinuousClock`.
        private static func monotonicMillis() -> UInt64 {
            clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW) / 1_000_000
        }
    }

    extension Date {
        static func milliseconds(_ value: UInt64) -> Date {
            Date(timeIntervalSince1970: Double(value) / 1000)
        }
    }

    extension TrialFailure {
        /// Maps an error of a call of the core.
        init(_ error: any Error) {
            guard let error = error as? TrialError else {
                self = .internalFailure
                return
            }
            switch error {
            case .Rejected: self = .rejected
            case .NotOpen(let opens): self = .notOpen(.milliseconds(opens))
            case .Stale: self = .stale
            case .Unavailable: self = .unavailable
            case .Cancelled: self = .cancelled
            case .InternalFailure: self = .internalFailure
            case .OutcomeUnknown: self = .outcomeUnknown
            }
        }
    }

    extension TrialError {
        init(_ failure: TrialFailure) {
            switch failure {
            case .rejected: self = .Rejected
            case .notOpen(let date):
                self = .NotOpen(opensMillis: UInt64(date.timeIntervalSince1970 * 1000))
            case .stale: self = .Stale
            case .unavailable: self = .Unavailable
            case .cancelled: self = .Cancelled
            case .internalFailure: self = .InternalFailure
            case .outcomeUnknown: self = .OutcomeUnknown
            }
        }
    }

    extension TrialPublicKeys {
        init(_ keys: TrialKeys) {
            self.init(classic: keys.classic, quantum: keys.quantum)
        }
    }

    extension AuthorizationStep {
        init(_ step: TrialStep) {
            self.init(position: Int(step.position), total: Int(step.total))
        }
    }

    extension ApprovalReview {
        init(_ review: TrialReview, signer: any TrialSigner) {
            let keyDataCurrent: Bool =
                switch review.keyData {
                case .current: true
                case .notCurrent: false
                }
            self.init(
                historyRef: review.historyRef,
                operationID: OperationID(bytes: review.operationId),
                requester: review.requesterFingerprint,
                requesterDevice: review.requesterDevice,
                requesterTrust: RequesterTrust(review.requesterTrust),
                terms: ApprovalTerms(review.terms),
                freshness: ApprovalFreshness(review.freshness),
                expiresAt: review.expiresAt,
                keyDataCurrent: keyDataCurrent,
                permittedDecisions: review.permittedDecisions.map(ApprovalDecision.init),
                authorizationPrompts: Int(review.authorizationPrompts),
                firstApprovalCommitted: review.firstApprovalCommitted,
                trustedConfirmationRequired: review.trustedConfirmationRequired,
                requesterFingerprint: review.requesterFingerprint,
                biometricKey: ApprovalBiometricKey(review.biometricKey, signer: signer)
            )
        }
    }

    extension RequesterTrust {
        init(_ state: TrialTrustState) {
            switch state {
            case .verified: self = .verified
            case .introduced: self = .introduced
            case .remote: self = .remote
            case .unverified: self = .unverified
            case .changePending: self = .changePending
            case .stale: self = .stale
            case .suspended: self = .suspended
            case .revoked: self = .revoked
            case .recoveryPending: self = .recoveryPending
            }
        }
    }

    extension TrialPayment {
        init(_ draft: PaymentDraft) {
            self.init(
                amount: draft.amount,
                currency: draft.currency,
                beneficiary: draft.beneficiary,
                account: draft.account,
                purpose: draft.purpose
            )
        }
    }

    extension PaymentClaimText {
        init(_ payment: TrialPayment) {
            self.init(
                amount: payment.amount,
                currencyCode: payment.currency,
                payeeName: payment.beneficiary,
                account: payment.account,
                purpose: payment.purpose
            )
        }
    }

    extension ApprovalTerms {
        init(_ terms: TrialReviewTerms) {
            switch terms {
            case .contactCheck: self = .contactCheck
            case .claimConfirmation(let payment):
                self = .claimConfirmation(PaymentClaimText(payment))
            case .detailsConfirmation(.phoneNumber(let number)):
                self = .detailsConfirmation(.phoneNumber(number))
            case .detailsConfirmation(.bankAccount(let account)):
                self = .detailsConfirmation(.bankAccount(account))
            case .paymentOpinion(let opinion):
                self = .paymentOpinion(
                    PaymentOpinionText(
                        payment: PaymentClaimText(opinion.payment),
                        claimedRequester: opinion.claimedRequester
                    )
                )
            case .actionApproval(let action): self = .family(FamilyAction(action))
            case .deviceAdmission(let device): self = .device(.admission, DeviceTarget(device))
            case .deviceRevocation(let device): self = .device(.revocation, DeviceTarget(device))
            }
        }
    }

    extension ApprovalFreshness {
        init(_ profile: TrialFreshnessProfile) {
            switch profile {
            case .interactive: self = .interactive
            case .deferred: self = .deferred
            }
        }
    }

    extension ApprovalDecision {
        init(_ decision: TrialDecision) {
            switch decision {
            case .approve: self = .approve
            case .decline: self = .decline
            }
        }
    }

    extension ApprovalIntent {
        init(_ intent: TrialIntentKind) {
            switch intent {
            case .contactCheck: self = .contactCheck
            case .claimConfirmation: self = .claimConfirmation
            case .detailsConfirmation: self = .detailsConfirmation
            case .paymentOpinion: self = .paymentOpinion
            case .actionApproval: self = .actionApproval
            case .deviceAdmission: self = .deviceAdmission
            case .deviceRevocation: self = .deviceRevocation
            }
        }
    }

    extension RequesterLink {
        init(_ link: TrialContactLink) {
            switch link {
            case .verifiedInPerson: self = .verifiedInPerson
            case .notVerified: self = .notVerified
            case .introduced: self = .introduced
            }
        }
    }

    extension ResultFactStatus {
        init(_ status: TrialFactStatus) {
            switch status {
            case .confirmed: self = .confirmed
            case .needsAttention: self = .needsAttention
            case .failed: self = .failed
            case .notChecked: self = .notChecked
            case .stated: self = .stated
            }
        }
    }

    extension ResultFactSubject {
        init(_ subject: TrialFactSubject) {
            switch subject {
            case .contactLink(let link): self = .contactLink(RequesterLink(link))
            case .responseOwner: self = .responseOwner
            case .meaning(let intent, let decision):
                self = .meaning(
                    intent: ApprovalIntent(intent),
                    decision: decision.map(ApprovalDecision.init)
                )
            case .freshness(let profile, let delaySeconds):
                self = .freshness(ApprovalFreshness(profile), delaySeconds: delaySeconds)
            case .keyData(let status):
                let current: Bool =
                    switch status {
                    case .current: true
                    case .notCurrent: false
                    }
                self = .keyData(current: current)
            case .trustedDisplay: self = .trustedDisplay
            case .authorization(let biometric): self = .authorization(biometric: biometric)
            }
        }
    }

    extension ApprovalOutcome {
        init(_ result: TrialResult) {
            self.init(
                facts: result.facts.map {
                    ResultFact(
                        subject: ResultFactSubject($0.subject),
                        status: ResultFactStatus($0.status)
                    )
                },
                headline: result.headline.map(Int.init),
                decision: result.decision.map(ApprovalDecision.init)
            )
        }
    }
#endif
