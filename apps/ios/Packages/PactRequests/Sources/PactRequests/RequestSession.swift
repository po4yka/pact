// SPDX-License-Identifier: MPL-2.0

public import Foundation
public import PactCoreFFI

/// A request call of the session failed. The inbox shows one message for
/// each kind, so the failure has no detail. The session usually ended.
public nonisolated struct RequestFailure: Error, Sendable, Equatable {
    /// Creates the failure.
    public init() {}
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
