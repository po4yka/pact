// SPDX-License-Identifier: MPL-2.0

import Foundation
@testable import PactCoreFFI
import PactDesign
import SwiftUI
import Testing

@testable import PactRequests

@Suite struct PresentationTests {
    private func outcome(_ facts: [ResultFact], decision: ApprovalDecision?) -> ApprovalOutcome {
        ApprovalOutcome(facts: facts, headline: nil, decision: decision)
    }

    private let confirmed = ResultFact(subject: .responseOwner, status: .confirmed)

    @Test func aDeviceRevocationIsNotAContactCheckInHistory() {
        #expect(JournalRecord.Status.revoked.title(for: .contactCheck) == nil)
        #expect(
            JournalRecord.Status.revoked.text(for: .contactCheck) == requestsText("Device revoked")
        )
        #expect(
            JournalRecord.Status.approved.title(for: .contactCheck) == requestsText("Contact check")
        )
        #expect(
            JournalRecord.Status.declined.title(for: .claimConfirmation)
                == requestsText("Payment request")
        )
    }

    #if DEBUG
        @Test(arguments: [
            ApprovalIntent.claimConfirmation, .actionApproval, .deviceAdmission, .deviceRevocation,
        ])
        func aRequestClosedByRevocationKeepsItsTypeWithoutTerms(_ intent: ApprovalIntent) {
            let status = JournalRecord.Status.revoked
            #expect(status.title(for: intent) == intent.title)
            #expect(
                status.text(for: intent)
                    == requestsText("Request cancelled because the contact’s device was revoked.")
            )
        }

        @Test func familyApprovalLabelsNameTheAction() {
            var action = FamilyAction()
            action.kind = .collectChild
            let first = sampleReview(terms: .family(action))
            action.kind = .handOverKeys
            let second = sampleReview(terms: .family(action))
            #expect(first.approveLabel == requestsText("Approve child pickup"))
            #expect(second.approveLabel == requestsText("Approve key handover"))
            #expect(first.terms.intent == .actionApproval)
            #expect(second.terms.intent == .actionApproval)
        }

        @Test func aDecisionOnAProposalIsNotAChangeOfTrust() {
            let admission = ResultFact(
                subject: .meaning(intent: .deviceAdmission, decision: .approve),
                status: .confirmed
            )
            let revocation = ResultFact(
                subject: .meaning(intent: .deviceRevocation, decision: .approve),
                status: .confirmed
            )
            let locale = Locale(identifier: "en")
            #expect(
                ResultPresentation.content(of: admission, locale: locale).label
                    == requestsText("The device approved the proposal. Pact did not add a device.")
            )
            #expect(
                ResultPresentation.content(of: revocation, locale: locale).label
                    == requestsText(
                        "The device approved the proposal. Pact did not revoke a device."
                    )
            )
            #expect(
                JournalRecord.Status.approved.title(for: .deviceRevocation)
                    == requestsText("Proposal to revoke a device")
            )
        }
    #endif

    @Test func laterEditsCannotChangeTheInputOfAPaymentSignature() {
        var draft = PaymentDraft()
        draft.amount = "120.00"
        let checked = ReviewedPayment(input: draft, terms: claimText)
        #expect(checked.reviewedInput(for: draft) == draft)
        draft.amount = "1200.00"
        #expect(checked.reviewedInput(for: draft) == nil)
        #expect(checked.input.amount == "120.00")
    }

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

    @Test func aDecisionSummaryNeedsAConfirmedMatchingFactAndNoWarning() {
        let answer = ResultFact(
            subject: .meaning(intent: .contactCheck, decision: .decline),
            status: .confirmed
        )
        let stale = ResultFact(subject: .keyData(current: false), status: .needsAttention)
        #expect(
            ResultPresentation.decisionSummary(for: outcome([answer], decision: .decline)) == answer
        )
        #expect(
            ResultPresentation.decisionSummary(for: outcome([answer], decision: .approve)) == nil
        )
        #expect(
            ResultPresentation.decisionSummary(for: outcome([answer, stale], decision: .decline))
                == nil
        )
        #expect(
            ResultPresentation.decisionSummary(for: outcome([confirmed], decision: .decline)) == nil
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

    @Test func aDeferredWarningShowsTheDelayAndClockDependency() {
        let locale = Locale(identifier: "en")
        let delayed = ResultFact(
            subject: .freshness(.deferred, delaySeconds: 10_800),
            status: .needsAttention
        )
        var label = ResultPresentation.content(of: delayed, locale: locale).label
        label.locale = locale
        #expect(ResultPresentation.role(of: delayed) == .attention)
        #expect(
            String(localized: label)
                == "The response came 3 hours after the request. Freshness depends on the clock of this device."
        )

        let missing = ResultFact(
            subject: .freshness(.deferred, delaySeconds: nil),
            status: .needsAttention
        )
        #expect(
            ResultPresentation.content(of: missing, locale: locale).label
                == requestsText("A fresh check is necessary")
        )
        let failed = ResultFact(subject: delayed.subject, status: .failed)
        #expect(
            ResultPresentation.content(of: failed, locale: locale).label
                == requestsText("The response is not to your current request")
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
        #expect(RequesterTrust.unverified.presentation == TrustStatePresentation.unverified.content)
        #expect(
            RequesterTrust.recoveryPending.presentation
                == TrustStatePresentation.recoveryPending.content
        )
        #expect(RequesterTrust.verified.presentation == TrustStatePresentation.verified.content)
        let remote = RequesterTrust.remote.presentation
        #expect(remote.role == .attention)
        #expect(remote.label == requestsText("Remote · Contact checks only"))
        let introduced = RequesterTrust.introduced.presentation
        #expect(introduced.role == .attention)
        #expect(
            introduced.label
                == requestsText(
                    "A linked phone introduced this contact. The keys were not compared in person."
                )
        )
    }

    @Test func theDeadlineTextUpdatesAtEachMinuteAndAtTheDeadline() {
        let start = Date(timeIntervalSince1970: 1_000)
        let end = start.addingTimeInterval(150)
        let updates = DeadlineText.updates(until: end, from: start)
        #expect(updates == [start.addingTimeInterval(30), start.addingTimeInterval(90), end])
        #expect(DeadlineText.updates(until: start, from: end).isEmpty)
    }

    @Test func theResultPlaysNoHapticWhenTheVaultTurnedHapticsOff() {
        let approved = outcome([confirmed], decision: .approve)
        let failed = outcome([ResultFact(subject: .responseOwner, status: .failed)], decision: nil)
        #expect(ResultPresentation.sensoryFeedback(for: approved, enabled: true) == .success)
        #expect(ResultPresentation.sensoryFeedback(for: failed, enabled: true) == .error)
        #expect(ResultPresentation.sensoryFeedback(for: approved, enabled: false) == nil)
        #expect(ResultPresentation.sensoryFeedback(for: failed, enabled: false) == nil)
    }

    private var utc: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC") ?? .gmt
        return calendar
    }

    @Test func aDeferredDeadlineShowsTheDateOnlyWhenItIsNotToday() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let english = Locale(identifier: "en")
        let today = String(
            localized: DeadlineText.deferredText(
                until: now.addingTimeInterval(6 * 3600),
                now: now,
                locale: english,
                calendar: utc
            )
        )
        let tomorrow = String(
            localized: DeadlineText.deferredText(
                until: now.addingTimeInterval(20 * 3600),
                now: now,
                locale: english,
                calendar: utc
            )
        )
        #expect(today.hasPrefix("Answer by"))
        #expect(!today.contains("2027"), "\(today)")
        #expect(!today.contains("Jan"), "\(today)")
        #expect(tomorrow.contains("Jan 16, 2027"), "\(tomorrow)")
        let expired = String(
            localized: DeadlineText.deferredText(
                until: now,
                now: now,
                locale: english,
                calendar: utc
            )
        )
        #expect(expired == String(localized: requestsText("The request expired")))
    }

    @Test func theDeferredDeadlineTextUpdatesAtTheStartOfItsDayAndAtTheDeadline() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let tomorrow = now.addingTimeInterval(20 * 3600)
        let midnight = Date(timeIntervalSince1970: 1_800_057_600)
        #expect(
            DeadlineText.deferredUpdates(until: tomorrow, from: now, calendar: utc)
                == [midnight, tomorrow]
        )
        let later = now.addingTimeInterval(3600)
        #expect(DeadlineText.deferredUpdates(until: later, from: now, calendar: utc) == [later])
        #expect(DeadlineText.deferredUpdates(until: now, from: later, calendar: utc).isEmpty)
    }

    @Test func aFailureDoesNotOfferReviewAgainAfterTheDeadline() {
        let now = Date(timeIntervalSince1970: 1_000)
        let deadline = now.addingTimeInterval(90)
        #expect(RequestFlowView.failureUpdates(until: deadline, from: now) == [deadline])
        #expect(RequestFlowView.failureUpdates(until: now, from: deadline).isEmpty)
    }
}

