#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
derived_data="$ios/build/DerivedData"

echo "== Pact (application target), VoiceOver UI test"
xcodebuild test -project "$ios/Pact.xcodeproj" -scheme Pact \
    -testPlan PactVoiceOver -parallel-testing-enabled NO \
    -testLanguage en -testRegion US \
    -destination "$destination" -derivedDataPath "$derived_data" -quiet

echo "The VoiceOver UI test passed."
