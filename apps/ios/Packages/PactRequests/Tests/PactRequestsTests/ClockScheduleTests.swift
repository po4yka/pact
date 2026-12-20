// SPDX-License-Identifier: MPL-2.0

import Foundation
import Testing
import UIKit

@testable import PactRequests

/// A clock that a test sets.
private final class SetClock {
    var now: Date

    init(_ now: Date) {
        self.now = now
    }
}

/// The deadline texts read the clock again at once when the user sets the
/// device clock or the time zone. They do not wait for the next date of the
/// schedule.
@Suite(.timeLimit(.minutes(1))) struct ClockScheduleTests {
    private let start = Date(timeIntervalSince1970: 1_800_000_000)

    /// Runs the schedule with a notification center of the test. It returns
    /// the published times and a function that stops the schedule.
    private func run(
        clock: SetClock,
        center: NotificationCenter,
        updates: @escaping @MainActor (Date) -> [Date]
    ) -> (iterator: AsyncStream<Date>.Iterator, stop: () -> Void) {
        let (published, sink) = AsyncStream.makeStream(of: Date.self)
        let schedule = Task {
            await ClockSchedule.run(
                updates: updates,
                clockChanges: ClockSchedule.clockChanges(center: center),
                now: { clock.now },
                publish: { sink.yield($0) }
            )
        }
        return (published.makeAsyncIterator(), { schedule.cancel() })
    }

    /// Posts `name` again and again until `iterator` gives a time. The
    /// listener of the schedule can start after the first post.
    private func post(
        _ name: Notification.Name,
        to center: NotificationCenter,
        until iterator: inout AsyncStream<Date>.Iterator
    ) async -> Date? {
        let poster = Task {
            while !Task.isCancelled {
                center.post(name: name, object: nil)
                try? await Task.sleep(for: .milliseconds(20))
            }
        }
        defer { poster.cancel() }
        return await iterator.next(isolation: #isolation)
    }

    @Test func aClockChangeReadsTheClockBeforeTheNextDate() async {
        let clock = SetClock(start)
        let center = NotificationCenter()
        let nextDate = start.addingTimeInterval(3600)
        let running = run(clock: clock, center: center) { from in
            [nextDate].filter { $0 > from }
        }
        var iterator = running.iterator
        defer { running.stop() }
        #expect(await iterator.next(isolation: #isolation) == start)

        clock.now = start.addingTimeInterval(5 * 60)
        let read = await post(.NSSystemClockDidChange, to: center, until: &iterator)

        #expect(read == clock.now)
    }

    @Test func aClockSetBackBeforeTheDeadlineStartsTheScheduleAgain() async {
        let deadline = start.addingTimeInterval(10 * 60)
        let clock = SetClock(deadline.addingTimeInterval(60))
        let center = NotificationCenter()
        let running = run(clock: clock, center: center) { from in
            DeadlineText.updates(until: deadline, from: from)
        }
        var iterator = running.iterator
        defer { running.stop() }
        #expect(await iterator.next(isolation: #isolation) == deadline.addingTimeInterval(60))

        clock.now = start
        let read = await post(
            UIApplication.significantTimeChangeNotification,
            to: center,
            until: &iterator
        )

        #expect(read == start)
        #expect(DeadlineText.minutesRemaining(until: deadline, now: start) == 10)
    }

    @Test func aReturnFromTheBackgroundReadsTheClockAtOnce() async {
        let deadline = start.addingTimeInterval(600)
        let clock = SetClock(start)
        let center = NotificationCenter()
        let running = run(clock: clock, center: center) { from in
            RequestFlowView.failureUpdates(until: deadline, from: from)
        }
        var iterator = running.iterator
        defer { running.stop() }
        #expect(await iterator.next(isolation: #isolation) == start)
        clock.now = deadline
        let read = await post(
            UIApplication.didBecomeActiveNotification,
            to: center,
            until: &iterator
        )
        #expect(read == deadline)
    }

    @Test func aTimeZoneChangeReadsTheClock() async {
        let clock = SetClock(start)
        let center = NotificationCenter()
        let running = run(clock: clock, center: center) { _ in [] }
        var iterator = running.iterator
        defer { running.stop() }
        #expect(await iterator.next(isolation: #isolation) == start)

        clock.now = start.addingTimeInterval(1)
        let read = await post(.NSSystemTimeZoneDidChange, to: center, until: &iterator)

        #expect(read == clock.now)
    }
}
