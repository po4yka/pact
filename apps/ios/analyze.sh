#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
derived_data="$ios/build/DerivedData-analyze"
log="$ios/build/swiftlint-analyze-xcodebuild.log"

plans="$ios/build/AnalyzePlans"
python3 "$ios/test-workspace.py" Pact Default "$plans"
echo "== Clean build for testing; compiler log: $log"
if ! xcodebuild clean build-for-testing -workspace "$plans/PactCI.xcworkspace" -scheme PactCI \
    -testPlan Pact \
    -destination "$destination" -derivedDataPath "$derived_data" \
    >"$log" 2>&1; then
    tail -n 40 "$log" >&2
    echo "error: the build for the compiler log failed" >&2
    exit 1
fi

echo "== swiftlint analyze"
cd "$ios"
swift package --package-path "$ios/Tools" --disable-sandbox \
    plugin --allow-writing-to-package-directory swiftlint \
    analyze --strict --config "$ios/.swiftlint.yml" --compiler-log-path "$log" \
    "$ios/Pact" "$ios/PactShare" "$ios/PactTests" "$ios/PactUITests" "$ios/Packages"
