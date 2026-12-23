// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI
import UIKit

/// The deadline of a request (docs/DESIGN.md §5.2).
///
/// An interactive request shows the whole minutes that remain and updates once
/// a minute. A deferred request shows its time in the language of the app, and
/// its date only when the deadline is not today (docs/DESIGN.md §6.1). The text
/// never shows seconds. A timer never decides: the text only informs.
struct DeadlineText: View {
    let expiresAt: Date
    let freshness: ApprovalFreshness
    /// A fixed time for tests. `nil` uses the time of the clock.
    let now: Date?

    @Environment(\.locale) private var locale
    @Environment(\.calendar) private var calendar
    @Environment(\.timeZone) private var timeZone

    /// The whole minutes from `now` to `expiresAt`. A value below 1 means
    /// less than one minute.
    static func minutesRemaining(until expiresAt: Date, now: Date) -> Int {
        let seconds = expiresAt.timeIntervalSince(now)
        return seconds < 60 ? 0 : Int(seconds / 60)
    }

    static func interactiveText(until expiresAt: Date, now: Date) -> LocalizedStringResource {
        if now >= expiresAt { return requestsText("The request expired") }
        let minutes = minutesRemaining(until: expiresAt, now: now)
        return minutes < 1
            ? requestsText("The request ends in less than 1 minute")
            : requestsText("The request ends in \(minutes) minutes")
    }

    /// The moments when the interactive text changes: each whole minute before
    /// the deadline, and the deadline itself. The dates are in ascending order.
    static func updates(until expiresAt: Date, from start: Date) -> [Date] {
        guard expiresAt > start else { return [] }
        let count = Int(expiresAt.timeIntervalSince(start) / 60) + 1
        return (0...count)
            .map { expiresAt.addingTimeInterval(-60 * Double($0)) }
            .filter { $0 > start }
            .reversed()
    }

    /// The text of a deferred deadline. It names the date only when the
    /// deadline is not on the day of `now` in `calendar`, for example "Answer
    /// by 14:05" today and "Answer by 4 Dec 2026, 14:05" on another day.
    static func deferredText(
        until expiresAt: Date,
        now: Date,
        locale: Locale,
        calendar: Calendar
    ) -> LocalizedStringResource {
        if now >= expiresAt { return requestsText("The request expired") }
        let today = calendar.isDate(expiresAt, inSameDayAs: now)
        let style = Date.FormatStyle(
            date: today ? .omitted : .abbreviated,
            time: .shortened,
            locale: locale,
            calendar: Calendar(identifier: .gregorian),
            timeZone: calendar.timeZone
        )
        return requestsText("Answer by \(expiresAt.formatted(style))")
    }

    /// The moments when the deferred text changes: the start of the day of
    /// the deadline, when the date goes away, and the deadline itself. The
    /// dates are in ascending order.
    static func deferredUpdates(until expiresAt: Date, from start: Date, calendar: Calendar)
        -> [Date]
    {
        guard expiresAt > start else { return [] }
        let dayStart = calendar.startOfDay(for: expiresAt)
        return dayStart > start ? [dayStart, expiresAt] : [expiresAt]
    }

    /// The identity of a deferred schedule. A new calendar or time zone moves
    /// the start of the deadline day, so it starts the schedule again.
    private struct DeferredSchedule: Equatable {
        let expiresAt: Date
        let calendar: Calendar
    }

    /// The calendar of the environment in the time zone of the environment.
    private var zonedCalendar: Calendar {
        var zoned = calendar
        zoned.timeZone = timeZone
        return zoned
    }

