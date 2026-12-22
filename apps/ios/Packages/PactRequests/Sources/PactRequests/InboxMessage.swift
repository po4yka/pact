// SPDX-License-Identifier: MPL-2.0

public import PactCoreFFI

/// A message above the rows of the inbox.
public nonisolated enum InboxMessage: Sendable, Equatable {
    /// The pasted text is not a Pact request or answer.
    case nothingUsable
    /// The session could not open the pasted message, and it ended.
    case couldNotOpen
    /// The session could not make the request, and it ended.
    case requestFailed
    /// The session returned a specific failure.
    case failed(ApprovalError)
    /// The live request or answer is no longer available.
    case expired
}
