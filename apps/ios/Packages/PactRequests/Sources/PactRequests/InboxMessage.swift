// SPDX-License-Identifier: MPL-2.0

import Foundation
public import PactCoreFFI

/// A message above the rows of the inbox.
public nonisolated enum InboxMessage: Sendable, Equatable {
    /// The pasted text is not a Pact request or answer.
    case nothingUsable
    /// The session could not open the pasted message. A session without a journal ended.
    case couldNotOpen
    /// The session could not make the request. A session without a journal ended.
    case requestFailed
    /// The session returned a specific failure.
    case failed(ApprovalError)
    /// The live request or answer is no longer available.
    case expired
}

extension InboxMessage {
    /// `selected` is true for a contact of the journal, whose session stays open.
    func text(contact label: String, selected: Bool) -> LocalizedStringResource {
        switch self {
        case .failed(let failure): failure.journalMessage
        case .expired:
            requestsText(
                "The request or answer is no longer available. If you still need it, start a new request or ask for one."
            )
        case .nothingUsable:
            requestsText(
                "The clipboard has no Pact request or answer. If it is a revocation code, use the paste button under “Lost device” in Contacts."
            )
        case .couldNotOpen where selected:
            requestsText(
                "Pact could not open this message. Check the selected contact and the message."
            )
        case .requestFailed where selected:
            requestsText(
                "Pact could not make the request. Check the selected contact and its open requests."
            )
        case .couldNotOpen:
            requestsText("Pact could not open this message. The session with \(label) ended.")
        case .requestFailed:
            requestsText("Pact could not make the request. The session with \(label) ended.")
        }
    }
}

#if DEBUG
    var replyWindowWarning: LocalizedStringResource {
        requestsText(
            "The request stays open for up to 24 hours instead of 5 minutes. After a restart, the time check depends on the device clock."
        )
    }
#endif
