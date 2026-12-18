#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0
set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
configuration="${PACT_IOS_CONFIGURATION:-Release}"
derived_data="$ios/build/DerivedData-performance"
results="$ios/build/TestResults/performance/Pact-$(date +%Y%m%d-%H%M%S).xcresult"
mkdir -p "$(dirname "$results")"

echo "== Pact (application target), motion performance UI tests ($configuration)"
xcodebuild test -project "$ios/Pact.xcodeproj" -scheme Pact \
    -testPlan PactPerformance -configuration "$configuration" \
    -parallel-testing-enabled NO -testLanguage en -testRegion US \
    -destination "$destination" -derivedDataPath "$derived_data" \
    -resultBundlePath "$results" ONLY_ACTIVE_ARCH=YES -quiet "$@"

echo "The tests ran. The result bundle is $results."
echo "Open it in Xcode (Report navigator) to read the hitch values of each test."
