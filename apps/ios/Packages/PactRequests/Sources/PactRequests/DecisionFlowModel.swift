// SPDX-License-Identifier: MPL-2.0

import Foundation
public import Observation
public import PactCoreFFI

/// The state of the flow from the review of a request to the committed
/// answer.
public nonisolated enum DecisionFlowState: Sendable, Equatable {
    /// The user reads the request.
    case reviewing
    /// The confirmation sheet for an approval is open.
    case confirming
    /// The service waits for a system prompt. The step is `nil` before the
    /// first prompt.
    case authorizing(AuthorizationStep?)
    /// The service commits the answer.
    case committing
    /// The service committed the decision durably.
    case committed(ApprovalDecision)
    /// The decision did not commit.
    case failed(ApprovalError)
}

/// Runs one decision about a reviewed request.
///
/// An approval first asks for a confirmation. A decline goes straight to the
/// service. The service gets only the review and the decision. A timer never
/// decides.
@Observable
public final class DecisionFlowModel {
    /// The request under review. Only the key of an approval changes.
    public private(set) var review: ApprovalReview
    /// The current state of the flow.
    public private(set) var state: DecisionFlowState = .reviewing
    /// `true` after the platform saw a sign that a caller guides the user.
    private(set) var callerAdvice = false

    /// `true` if the user can approve with the ordinary key instead of the biometric key that
    /// the contact stored (ADR-054): the biometric key cannot sign, or it failed for this request.
    let offersOrdinaryKey: Bool

    @ObservationIgnored private let service: any ApprovalService
    @ObservationIgnored private let storedKey: ApprovalBiometricKey

    /// Creates the flow for `review`. The reason of each system prompt names
    /// the decision of the user (``ApprovalPromptReason``). `biometricFailed` is `true` after the
    /// biometric key gave no signature for this request.
    public init(
        review: ApprovalReview,
        service: any ApprovalService,
        biometricFailed: Bool = false
    ) {
        self.review = review
        self.service = service
        storedKey = review.biometricKey
        offersOrdinaryKey =
            review.permittedDecisions.contains(.approve)
            && (review.biometricKey.problem != nil
                || (biometricFailed && review.biometricKey == .ready))
    }

    /// Asks for the caller sign for a payment claim that permits an approval.
    /// The answer changes no decision and delays none. Advice on screen stays:
    /// a later check without the sign does not remove it.
    func lookForCaller(_ check: (() async -> Bool)?) async {
        guard case .claimConfirmation = review.terms,
            review.permittedDecisions.contains(.approve),
            !callerAdvice,
            let check
        else { return }
        if await check() { callerAdvice = true }
    }

    /// Expiration ends an idle review, never an authorization or a commit.
    func expireIfNeeded(at now: Date) {
        guard now >= review.expiresAt, state == .reviewing || state == .confirming else { return }
        state = .failed(.expired)
    }

    /// Opens the confirmation of an approval. It does nothing when the
    /// review does not permit an approval.
    public func requestApproval() {
        expireIfNeeded(at: .now)
        guard state == .reviewing, review.permittedDecisions.contains(.approve),
            review.biometricKey.problem == nil
        else {
            return
        }
        state = .confirming
    }

    /// Opens the confirmation of an approval with the ordinary key, which says that the contact
    /// sees it. It does nothing while the biometric key can be used.
    public func requestOrdinaryApproval() {
        expireIfNeeded(at: .now)
        guard state == .reviewing, offersOrdinaryKey else { return }
        review.biometricKey = .skipped
        state = .confirming
    }

    /// Closes the confirmation and goes back to the review.
    public func cancelConfirmation() {
        guard state == .confirming else { return }
        review.biometricKey = storedKey
        state = .reviewing
    }

    /// Commits the approval after the confirmation.
    public func confirmApproval() async {
        expireIfNeeded(at: .now)
        guard state == .confirming else { return }
        state = .authorizing(nil)
        await run(.approve)
    }

    /// Commits a decline. It has no confirmation.
    public func decline() async {
        expireIfNeeded(at: .now)
        guard state == .reviewing, review.permittedDecisions.contains(.decline) else {
            return
        }
        state = .authorizing(nil)
        await run(.decline)
    }

    /// Goes back to the review after a failure. The service sent no answer.
    public func dismissFailure() {
        guard case .failed = state else { return }
        review.biometricKey = storedKey
        state = .reviewing
    }

    private func run(_ decision: ApprovalDecision) async {
        do throws(ApprovalError) {
            try await service.decide(
                review,
                decision: decision,
                reason: { [terms = review.terms] in
                    ApprovalPromptReason.text(for: decision, step: $0, terms: terms)
                },
                progress: { [weak self] step in await self?.showStep(step) }
            )
            state = .committed(decision)
        } catch {
            state = .failed(error)
        }
    }

    private func showStep(_ step: AuthorizationStep) {
        switch state {
        case .authorizing, .committing: state = .authorizing(step)
        case .reviewing, .confirming, .committed, .failed: break
        }
    }
}

extension ApprovalError {
    /// A failure of the prompt or of the key, not of the request or of its deadline.
    var stopsTheKey: Bool {
        switch self {
        case .cancelled, .timedOut, .authenticationFailed, .lockedOut, .authorizationUnavailable,
            .biometricKeyEnded:
            true
        case .expired, .notOpen, .internalFailure, .outcomeUnknown, .unavailable: false
        }
    }
}
