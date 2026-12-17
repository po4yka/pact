// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import PactDesign
import Testing

@testable import PactRequests

@Suite struct PresentationTests {
    private func outcome(_ facts: [ResultFact], decision: ApprovalDecision?) -> ApprovalOutcome {
        ApprovalOutcome(facts: facts, headline: nil, decision: decision)
    }

    private let confirmed = ResultFact(subject: .responseOwner, status: .confirmed)

    @Test func voiceOverReadsTheAmountWithTheNameOfItsCurrency() {
        let spoken = TermsSection.spokenAmount(claimText, locale: Locale(identifier: "en"))
        #expect(spoken.hasPrefix("120.00\u{00A0}"))
        #expect(!spoken.hasSuffix("GEL"))
        #expect(spoken.localizedCaseInsensitiveContains("lari"))
    }

    @Test func anUnknownCurrencyCodeKeepsTheTextOfRust() {
        let claim = PaymentClaimText(
            amount: "5.00\u{00A0}ZZZ",
            currencyCode: "ZZZ",
            payeeName: "-",
            account: "-",
            purpose: "-"
        )
        #expect(TermsSection.spokenAmount(claim, locale: Locale(identifier: "en")) == claim.amount)
    }

    @Test func theInputProtectionIsOneSecond() {
        #expect(confirmationInputProtection == .seconds(1))
    }

    @Test func aPassedDeadlineSaysThatTheRequestExpired() {
        let now = Date(timeIntervalSince1970: 100)
        let expired = String(
            localized: DeadlineText.interactiveText(until: now, now: now)
        )
        let open = String(
            localized: DeadlineText.interactiveText(until: now.addingTimeInterval(1), now: now)
        )
        #expect(expired == String(localized: requestsText("The request expired")))
        #expect(open != expired)
    }

    @Test func theDeadlineCountsWholeMinutes() {
        let now = Date(timeIntervalSince1970: 0)
        #expect(DeadlineText.minutesRemaining(until: now.addingTimeInterval(59), now: now) == 0)
        #expect(DeadlineText.minutesRemaining(until: now.addingTimeInterval(60), now: now) == 1)
        #expect(DeadlineText.minutesRemaining(until: now.addingTimeInterval(899), now: now) == 14)
        #expect(DeadlineText.minutesRemaining(until: now.addingTimeInterval(-5), now: now) == 0)
    }

    @Test func aSuccessNeedsAnApprovalAndNoProblem() {
        #expect(
            ResultPresentation.feedback(for: outcome([confirmed], decision: .approve)) == .success
        )
        #expect(
            ResultPresentation.feedback(for: outcome([confirmed], decision: .decline)) == .warning
        )
    }

    @Test func aProblemOutranksAnApproval() {
        let attention = ResultFact(subject: .keyData(current: false), status: .needsAttention)
        let failed = ResultFact(subject: .responseOwner, status: .failed)
        #expect(
            ResultPresentation.feedback(for: outcome([confirmed, attention], decision: .approve))
                == .warning
        )
        #expect(
            ResultPresentation.feedback(for: outcome([attention, failed], decision: .approve))
                == .error
        )
    }

    @Test func aDeclineIsNeverVerified() {
        let decline = ResultFact(
            subject: .meaning(intent: .claimConfirmation, decision: .decline),
            status: .confirmed
        )
        let approve = ResultFact(
            subject: .meaning(intent: .claimConfirmation, decision: .approve),
            status: .confirmed
        )
        #expect(ResultPresentation.role(of: decline) == .neutral)
        #expect(ResultPresentation.role(of: approve) == .verified)
        #expect(
            ResultPresentation.role(of: ResultFact(subject: .responseOwner, status: .notChecked))
                == .neutral
        )
    }

    @Test func eachTrustStateHasItsPresentation() {
        #expect(RequesterTrust.unverified.presentation == .unverified)
        #expect(RequesterTrust.recoveryPending.presentation == .recoveryPending)
    }

    @Test func theDeadlineTextUpdatesAtEachMinuteAndAtTheDeadline() {
        let start = Date(timeIntervalSince1970: 1_000)
        let end = start.addingTimeInterval(150)
        let updates = DeadlineText.updates(until: end, from: start)
        #expect(updates == [start.addingTimeInterval(30), start.addingTimeInterval(90), end])
        #expect(DeadlineText.updates(until: start, from: end).isEmpty)
    }
}
