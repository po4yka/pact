// SPDX-License-Identifier: MPL-2.0

import XCTest

extension XCTestCase {
    /// Wait for the entry check before using the tabs. An empty store starts the full-screen guide.
    @MainActor
    func openVaultIfNeeded(_ app: XCUIApplication) {
        let skip = ["Go to vault", "К хранилищу"]
        let other = [
            "How Pact works", "Как работает Pact", "Unlock vault", "Разблокировать хранилище",
            "Continue setup", "Продолжить настройку",
        ]
        let entry = app.buttons.matching(NSPredicate(format: "label IN %@", skip + other))
            .firstMatch
        XCTAssertTrue(entry.waitForExistence(timeout: 15))
        if skip.contains(entry.label) {
            for _ in 0..<6 where !entry.isHittable { app.swipeUp() }
            entry.tap()
        }
    }

    /// Runs the full audit at two scroll positions and fails the test for each issue that
    /// `auditFailures` returns.
    @MainActor
    func auditInClearView(
        _ app: XCUIApplication,
        for types: XCUIAccessibilityAuditType = .all,
        ignoring ignored: @escaping (XCUIAccessibilityAuditIssue) -> Bool = { _ in false }
    ) throws {
        let failures = try auditFailures(app, for: types, ignoring: ignored)
        XCTAssertTrue(failures.isEmpty, "Audit issues: \(failures.joined(separator: "; "))")
    }

    /// Runs the full audit at two scroll positions and gives the issues that fail it. The tab bar
    /// and the navigation bar are Liquid Glass with a scroll edge effect: they blur and fade the
    /// content below them and the content within `edgeMargin` of them. The contrast of a text
    /// near a bar thus depends on the scroll position of the page. The check ignores a contrast
    /// issue only for an element whose frame intersects a bar, with the margin. Then the test
    /// scrolls the page, waits until the page is still, and audits it again, so that each such
    /// element gets an audit in clear view. The page moves once for the elements near the tab
    /// bar and once for the elements near a navigation bar. After each move, an element of that
    /// move fails if it is still near a bar. The check ignores a contrast issue near a bar only
    /// for an element of the other move, which gets its own audit, or for an element that was in
    /// clear view in the first audit. The first audit measured that element, and the move then put
    /// it below a bar. Two elements with the same label thus fail in the safe direction. Each
    /// failure is attached with `describe`.
    @MainActor
    func auditFailures(
        _ app: XCUIApplication,
        for types: XCUIAccessibilityAuditType = .all,
        ignoring ignored: @escaping (XCUIAccessibilityAuditIssue) -> Bool = { _ in false }
    ) throws -> [String] {
        var failures: [String] = []
        /// The labels below the tab bar (true: the page moves up) and below a navigation bar
        /// (false: the page moves down).
        var covered: [Bool: [String]] = [:]
        let restart = {
            failures = []
            covered = [:]
        }
        try Self.audit(app, for: types, reset: restart) { issue in
            if ignored(issue) || Self.isBarItemIssue(app, issue) { return true }
            guard let bar = Self.coveringBar(app, issue), let element = issue.element else {
                failures.append(self.describe(issue))
                return true
            }
            covered[bar.elementType == .tabBar, default: []].append(element.label)
            return true
        }
        let clear = covered.isEmpty ? [] : try Self.labelsInClearView(app)
        for up in covered.keys.sorted(by: { !$0 && $1 }) {
            let mine = covered[up] ?? []
            let others = covered[!up] ?? []
            Self.dragPage(app, up: up)
            Self.waitUntilStill(app, mine)
            failures += Self.labelsNotInClearView(app, mine)
            let count = failures.count
            try Self.audit(app, for: types, reset: { failures.removeSubrange(count...) }) { issue in
                if ignored(issue) || Self.isBarItemIssue(app, issue) { return true }
                guard Self.coveringBar(app, issue) != nil, let element = issue.element,
                    !mine.contains(element.label),
                    others.contains(element.label) || clear.contains(element.label)
                else {
                    failures.append(self.describe(issue))
                    return true
                }
                return true
            }
            Self.dragPage(app, up: !up)
        }
        return failures
    }

    /// Runs the audit, and runs it again, at most two more times, when it does not complete in
    /// time. A slow run, as under a sanitizer, can go past the time limit of the audit. Before
    /// each new run, `reset` removes what the handler collected in the run that timed out. Each
    /// other error, and each issue, stays a failure on the first run. The Dynamic Type check
    /// changes the text size of the screen and then sets it back. On a slow run the screen can
    /// still show the other text size when the contrast check takes its screenshot, and then the
    /// contrast check measures the pixels of another layout. Thus the Dynamic Type check runs
    /// last, in a separate audit.
    @MainActor
    static func audit(
        _ app: XCUIApplication,
        for types: XCUIAccessibilityAuditType,
        reset: () -> Void = {},
        _ handler: @escaping (XCUIAccessibilityAuditIssue) throws -> Bool
    ) throws {
        let parts = [types.subtracting(.dynamicType), types.intersection(.dynamicType)].filter {
            !$0.isEmpty
        }
        for attempt in 1...3 {
            if types.contains(.contrast) { try scrollPastSlivers(app) }
            do {
                for part in parts {
                    try app.performAccessibilityAudit(for: part, handler)
                }
                return
            } catch let error as NSError where Self.isAuditTimeout(error) && attempt < 3 {
                reset()
            }
        }
    }

