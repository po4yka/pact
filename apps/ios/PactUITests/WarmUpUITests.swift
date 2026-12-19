// SPDX-License-Identifier: MPL-2.0

import XCTest

/// The warm-up launch of the CI test jobs. In CI the first XCUITest launch of a
/// job can stall for 60 s, and the retry of that test stalls too (CI run
/// 50448354979). Thus `test.sh` runs this test alone before the UI tests of a
/// CI job. It only launches the application. It makes no other assertion
/// about the application. In each other run it is skipped, and the test runs
/// of `test.sh` do not include it.
nonisolated final class WarmUpUITests: XCTestCase {
    /// The environment variable that `test.sh` sets for the test runner, with
    /// the prefix `TEST_RUNNER_`, only for the warm-up run in CI.
    static let variable = "PACT_UI_WARM_UP"

    @MainActor
    func testTheApplicationLaunches() throws {
        try XCTSkipUnless(
            ProcessInfo.processInfo.environment[Self.variable] == "1",
            "Only the warm-up run of a CI job launches the application here."
        )
        let app = XCUIApplication()
        app.launch()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 120))
    }
}
