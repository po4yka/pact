#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
version="${PACT_DUO_RUNTIME:-$(xcrun --sdk iphonesimulator --show-sdk-version)}"
device="$(xcrun simctl create "Pact Duo $$" com.apple.CoreSimulator.SimDeviceType.iPhone-Duo \
    "com.apple.CoreSimulator.SimRuntime.iOS-${version//./-}")"
cleanup() {
    xcrun simctl shutdown "$device" || true
    xcrun simctl delete "$device"
}
trap cleanup EXIT

plans="$ios/build/DuoPlans"
results="$ios/build/TestResults/duo"
mkdir -p "$results"
python3 "$ios/test-workspace.py" Pact Default "$plans" duo
args=(-workspace "$plans/PactCI.xcworkspace" -scheme PactCI -testPlan Pact
    -destination "platform=iOS Simulator,id=$device" -parallel-testing-enabled NO
    -derivedDataPath "$ios/build/DerivedData-duo")
xcodebuild -quiet "${args[@]}" build-for-testing
xcrun simctl bootstatus "$device" -b
bundle="$results/Duo-$$.xcresult"
xcodebuild "${args[@]}" -resultBundlePath "$bundle" test-without-building
xcrun xcresulttool get test-results summary --path "$bundle" --compact | python3 -c '
import json, sys
summary = json.load(sys.stdin)
if summary["passedTests"] != 10 or summary["totalTestCount"] != 10:
    sys.exit("Expected all ten Duo tests to run and pass.")
'
