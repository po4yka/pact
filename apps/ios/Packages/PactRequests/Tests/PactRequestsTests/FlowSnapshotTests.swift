// SPDX-License-Identifier: MPL-2.0

@testable import PactCoreFFI
import SnapshotTesting
import SwiftUI
import Testing

@testable import PactRequests

/// Snapshot tests of the failures, the progress, the committed answer, and
/// the result.
@MainActor
@Suite struct FlowSnapshotTests {
    private static let failures: [(String, ApprovalError)] = [
        ("cancelled", .cancelled),
        ("timed-out", .timedOut),
        ("authentication-failed", .authenticationFailed),
        ("locked-out", .lockedOut),
        ("unavailable", .authorizationUnavailable),
        ("expired", .expired),
        ("internal", .internalFailure),
        ("outcome-unknown", .outcomeUnknown),
        ("service-unavailable", .unavailable),
    ]

    @Test(arguments: SnapshotVariant.appearances)
    func eachFailure(variant: SnapshotVariant) {
        for (name, error) in Self.failures {
            let screen = NavigationStack {
                DecisionFailureView(
                    error: error,
                    deadlineValid: true,
                    hasHistory: error == .outcomeUnknown,
                    onReviewAgain: {},
                    onDone: {}
                )
            }
            assertScreen(screen, variant, named: "failure-\(name)")
        }
    }

    @Test(arguments: [SnapshotVariant.light, .russianLight])
    func aFailureWithAnExpiredDeadlineHasNoAction(variant: SnapshotVariant) {
        let screen = NavigationStack {
            DecisionFailureView(
                error: .cancelled,
                deadlineValid: false,
                onReviewAgain: {},
                onDone: {}
            )
        }
        assertScreen(screen, variant, named: "failure-no-action")
    }

    @Test(arguments: SnapshotVariant.appearances + [.russianLight])
    func theProgress(variant: SnapshotVariant) {
        let screen = NavigationStack {
            VStack {
                AuthorizationProgressView(
                    step: AuthorizationStep(position: 2, total: 2),
                    isCommitting: false
                )
                AuthorizationProgressView(step: nil, isCommitting: false)
                AuthorizationProgressView(step: nil, isCommitting: true)
            }
        }
        assertScreen(screen, variant, named: "progress")
    }

    @Test(arguments: SnapshotVariant.appearances + [.russianLight])
    func theCommittedAnswer(variant: SnapshotVariant) {
        for (name, decision) in [("approved", ApprovalDecision.approve), ("declined", .decline)] {
            let screen = NavigationStack {
                AnswerCommittedView(review: sampleReview(), decision: decision, onDone: {})
            }
            assertScreen(screen, variant, named: "committed-\(name)")
        }
    }
}

@MainActor
@Suite struct ResultSnapshotTests {
    private func result(_ outcome: ApprovalOutcome) -> some View {
        NavigationStack { ResultScreen(outcome: outcome) }
    }

    private let allConfirmed = ApprovalOutcome(
        facts: [
            ResultFact(subject: .contactLink(.verifiedInPerson), status: .confirmed),
            ResultFact(subject: .responseOwner, status: .confirmed),
            ResultFact(
                subject: .meaning(intent: .claimConfirmation, decision: .approve),
                status: .confirmed
            ),
            ResultFact(subject: .freshness(.interactive, delaySeconds: nil), status: .confirmed),
            ResultFact(subject: .keyData(current: true), status: .confirmed),
        ],
        headline: nil,
        decision: .approve
    )

    private let attention = ApprovalOutcome(
        facts: [
            ResultFact(subject: .contactLink(.notVerified), status: .needsAttention),
            ResultFact(subject: .responseOwner, status: .confirmed),
            ResultFact(
                subject: .meaning(intent: .contactCheck, decision: .approve),
                status: .confirmed
            ),
            ResultFact(subject: .freshness(.interactive, delaySeconds: nil), status: .confirmed),
            ResultFact(subject: .keyData(current: false), status: .needsAttention),
            ResultFact(subject: .trustedDisplay, status: .confirmed),
        ],
        headline: 0,
        decision: .approve
    )

    private let rejected = ApprovalOutcome(
        facts: [
            ResultFact(subject: .contactLink(.verifiedInPerson), status: .confirmed),
            ResultFact(subject: .responseOwner, status: .failed),
            ResultFact(
                subject: .meaning(intent: .claimConfirmation, decision: nil),
                status: .failed
            ),
            ResultFact(subject: .freshness(.interactive, delaySeconds: nil), status: .failed),
        ],
        headline: 1,
        decision: nil
    )

    private let deferred = ApprovalOutcome(
        facts: [
            ResultFact(subject: .contactLink(.verifiedInPerson), status: .confirmed),
            ResultFact(subject: .responseOwner, status: .confirmed),
            ResultFact(
                subject: .meaning(intent: .claimConfirmation, decision: .approve),
                status: .confirmed
            ),
            ResultFact(
                subject: .freshness(.deferred, delaySeconds: 3 * 3600 + 25 * 60),
                status: .confirmed
            ),
            ResultFact(subject: .keyData(current: true), status: .confirmed),
        ],
        headline: nil,
        decision: .approve
    )

    private let declined = ApprovalOutcome(
        facts: [
            ResultFact(subject: .contactLink(.verifiedInPerson), status: .confirmed),
            ResultFact(subject: .responseOwner, status: .confirmed),
            ResultFact(
                subject: .meaning(intent: .claimConfirmation, decision: .decline),
                status: .confirmed
            ),
            ResultFact(subject: .freshness(.interactive, delaySeconds: nil), status: .confirmed),
        ],
        headline: 2,
        decision: .decline
    )

    @Test(arguments: SnapshotVariant.appearances + [.russianLight])
    func theResultNamesTheContactAndTheRequest(variant: SnapshotVariant) {
        let screen = NavigationStack {
            ResultScreen(
                outcome: allConfirmed,
                contact: SavedContact(
                    id: Data([1]),
                    name: "Peer iPhone",
                    fingerprint: "1234 5678",
                    localAlias: "Boris"
                ),
                terms: .claimConfirmation(claimText)
            )
        }
        assertScreen(screen, variant, named: "result-request")
    }

    @Test(arguments: SnapshotVariant.all)
    func allFactsConfirmed(variant: SnapshotVariant) {
        assertScreen(result(allConfirmed), variant, named: "result-confirmed")
    }

    @Test(arguments: SnapshotVariant.all)
    func aFactThatNeedsAttention(variant: SnapshotVariant) {
        assertScreen(result(attention), variant, named: "result-attention")
    }

    @Test(arguments: SnapshotVariant.all)
    func aRejectedResponse(variant: SnapshotVariant) {
        assertScreen(result(rejected), variant, named: "result-rejected")
    }

    @Test(arguments: SnapshotVariant.appearances + [.russianLight])
    func aDeferredResponseWithADelay(variant: SnapshotVariant) {
        assertScreen(result(deferred), variant, named: "result-deferred")
    }

    @Test(arguments: SnapshotVariant.all)
    func aDeclinedRequest(variant: SnapshotVariant) {
        assertScreen(result(declined), variant, named: "result-declined")
    }
}
