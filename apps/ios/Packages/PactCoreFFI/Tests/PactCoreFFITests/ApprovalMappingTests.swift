// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreBindings
#if DEBUG && canImport(PactTrialRustFFI)
    import PactTrialBindings
#endif
import Testing

@testable import PactCoreFFI

@Suite struct ApprovalMappingTests {
    private let claim = PactCoreBindings.PaymentClaim(
        amount: "120.00\u{00A0}GEL",
        currencyCode: "GEL",
        payeeName: "Nino",
        paymentDetails: .bankAccount(grouped: "GE29 NB00 0000 0101 9049 17"),
        purpose: "Rent"
    )

    private func prepared(
        terms: PactCoreBindings.ReviewTerms,
        keyData: PactCoreBindings.KeyDataStatus = .current,
        trust: PactCoreBindings.TrustState = .verified
    ) -> PactCoreBindings.PreparedApproval {
        PactCoreBindings.PreparedApproval(
            operationId: PactCoreBindings.PreparedOperationId(bytes: Data([1, 2, 3])),
            requester: "Anna",
            requesterDevice: "Phone",
            requesterTrust: trust,
            terms: terms,
            freshness: .deferred,
            expiresAt: Date(timeIntervalSince1970: 1_000),
            keyData: keyData,
            permittedDecisions: [.approve, .decline],
            authorizationPrompts: 2,
            firstApprovalCommitted: true,
            trustedConfirmationRequired: false
        )
    }

    @Test func aClaimReviewKeepsTheStringsOfTheCore() {
        let review = ApprovalReview(
            prepared(terms: .claimConfirmation(claim: claim), trust: .changePending)
        )

        #expect(review.operationID == OperationID(bytes: Data([1, 2, 3])))
        #expect(review.requester == "Anna")
        #expect(review.requesterDevice == "Phone")
        #expect(review.requesterTrust == .changePending)
        #expect(
            review.terms
                == .claimConfirmation(
                    PaymentClaimText(
                        amount: "120.00\u{00A0}GEL",
                        currencyCode: "GEL",
                        payeeName: "Nino",
                        account: "GE29 NB00 0000 0101 9049 17",
                        purpose: "Rent"
                    )
                )
        )
        #expect(review.freshness == .deferred)
        #expect(review.expiresAt == Date(timeIntervalSince1970: 1_000))
        #expect(review.keyDataCurrent)
        #expect(review.permittedDecisions == [.approve, .decline])
        #expect(review.authorizationPrompts == 2)
        #expect(review.firstApprovalCommitted)
        #expect(!review.trustedConfirmationRequired)
    }

    @Test func aContactCheckWithStaleKeyDataIsNotCurrent() {
        let review = ApprovalReview(
            prepared(terms: .contactCheck, keyData: .notCurrent)
        )

        #expect(review.terms == .contactCheck)
        #expect(!review.keyDataCurrent)
    }

    @Test func theHeadlineIsTheIndexOfTheCore() {
        let result = PactCoreBindings.ApprovalResult(
            facts: [
                .init(subject: .contactLink(link: .verifiedInPerson), status: .confirmed),
                .init(subject: .responseOwner, status: .needsAttention),
                .init(subject: .keyData(status: .notCurrent), status: .failed),
            ],
            headline: 2,
            decision: nil
        )

        let outcome = ApprovalOutcome(result)

        #expect(outcome.headline == 2)
        #expect(outcome.decision == nil)
        #expect(
            outcome.facts == [
                ResultFact(subject: .contactLink(.verifiedInPerson), status: .confirmed),
                ResultFact(subject: .responseOwner, status: .needsAttention),
                ResultFact(subject: .keyData(current: false), status: .failed),
            ]
        )
    }

    @Test func aMissingHeadlineStaysMissing() {
        let outcome = ApprovalOutcome(
            PactCoreBindings.ApprovalResult(facts: [], headline: nil, decision: .decline)
        )

        #expect(outcome.headline == nil)
        #expect(outcome.decision == .decline)
    }

    @Test func theMeaningAndTheDelayKeepTheirValues() {
        let result = PactCoreBindings.ApprovalResult(
            facts: [
                .init(
                    subject: .meaning(intent: .claimConfirmation, decision: .approve),
                    status: .confirmed
                ),
                .init(
                    subject: .meaning(intent: .contactCheck, decision: nil),
                    status: .notChecked
                ),
                .init(
                    subject: .freshness(profile: .deferred, delaySeconds: 3_600),
                    status: .needsAttention
                ),
                .init(
                    subject: .freshness(profile: .interactive, delaySeconds: nil),
                    status: .confirmed
                ),
                .init(subject: .trustedDisplay, status: .confirmed),
            ],
            headline: 2,
            decision: .approve
        )

        let outcome = ApprovalOutcome(result)

        #expect(
            outcome.facts.map(\.subject) == [
                .meaning(intent: .claimConfirmation, decision: .approve),
                .meaning(intent: .contactCheck, decision: nil),
                .freshness(.deferred, delaySeconds: 3_600),
                .freshness(.interactive, delaySeconds: nil),
                .trustedDisplay,
            ]
        )
        #expect(
            outcome.facts.map(\.status) == [
                .confirmed, .notChecked, .needsAttention, .confirmed, .confirmed,
            ]
        )
    }

    @Test func theCoreHasNoReleaseCallYet() async {
        let review = ApprovalReview(
            prepared(terms: .contactCheck)
        )

        await #expect(throws: ApprovalError.unavailable) {
            try await RustPactCore().decide(
                review,
                decision: .approve,
                reason: { _ in "" },
                progress: { _ in }
            )
        }
        await #expect(throws: ApprovalError.unavailable) {
            try await UnavailableApprovalService().decide(
                review,
                decision: .decline,
                reason: { _ in "" },
                progress: { _ in }
            )
        }
    }

    #if DEBUG && canImport(PactTrialRustFFI)
        @Test func anIntroductionIsDistinctFromAnInPersonPairing() {
            #expect(RequesterTrust(TrialTrustState.remote) == .remote)
            #expect(RequesterTrust(TrialTrustState.introduced) == .introduced)
            #expect(RequesterTrust(TrialTrustState.verified) == .verified)
        }
    #endif

    @Test(arguments: [
        (PactCoreBindings.TrustState.verified, RequesterTrust.verified),
        (.unverified, .unverified),
        (.changePending, .changePending),
        (.stale, .stale),
        (.suspended, .suspended),
        (.revoked, .revoked),
        (.recoveryPending, .recoveryPending),
    ])
    func eachTrustStateOfTheCoreMapsToItsOwnCase(
        state: PactCoreBindings.TrustState,
        expected: RequesterTrust
    ) {
        #expect(
            ApprovalReview(prepared(terms: .contactCheck, trust: state)).requesterTrust == expected
        )
    }
}
