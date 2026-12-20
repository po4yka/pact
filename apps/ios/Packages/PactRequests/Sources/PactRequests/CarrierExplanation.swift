// SPDX-License-Identifier: MPL-2.0

import Synchronization

/// The first send of each process shows the full carrier explanation
/// (docs/DESIGN.md §5.5). The mark is in memory only, and it survives the
/// end of a session.
public nonisolated final class CarrierExplanation: Sendable {
    /// The mark of this process.
    public static let process = CarrierExplanation()

    private let explained = Atomic(false)

    /// Creates an unmarked explanation. Tests use it.
    public init() {}

    /// True until the first send.
    public var isPending: Bool { !explained.load(ordering: .acquiring) }

    /// Records the first send.
    public func markExplained() {
        explained.store(true, ordering: .releasing)
    }
}
