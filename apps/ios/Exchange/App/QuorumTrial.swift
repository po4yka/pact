// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import Foundation

nonisolated enum Role: CaseIterable, Sendable {
    case collector
    case voter
    case relay
    case reader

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

    var name: String {
        switch self {
        case .card: String(localized: "card")
        case .introduction: String(localized: "introduction")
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
