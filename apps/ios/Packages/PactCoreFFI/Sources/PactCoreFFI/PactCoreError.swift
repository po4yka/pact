// SPDX-License-Identifier: MPL-2.0

/// The typed error of each call into the Rust core
/// (docs/ARCHITECTURE.md §15.6).
///
/// A case has no associated value, so a log of the error cannot contain
/// request data. An error is always a rejection: no caller reacts to it with
/// a weaker operation (INVARIANTS.md, invariant 3).
public enum PactCoreError: Error, Sendable, Equatable, CaseIterable {
    case unsupportedCapability
    case locked
    case cancelled
    case invalidEvidence
    case staleState
    case storageFailure
    case malformedInput
    case internalFailure
    /// The commit succeeded, but a later step failed. The next open shows
    /// the current state.
    case outcomeUnknown
}
