// SPDX-License-Identifier: MPL-2.0

public import Foundation
public import PactCoreFFI

/// A request failed. Keep authorization and uncertain commit outcomes distinct.
public nonisolated struct RequestFailure: Error, Sendable, Equatable {
    /// The reason when the session has more than an operation failure.
    public let reason: ApprovalError?

    /// Creates the failure.
    public init(_ reason: ApprovalError? = nil) { self.reason = reason }
}

/// The session behind the inbox: one paired contact and one operation at a
/// time, only in memory. The trial path of a debug build gives it
/// (ADR-038). A release build has none.
public protocol RequestSession: AnyObject, Sendable {
    /// True when the session has a paired contact.
    func hasContact() async -> Bool
    /// Signs a contact check for the contact and gives the request.
    func request() async throws(RequestFailure) -> Data
    /// Opens a request of the contact for the review of the user.
    func review(capsule: Data) async throws(RequestFailure) -> ApprovalReview
    /// Reads the answer of the contact to the request of this device.
    func accept(reply: Data) async throws(RequestFailure) -> ApprovalOutcome
    /// Authorizes and signs `decision` and gives the answer. It returns only
    /// after the core committed the decision.
    func decide(
        _ review: ApprovalReview,
        decision: ApprovalDecision,
        reason: @Sendable (AuthorizationStep) -> String,
        progress: @Sendable (AuthorizationStep) async -> Void
    ) async throws(ApprovalError) -> Data
    /// Ends the session at once. An open prompt is cancelled.
    func lock()
}

/// Passes the decision of the flow to the session and the result to the
/// inbox.
nonisolated struct InboxApprovalService: ApprovalService {
    let session: any RequestSession
    let onSigned: @MainActor @Sendable (Data) -> Void
    let onFailed: @MainActor @Sendable (ApprovalError, ApprovalDecision) async -> Void

    func decide(
        _ review: ApprovalReview,
        decision: ApprovalDecision,
        reason: @Sendable (AuthorizationStep) -> String,
        progress: @Sendable (AuthorizationStep) async -> Void
    ) async throws(ApprovalError) {
        do throws(ApprovalError) {
            let answer = try await session.decide(
                review,
                decision: decision,
                reason: reason,
                progress: progress
            )
            await onSigned(answer)
        } catch {
            await onFailed(error, decision)
            throw error
        }
    }
}
