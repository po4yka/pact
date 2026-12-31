// SPDX-License-Identifier: MPL-2.0

internal import PactCoreBindings

extension RustPactCore: ApprovalService {
    /// The core has no release call for decisions yet, so it fails closed.
    public func decide(
        _ review: ApprovalReview,
        decision: ApprovalDecision,
        reason: @Sendable (AuthorizationStep) -> String,
        progress: @Sendable (AuthorizationStep) async -> Void
    ) async throws(ApprovalError) {
        throw .unavailable
    }
}

extension ApprovalReview {
    /// Maps a prepared approval of the core.
    init(_ approval: PactCoreBindings.PreparedApproval) {
        let keyDataCurrent: Bool
        switch approval.keyData {
        case .current: keyDataCurrent = true
        case .notCurrent: keyDataCurrent = false
        }
        self.init(
            operationID: OperationID(bytes: approval.operationId.bytes),
            requester: approval.requester,
            requesterDevice: approval.requesterDevice,
            requesterTrust: RequesterTrust(approval.requesterTrust),
            terms: ApprovalTerms(approval.terms),
            freshness: ApprovalFreshness(approval.freshness),
            expiresAt: approval.expiresAt,
            keyDataCurrent: keyDataCurrent,
            permittedDecisions: approval.permittedDecisions.map(ApprovalDecision.init),
            authorizationPrompts: Int(approval.authorizationPrompts),
            firstApprovalCommitted: approval.firstApprovalCommitted,
            trustedConfirmationRequired: approval.trustedConfirmationRequired
        )
    }
}

extension RequesterTrust {
    init(_ state: PactCoreBindings.TrustState) {
        switch state {
        case .verified: self = .verified
        case .unverified: self = .unverified
        case .changePending: self = .changePending
        case .stale: self = .stale
        case .suspended: self = .suspended
        case .revoked: self = .revoked
        case .recoveryPending: self = .recoveryPending
        }
    }
}

extension ApprovalTerms {
    init(_ terms: PactCoreBindings.ReviewTerms) {
        switch terms {
        case .contactCheck:
            self = .contactCheck
        case .claimConfirmation(let claim):
            self = .claimConfirmation(PaymentClaimText(claim))
        case .detailsConfirmation(.phoneNumber(let number)):
            self = .detailsConfirmation(.phoneNumber(number))
        case .detailsConfirmation(.bankAccount(let grouped)):
            self = .detailsConfirmation(.bankAccount(grouped))
        case .paymentOpinion(let claim, let claimedRequester):
            self = .paymentOpinion(
                PaymentOpinionText(
                    payment: PaymentClaimText(claim),
                    claimedRequester: claimedRequester
                )
            )
        }
    }
}

extension PaymentClaimText {
    fileprivate init(_ claim: PactCoreBindings.PaymentClaim) {
        let account: String
        switch claim.paymentDetails {
        case .bankAccount(let grouped): account = grouped
        }
        self.init(
            amount: claim.amount,
            currencyCode: claim.currencyCode,
            payeeName: claim.payeeName,
            account: account,
            purpose: claim.purpose
        )
    }
}

extension ApprovalDecision {
    init(_ decision: PactCoreBindings.Decision) {
        switch decision {
        case .approve: self = .approve
        case .decline: self = .decline
        }
    }
}

extension ApprovalFreshness {
    init(_ profile: PactCoreBindings.FreshnessProfile) {
        switch profile {
        case .interactive: self = .interactive
        case .deferred: self = .deferred
        }
    }
}

extension ApprovalIntent {
    init(_ kind: PactCoreBindings.IntentKind) {
        switch kind {
        case .contactCheck: self = .contactCheck
        case .claimConfirmation: self = .claimConfirmation
        case .detailsConfirmation: self = .detailsConfirmation
        case .paymentOpinion: self = .paymentOpinion
        }
    }
}

extension RequesterLink {
    init(_ link: PactCoreBindings.ContactLink) {
        switch link {
        case .verifiedInPerson: self = .verifiedInPerson
        case .notVerified: self = .notVerified
        }
    }
}

extension ResultFactStatus {
    init(_ status: PactCoreBindings.FactStatus) {
        switch status {
        case .confirmed: self = .confirmed
        case .needsAttention: self = .needsAttention
        case .failed: self = .failed
        case .notChecked: self = .notChecked
        }
    }
}

extension ResultFactSubject {
    init(_ subject: PactCoreBindings.FactSubject) {
        switch subject {
        case .contactLink(let link):
            self = .contactLink(RequesterLink(link))
        case .responseOwner:
            self = .responseOwner
        case .meaning(let intent, let decision):
            self = .meaning(
                intent: ApprovalIntent(intent),
                decision: decision.map(ApprovalDecision.init)
            )
        case .freshness(let profile, let delaySeconds):
            self = .freshness(ApprovalFreshness(profile), delaySeconds: delaySeconds)
        case .keyData(let status):
            switch status {
            case .current: self = .keyData(current: true)
            case .notCurrent: self = .keyData(current: false)
            }
        case .trustedDisplay:
            self = .trustedDisplay
        }
    }
}

extension ResultFact {
    init(_ fact: PactCoreBindings.ResultFact) {
        self.init(
            subject: ResultFactSubject(fact.subject),
            status: ResultFactStatus(fact.status)
        )
    }
}

extension ApprovalOutcome {
    /// Maps the result of a response of the core.
    init(_ result: PactCoreBindings.ApprovalResult) {
        self.init(
            facts: result.facts.map(ResultFact.init),
            headline: result.headline.map { Int($0) },
            decision: result.decision.map(ApprovalDecision.init)
        )
    }
}

extension PaymentDraft {
    private var coreDraft: PactCoreBindings.PaymentDraft {
        PactCoreBindings.PaymentDraft(
            amount: amount,
            currency: currency,
            beneficiary: beneficiary,
            account: account,
            purpose: purpose
        )
    }

    /// Identifies an invalid field without returning the rejected input.
    public func invalidField() async throws(PactCoreError) -> PaymentField? {
        try await BlockingCall<PaymentField?>().run(on: CoreQueues.information) {
            () throws(PactCoreError) in
            try callCore {
                switch try PactCoreBindings.invalidPaymentField(draft: coreDraft) {
                case .amount: PaymentField.amount
                case .currency: PaymentField.currency
                case .beneficiary: PaymentField.beneficiary
                case .account: PaymentField.account
                case .purpose: PaymentField.purpose
                case nil: nil
                }
            }
        }
    }

    /// Checks the release policy and previews a draft locally. The preview
    /// has neither a signing key nor an operation token.
    public func localPreview() async throws(PactCoreError) -> PaymentClaimText {
        try await BlockingCall<PaymentClaimText>().run(on: CoreQueues.information) {
            () throws(PactCoreError) in
            try callCore {
                let policy = try PactCoreBindings.releaseApprovalPolicy()
                guard !policy.canExchange, !policy.blockingProfiles.isEmpty else {
                    throw PactCoreError.unsupportedCapability
                }
                let claim = try PactCoreBindings.paymentPreview(draft: coreDraft)
                let terms = ApprovalTerms(
                    PactCoreBindings.ReviewTerms.claimConfirmation(claim: claim)
                )
                guard case .claimConfirmation(let text) = terms else {
                    throw PactCoreError.internalFailure
                }
                return text
            }
        }
    }
}
