#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0
#
# Runs the VoiceOver UI test on a simulator: the test plan PactVoiceOver.xctestplan.
#
#   voiceover.sh
#
# CI does not run this test. On the GitHub runner image `xcode-27`,
# VoiceOver starts in the simulator, but it refuses each navigation command
# ("Failed to send moveForward command"). Pact.xctestplan therefore skips the
# test, and a contributor runs this script on a Mac after a change of the UI.
#
# PACT_IOS_DESTINATION selects the simulator, as in test.sh. Run
# tools/packaging/build-xcframework.sh first.

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
derived_data="$ios/build/DerivedData"

echo "== Pact (application target), VoiceOver UI test"
xcodebuild test -project "$ios/Pact.xcodeproj" -scheme Pact \
    -testPlan PactVoiceOver \
    -destination "$destination" -derivedDataPath "$derived_data" -quiet

echo "The VoiceOver UI test passed."
