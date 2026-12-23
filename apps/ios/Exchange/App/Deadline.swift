// SPDX-License-Identifier: MPL-2.0

import Foundation
import SwiftUI

/// The interface can close an expired action early. Rust checks both clocks before it signs.
nonisolated enum RemainingTime: Equatable {
    case expired
    case lessThanOneMinute
    case minutes(Int)

    init(expiry: UInt64, at now: Date) {
        let seconds = Double(expiry) - now.timeIntervalSince1970
        guard now.timeIntervalSince1970 >= 0, seconds > 0 else {
            self = .expired
            return
        }
        let minutes = Int(seconds / 60)
        self = minutes == 0 ? .lessThanOneMinute : .minutes(minutes)
    }
}

struct Deadline: View {
    let expiry: UInt64

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { clock in
            VStack(alignment: .leading) {
                let remaining = RemainingTime(expiry: expiry, at: clock.date)
                if remaining != .expired {
                    let end = Date(timeIntervalSince1970: Double(expiry))
                    let style = Date.FormatStyle(
                        date: .abbreviated,
                        time: .shortened,
                        locale: .current.latinDigits,
                        calendar: Calendar(identifier: .gregorian)
                    )
                    Text("Deadline \(end.formatted(style))")
                }
                switch remaining {
                case .expired: Text("The deadline has passed.")
                case .lessThanOneMinute: Text("The request ends in less than 1 minute.")
                case .minutes(1): Text("The request ends in 1 minute.")
                case .minutes(let count): Text("The request ends in \(count) minutes.")
                }
            }
        }
    }
}

/// Recheck the deadline on the press even when the last frame still showed an enabled button.
struct DecisionButton: View {
    let label: String
    let expiry: UInt64?
    let action: () -> Void

    var body: some View {
        if let expiry {
            TimelineView(.periodic(from: .now, by: 1)) { clock in
                Button(label) {
                    guard RemainingTime(expiry: expiry, at: .now) != .expired else { return }
                    action()
                }
                .disabled(RemainingTime(expiry: expiry, at: clock.date) == .expired)
            }
        } else {
            Button(label, action: action)
        }
    }
}