    var body: some View {
        switch freshness {
        case .interactive:
            ScheduledClock(id: expiresAt, updates: { Self.updates(until: expiresAt, from: $0) }) {
                clock in
                Text(Self.interactiveText(until: expiresAt, now: now ?? clock))
                    .monospacedDigit()
                    .accessibilityIdentifier("review.deadline")
            }
        case .deferred:
            ScheduledClock(
                id: DeferredSchedule(expiresAt: expiresAt, calendar: zonedCalendar),
                updates: { [zonedCalendar] start in
                    Self.deferredUpdates(until: expiresAt, from: start, calendar: zonedCalendar)
                }
            ) { clock in
                Text(
                    Self.deferredText(
                        until: expiresAt,
                        now: now ?? clock,
                        locale: locale,
                        calendar: zonedCalendar
                    )
                )
                .monospacedDigit()
                .accessibilityIdentifier("review.deadline")
            }
        }
    }
}

/// A view that reads the clock when it appears and again at each date of
/// `updates`, so a text that depends on the time changes without an input of
/// the user. `updates` gives the dates after a time, in ascending order. A new
/// `id` starts the schedule again. A change of the device clock or of the time
/// zone also starts the schedule again (see `ClockSchedule`).
///
/// `TimelineView` with an explicit schedule did not draw these screens again
/// at its dates on iOS 27.0, so the view uses a task.
struct ScheduledClock<ID: Equatable, Content: View>: View {
    let id: ID
    let updates: @MainActor (_ from: Date) -> [Date]
    @ViewBuilder let content: (_ now: Date) -> Content
    @State private var now = Date.now

    var body: some View {
        content(now)
            .task(id: id) {
                await ClockSchedule.run(
                    updates: updates,
                    clockChanges: ClockSchedule.clockChanges(),
                    publish: { now = $0 }
                )
            }
    }
}

/// The schedule of `ScheduledClock`.
///
/// The schedule reads the clock at the start and again at each date of
/// `updates`. The sleep uses the continuous clock, so it also counts the time
/// while the device sleeps. The schedule wakes 1 ms after each date, so that
/// the clock is not before the date when the schedule reads it.
///
/// The user can set the device clock or the time zone. Then the dates of the
/// sleep are not correct, so each element of `clockChanges` reads the clock at
/// once and starts the sleep again from the new time.
enum ClockSchedule {
    /// Read the clock on foreground entry and after a clock or time zone change.
    static func clockChanges(center: NotificationCenter = .default) -> AsyncStream<Void> {
        let names: [Notification.Name] = [
            UIApplication.didBecomeActiveNotification,
            UIApplication.significantTimeChangeNotification,
            .NSSystemClockDidChange,
            .NSSystemTimeZoneDidChange,
        ]
        return AsyncStream { continuation in
            let listener = Task { @concurrent in
                await withDiscardingTaskGroup { group in
                    for name in names {
                        group.addTask {
                            for await _ in center.notifications(named: name) {
                                continuation.yield()
                            }
                        }
                    }
                }
            }
            continuation.onTermination = { _ in listener.cancel() }
        }
    }

    /// Gives the time of `now` to `publish` at the start, at each date of
    /// `updates`, and at each element of `clockChanges`. The function returns
    /// when its task is cancelled or when `clockChanges` ends.
    static func run(
        updates: @escaping @MainActor (_ from: Date) -> [Date],
        clockChanges: some AsyncSequence<Void, Never>,
        now: @escaping @MainActor () -> Date = { Date.now },
        publish: @escaping @MainActor (Date) -> Void
    ) async {
        var timer = start(updates: updates, now: now, publish: publish)
        for await _ in clockChanges {
            timer.cancel()
            timer = start(updates: updates, now: now, publish: publish)
        }
        timer.cancel()
    }

    private static func start(
        updates: @escaping @MainActor (_ from: Date) -> [Date],
        now: @escaping @MainActor () -> Date,
        publish: @escaping @MainActor (Date) -> Void
    ) -> Task<Void, Never> {
        Task { @MainActor in
            var current = now()
            publish(current)
            while let next = updates(current).first {
                do {
                    try await Task.sleep(
                        for: .seconds(max(0, next.timeIntervalSince(current)) + 0.001)
                    )
                } catch {
                    return
                }
                current = now()
                publish(current)
            }
        }
    }
}
