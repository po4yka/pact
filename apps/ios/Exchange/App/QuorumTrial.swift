// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings

nonisolated enum Role: String, CaseIterable, Sendable {
    case collector = "Collector"
    case voter = "Voter"
    case relay = "Relay"
    case reader = "Reader"

    var binding: QuorumRole {
        switch self {
        case .collector: .collector
        case .voter: .voter
        case .relay: .relay
        case .reader: .reader
        }
    }
}

nonisolated enum Scope: String, CaseIterable, Sendable {
    case identity = "Whole test identity"
    case relationship = "Relationship with Relay"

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

nonisolated enum Round: String, Sendable {
    case card, introduction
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
