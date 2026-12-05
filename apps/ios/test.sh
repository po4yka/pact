#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
derived_data="$ios/build/DerivedData"
results="$ios/build/TestResults"

rm -rf "$results"
mkdir -p "$results"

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