    /// Scrolls the page until no element is at the edge of the screen as `leavesSliver` says.
    /// The contrast check crops the screenshot at the frame of an element, grown on each side by
    /// 1/330 of the long side of the screen. On iOS 27, the color routine of Apple does not
    /// return from a crop that is less than 5 px high, for example of a label that ends 2 pt
    /// above the screen. The audit then fails with error -56, a thread of testmanagerd spins for
    /// the rest of the run, and the later tests time out.
    @MainActor
    static func scrollPastSlivers(_ app: XCUIApplication) throws {
        let screen = app.windows.firstMatch.frame
        for drags in 0...3 {
            var pending: [any XCUIElementSnapshot] = [try app.snapshot()]
            var found: (any XCUIElementSnapshot)?
            while found == nil, let node = pending.popLast() {
                pending += node.children
                if !node.label.isEmpty, leavesSliver(node.frame, on: screen) { found = node }
            }
            guard let found else { return }
            guard drags < 3 else {
                let message = "\(found.label) stays at the edge of the screen: \(found.frame)"
                throw NSError(
                    domain: "PactUITests",
                    code: 1,
                    userInfo: [NSLocalizedDescriptionKey: message]
                )
            }
            dragPage(app, up: found.frame.midY > screen.midY, by: 30)
        }
    }

    /// True if the crop that the contrast check takes for `frame` has less than 3 pt, but more
    /// than nothing, of its height on the screen. 5 px are 2.5 pt on a 2x screen.
    nonisolated static func leavesSliver(_ frame: CGRect, on screen: CGRect) -> Bool {
        let outset = max(screen.width, screen.height) / 330
        let shown = frame.insetBy(dx: -outset, dy: -outset).intersection(screen)
        return shown.height > 0 && shown.height < 3
    }

    /// True for the error of an audit that did not complete in time.
    static func isAuditTimeout(_ error: NSError) -> Bool {
        error.domain == "com.apple.xcode.xctest.accessibilityAudit" && error.code == -56
    }

    /// The height of the scroll edge effect outside the frame of a bar. In this band the effect
    /// still fades the content, so the contrast check measures a faded text.
    static let edgeMargin: CGFloat = 16

    /// The frame of `bar` with the band of its scroll edge effect.
    @MainActor
    static func fadedArea(of bar: XCUIElement) -> CGRect {
        bar.frame.insetBy(dx: 0, dy: -edgeMargin)
    }

    /// Waits until no element with a label in `labels` moves, for at most 6 s. After a drag, the
    /// page can still move: it bounces back at the end of a short page. An audit of a moving page
    /// measures blurred text.
    @MainActor
    static func waitUntilStill(_ app: XCUIApplication, _ labels: [String]) {
        let elements = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label IN %@", labels))
        var previous = elements.allElementsBoundByIndex.map(\.frame)
        for _ in 0..<20 {
            _ = XCTWaiter.wait(for: [XCTestExpectation(description: "still")], timeout: 0.3)
            let frames = elements.allElementsBoundByIndex.map(\.frame)
            if frames == previous { return }
            previous = frames
        }
    }

    /// Waits until two screenshots of `element`, 0.3 s apart, are equal, for at most 6 s. An
    /// animation of a color does not move an element, thus `waitUntilStill` does not see it.
    /// Under a sanitizer the app draws slowly, and the contrast check of the audit can measure a
    /// frame of the animation.
    @MainActor
    static func waitUntilDrawn(_ element: XCUIElement) {
        var previous = element.screenshot().pngRepresentation
        for _ in 0..<20 {
            _ = XCTWaiter.wait(for: [XCTestExpectation(description: "drawn")], timeout: 0.3)
            let current = element.screenshot().pngRepresentation
            if current == previous { return }
            previous = current
        }
    }

    /// A failure for each label in `labels` of which an element is outside the window or near a
    /// bar. Each element with the label counts, so a twin in clear view cannot clear a covered one.
    @MainActor
    static func labelsNotInClearView(_ app: XCUIApplication, _ labels: [String]) -> [String] {
        let window = app.windows.firstMatch.frame
        let bars =
            (app.tabBars.allElementsBoundByIndex + app.navigationBars.allElementsBoundByIndex)
            .filter(\.exists)
        return Set(labels).sorted().filter { label in
            app.descendants(matching: .any)
                .matching(NSPredicate(format: "label == %@", label)).allElementsBoundByIndex
                .contains { element in
                    !window.contains(element.frame)
                        || bars.contains { fadedArea(of: $0).intersects(element.frame) }
                }
        }.map { "\($0) is not in clear view after the scroll" }
    }

