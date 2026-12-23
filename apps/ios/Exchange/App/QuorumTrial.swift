// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import Foundation
import SwiftUI

nonisolated enum Role: CaseIterable, Sendable {
    case collector
    case voter
    case relay
    case reader

    var copyOutNotice: LocalizedStringKey {
        switch self {
        case .collector:
            "Copy the “out” file to Collector before the next operation. Pact cannot confirm delivery or recall a copy."
        case .voter:
            "Copy the “out” file to Voter before the next operation. Pact cannot confirm delivery or recall a copy."
        case .relay:
            "Copy the “out” file to Relay before the next operation. Pact cannot confirm delivery or recall a copy."
        case .reader:
            "Copy the “out” file to Reader before the next operation. Pact cannot confirm delivery or recall a copy."
        }
    }

    var name: String {
        switch self {
        case .collector: String(localized: "Collector")
        case .voter: String(localized: "Voter")
        case .relay: String(localized: "Relay")
        case .reader: String(localized: "Reader")
        }
    }

    var binding: QuorumRole {
        switch self {
        case .collector: .collector
        case .voter: .voter
        case .relay: .relay
        case .reader: .reader
        }
    }
}

nonisolated enum Scope: CaseIterable, Sendable {
    case identity
    case relationship

    var name: String {
        switch self {
        case .identity: String(localized: "Whole test identity")
        case .relationship: String(localized: "Relationship with Relay")
        }
    }

    var binding: QuorumScope {
        switch self {
        case .identity: .identity
        case .relationship: .relationship
        }
    }
}

nonisolated struct QuorumTrial: Equatable, Sendable {
    var role = Role.collector
    var scope = Scope.identity
    var commonCircle = false
}

nonisolated enum Round: Sendable {
    case card, introduction

    /// Whole sentences: a translation cannot correct a sentence that receives a word.
    var copyToPeers: LocalizedStringKey {
        switch self {
        case .card:
            "Copy your card from the “out” file to all three peers. Put one peer’s file at a time on this device as the “in” file."
        case .introduction:
            "Copy your introduction from the “out” file to all three peers. Put one peer’s file at a time on this device as the “in” file."
        }
    }

    var readNext: LocalizedStringKey {
        switch self {
        case .card: "Read next card"
        case .introduction: "Read next introduction"
        }
    }

    var compareCodes: LocalizedStringKey {
        switch self {
        case .card:
            "In person, check all four roles, scope and circle. Compare the entire card code on all four screens. End the test if anything differs."
        case .introduction:
            "In person, check all four roles, scope and circle. Compare the entire introduction code on all four screens. End the test if anything differs."
        }
    }
}

nonisolated enum QuorumStep: Equatable, Sendable {
    case receive(Round, Int)
    case compare(Round, String)
    case review(String)
    case voted, applied, duplicate, conflict
    case exported(Role)

    init(_ result: QuorumResult) {
        switch result {
        case .applied: self = .applied
        case .duplicate: self = .duplicate
        case .conflict: self = .conflict
        }
    }
}

nonisolated enum QuorumAction: Sendable {
    case receive(Round, Int)
    case match(Round)
    case vote, collect, apply
    case send(Role)
}

extension QuorumReview {
    nonisolated var terms: String {
        switch scope {
        case .identity:
            String(
                localized:
                    "Version 1 to 2 for the test identity. Remove test approval permission from Voter (\(voter)). Both management permissions remain. Collector and Voter must both sign. No payment is authorized."
            )
        case .relationship:
            String(
                localized:
                    "Version 1 to 2 for only the relationship with Relay. Remove test approval permission from Voter (\(voter)). Both management permissions remain. Collector and Voter must both sign. No payment is authorized."
            )
        }
    }
}
