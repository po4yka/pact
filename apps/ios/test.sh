#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0
#
# Runs each test of the iOS application on a simulator: the tests of the
# application target, and the tests of each Swift package that has tests.
#
#   test.sh
#
# PACT_IOS_DESTINATION selects the simulator. The default is an iPhone
# simulator of the iOS 27 SDK.
#
# The application target runs the configuration "Default" of Pact.xctestplan;
# sanitize.sh runs the sanitizer configurations.
#
# Run tools/packaging/build-xcframework.sh first: the package PactCoreFFI
# needs the XCFramework of the Rust core.
#
# Each run writes a result bundle to build/TestResults. `-quiet` does not
# write the text of a test failure, for example the issue of an accessibility
# audit. Thus, when a run fails, the script writes the failure texts of its
# result bundle.

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
derived_data="$ios/build/DerivedData"
results="$ios/build/TestResults"

rm -rf "$results"
mkdir -p "$results"

# Writes the name and the failure text of each failed test in the result
# bundle $1.
print_failures() {
    echo "== Test failures in $1"
    xcrun xcresulttool get test-results summary --path "$1" --compact |
        python3 -c '
import json
import sys

failures = json.load(sys.stdin).get("testFailures", [])
for failure in failures:
    name = failure.get("testIdentifierString") or failure.get("testName", "?")
    print(name + ": " + failure.get("failureText", ""))
if not failures:
    print("No test failed. Read the xcodebuild output above.")
' || echo "The result bundle has no readable summary."
}

# Runs `xcodebuild test` with the arguments $2... and the result bundle $1.
# Writes the failure texts if the run fails.
run_tests() {
    local bundle="$1"
    shift
    if ! xcodebuild test "$@" -resultBundlePath "$bundle" -quiet; then
        print_failures "$bundle"
        return 1
    fi
}

echo "== Pact (application target)"
run_tests "$results/Pact.xcresult" -project "$ios/Pact.xcodeproj" -scheme Pact \
    -testPlan Pact -only-test-configuration Default \
    -destination "$destination" -derivedDataPath "$derived_data"

for package in PactCoreFFI PactDesign PactAbout PactPlatform PactVault; do
    echo "== $package (Swift package)"
    (
        cd "$ios/Packages/$package"
        run_tests "$results/$package.xcresult" -scheme "$package" \
            -destination "$destination" -derivedDataPath "$derived_data/Packages/$package"
    )
done

echo "Each iOS test passed."