    /// The labels of the elements that are fully inside the window and not near a bar. If one
    /// element with a label is not in clear view, the label is not in the result.
    @MainActor
    static func labelsInClearView(_ app: XCUIApplication) throws -> Set<String> {
        let window = app.windows.firstMatch.frame
        let areas =
            (app.tabBars.allElementsBoundByIndex + app.navigationBars.allElementsBoundByIndex)
            .filter(\.exists).map(fadedArea)
        var clear: Set<String> = []
        var other: Set<String> = [""]
        var pending: [any XCUIElementSnapshot] = [try app.snapshot()]
        while let node = pending.popLast() {
            pending += node.children
            let covered = areas.contains { $0.intersects(node.frame) }
            if window.contains(node.frame), !covered {
                clear.insert(node.label)
            } else {
                other.insert(node.label)
            }
        }
        return clear.subtracting(other)
    }

    /// The exclusions of the audit helper. Each one applies only to a contrast issue.
    enum AuditExclusion: String {
        /// A button in the navigation bar, which the system draws on Liquid Glass.
        case barItem
        /// An element that a bar covers at this scroll position. The helper audits it again
        /// after a scroll and fails if it is still below a bar.
        case belowBar
    }

    /// The exclusion that applies to an issue, or nil if the issue fails the audit.
    @MainActor
    static func exclusion(_ app: XCUIApplication, _ issue: XCUIAccessibilityAuditIssue)
        -> AuditExclusion?
    {
        if isBarItemIssue(app, issue) { return .barItem }
        if coveringBar(app, issue) != nil { return .belowBar }
        return nil
    }

    /// Attaches the type, the text and the frame of an issue that fails the
    /// audit, so that the result bundle names the element. Gives the type and the label.
    @MainActor
    @discardableResult
    func describe(_ issue: XCUIAccessibilityAuditIssue) -> String {
        let element = issue.element
        let text = XCTAttachment(
            string: """
                \(issue.compactDescription)
                label: \(element?.label ?? "-")
                identifier: \(element?.identifier ?? "-")
                frame: \(element.map { NSCoder.string(for: $0.frame) } ?? "-")
                exists: \(element?.exists ?? false), hittable: \(element.map { $0.exists && $0.isHittable } ?? false)
                """
        )
        text.name = "Audit issue"
        text.lifetime = .keepAlways
        add(text)
        return "\(issue.compactDescription) (\(element?.label ?? "-"))"
    }

    /// Scrolls the page by `distance` points without momentum. The audit after it needs a still
    /// page: during a scroll, the contrast check measures blurred text.
    @MainActor
    static func dragPage(_ app: XCUIApplication, up: Bool, by distance: CGFloat = 200) {
        let start = app.windows.firstMatch.coordinate(
            withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)
        )
        let end = start.withOffset(CGVector(dx: 0, dy: up ? -distance : distance))
        start.press(
            forDuration: 0.1,
            thenDragTo: end,
            withVelocity: .slow,
            thenHoldForDuration: 0.5
        )
    }

    /// True for a contrast or Dynamic Type issue of a button in the navigation bar, for example
    /// the "Cancel" of a sheet. The system draws these buttons. The bar is Liquid Glass: its color
    /// comes from the content behind it, so the contrast of its own controls is not proven
    /// (docs/DESIGN.md §9.2). The system also limits the text size of a bar button and shows the
    /// large text in the Large Content Viewer, so the audit reports partial Dynamic Type support.
    @MainActor
    static func isBarItemIssue(_ app: XCUIApplication, _ issue: XCUIAccessibilityAuditIssue)
        -> Bool
    {
        guard [.contrast, .dynamicType].contains(issue.auditType), let element = issue.element,
            element.elementType == .button
        else { return false }
        return app.navigationBars.allElementsBoundByIndex.contains { bar in
            guard bar.exists, bar.frame.contains(element.frame) else { return false }
            let match =
                element.identifier.isEmpty
                ? bar.buttons.matching(NSPredicate(format: "label == %@", element.label))
                : bar.buttons.matching(identifier: element.identifier)
            return (element.identifier.isEmpty ? !element.label.isEmpty : true)
                && match.allElementsBoundByIndex.contains { $0.frame == element.frame }
        }
    }

    /// The tab bar or the navigation bar whose faded area (`fadedArea`) intersects the element of
    /// a contrast issue.
    @MainActor
    static func coveringBar(_ app: XCUIApplication, _ issue: XCUIAccessibilityAuditIssue)
        -> XCUIElement?
    {
        guard issue.auditType == .contrast, let frame = issue.element?.frame else { return nil }
        let bars = app.tabBars.allElementsBoundByIndex + app.navigationBars.allElementsBoundByIndex
        return bars.first { bar in bar.exists && fadedArea(of: bar).intersects(frame) }
    }

    /// Attaches a screenshot of the app with the name `name`, kept after the run.
    @MainActor
    func capture(_ app: XCUIApplication, name: String) {
        let image = XCTAttachment(screenshot: app.screenshot())
        image.name = name
        image.lifetime = .keepAlways
        add(image)
    }
}
