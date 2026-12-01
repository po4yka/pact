#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0
#
# Runs the analyzer rules of SwiftLint 0.65.1 (`swiftlint analyze`) on the
# hand-written Swift sources of the iOS application (docs/STATIC-ANALYSIS.md
# §5.4). The analyzer rules need the compiler log of a clean build, so the
# script first builds the application and its tests for the simulator, in the
# configuration "Default" of Pact.xctestplan. The
# SwiftLint command plugin of the package Tools/ gives the pinned binary.
#
#   analyze.sh
#
# Run tools/packaging/build-xcframework.sh first: the package PactCoreFFI
# needs the XCFramework of the Rust core.

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# A concrete simulator, as in test.sh: the XCFramework has only the arm64
# simulator slice, and a generic destination also builds x86_64.
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
derived_data="$ios/build/DerivedData-analyze"
log="$ios/build/swiftlint-analyze-xcodebuild.log"

mkdir -p "$ios/build"
echo "== Clean build for testing; compiler log: $log"
if ! xcodebuild clean build-for-testing -project "$ios/Pact.xcodeproj" -scheme Pact \
    -testPlan Pact -only-test-configuration Default \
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
    "$ios/Pact" "$ios/PactTests" "$ios/PactUITests" "$ios/Packages"