extension PresentationTests {
    #if DEBUG
        @Test(
            arguments: [
                ApprovalIntent.contactCheck, .claimConfirmation, .actionApproval, .deviceAdmission,
                .deviceRevocation,
            ],
            [ApprovalDecision.approve, .decline]
        )
        func theSummaryKeepsTheExactIntent(_ intent: ApprovalIntent, _ decision: ApprovalDecision) {
            let fact = ResultFact(
                subject: .meaning(intent: intent, decision: decision),
                status: .confirmed
            )
            let result = outcome([confirmed, fact], decision: decision)
            #expect(ResultPresentation.decisionSummary(for: result) == fact)
        }
    #endif
}

@Suite struct RequestInputTests {
    @Test func paymentExamplesUseTheLocalDecimalSeparator() throws {
        for (language, amount) in [("en", "1200.50"), ("ru", "1200,50")] {
            var example = try #require(PaymentField.amount.hint)
            var account = try #require(PaymentField.account.hint)
            example.locale = Locale(identifier: language)
            account.locale = example.locale
            #expect(String(localized: example).contains(amount))
            #expect(String(localized: account).contains("34"))
        }
    }

    @Test func eachInvalidPaymentFieldHasDistinctAdviceInBothLanguages() {
        let fields: [PaymentField] = [.amount, .currency, .beneficiary, .account, .purpose]
        for language in ["en", "ru"] {
            let messages = fields.map { field in
                var text = field.correction
                text.locale = Locale(identifier: language)
                return String(localized: text)
            }
            #expect(Set(messages).count == fields.count)
            #expect(messages.allSatisfy { !$0.isEmpty })
        }
    }

