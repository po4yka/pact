// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI

/// The deadline of a request of this device. The core signs a fixed window from the whole second that the
/// journal keeps, but the journal does not say which window a restored request has.
struct SentDeadline: Equatable {
    let expiresAt: Date
    let freshness: ApprovalFreshness

    private static let interactive: TimeInterval = 5 * 60
    private static let deferred: TimeInterval = 24 * 60 * 60
    /// A request can expire between the read of the journal and the read of the clock.
    private static let readTime: TimeInterval = 30

    init(created: Date, freshness: ApprovalFreshness) {
        let window = freshness == .deferred ? Self.deferred : Self.interactive
        let start = Date(timeIntervalSince1970: created.timeIntervalSince1970.rounded(.down))
        expiresAt = start.addingTimeInterval(window)
        self.freshness = freshness
    }

    /// The deadline of a request of the contact. It is also the deadline of the answer.
    init(_ review: ApprovalReview) {
        expiresAt = review.expiresAt
        freshness = review.freshness
    }

    /// The deadline of a restored request that still waits. `known` is the window when this
    /// process sent it. Without it, a wait longer than the short window shows the long one.
    init?(restored record: JournalRecord, known: ApprovalFreshness?, now: Date = .now) {
        if let known {
            self.init(created: record.created, freshness: known)
        } else if ![.contactCheck, .claimConfirmation, .detailsConfirmation, .paymentOpinion]
            .contains(record.intent)
        {
            self.init(created: record.created, freshness: .interactive)
        } else if now.timeIntervalSince(record.created) > Self.interactive + Self.readTime {
            self.init(created: record.created, freshness: .deferred)
        } else {
            return nil
        }
    }
}