    #if DEBUG
        @Test func archiveEntryKeepsDisplaySeparatorsOutOfTheSubmittedKey() {
            let key = String(repeating: "0a23b45f", count: 8)
            #expect(ArchiveKeyEntry.canSubmit(key))
            let grouped = ArchiveKeyEntry.grouped(key)
            #expect(grouped.split(separator: " ").count == 8)
            #expect(ArchiveKeyEntry.compact(grouped) == key)
            #expect(ArchiveKeyEntry.compact(" \(grouped)\n") == key)
            for invalid in [
                grouped, String(key.dropLast()), key + "f", key.uppercased(),
                String(key.dropLast()) + "g", String(key.dropLast(2)) + "а",
            ] {
                #expect(!ArchiveKeyEntry.canSubmit(invalid))
            }
        }

        @Test func theTimeOfAnActionIsUTCTextAndShowsTheLocalDay() throws {
            let date = try #require(ActionTime.date("2030-04-15 22:30"))
            #expect(ActionTime.text(date) == "2030-04-15 22:30")
            #expect(ActionTime.date("2030-02-30 22:30") == nil)
            #expect(ActionTime.date("tomorrow") == nil)
            let zone = try #require(TimeZone(identifier: "Asia/Tbilisi"))
            let local = try #require(
                ActionTime.local(
                    "2030-04-15 22:30",
                    locale: Locale(identifier: "en_GB"),
                    timeZone: zone
                )
            )
            #expect(local.contains("Tuesday"))
            #expect(local.contains("16 April 2030"))
            #expect(local.contains("02:30"))
        }

        @Test func remoteInputLimitCountsBytesWithoutChangingTheCode() {
            #expect(!RemotePanel.codeTooLong(String(repeating: "a", count: 256)))
            #expect(RemotePanel.codeTooLong(String(repeating: "a", count: 257)))
            #expect(RemotePanel.codeTooLong(String(repeating: "я", count: 129)))
        }
    #endif
}

@Suite struct HistoryLookupTests {
    @Test func aHistoryLookupRequiresOneIncomingRecordWithTheExactLocalKey() {
        func record(_ key: UInt8, incoming: Bool = true) -> JournalRecord {
            JournalRecord(
                historyRef: Data([key]),
                relationship: Data([2]),
                device: "Phone",
                fingerprint: "A",
                incoming: incoming,
                created: Date(timeIntervalSince1970: 100),
                status: .declined,
                intent: .contactCheck,
                extra: nil,
                payment: nil,
                remote: nil
            )
        }
        let lookup = HistoryLookup(reference: Data([1]))
        #expect(lookup.match(in: [record(2), record(1)])?.historyRef == Data([1]))
        #expect(lookup.match(in: [record(1), record(1)]) == nil)
        #expect(lookup.match(in: [record(1, incoming: false)]) == nil)
        #expect(HistoryLookup(reference: nil).match(in: [record(2)]) == nil)
    }
}
