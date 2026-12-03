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

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
derived_data="$ios/build/DerivedData"

echo "== Pact (application target)"
xcodebuild test -project "$ios/Pact.xcodeproj" -scheme Pact \
    -testPlan Pact -only-test-configuration Default \
    -destination "$destination" -derivedDataPath "$derived_data" -quiet

for package in PactCoreFFI PactDesign PactAbout PactPlatform PactVault; do
    echo "== $package (Swift package)"
    (
        cd "$ios/Packages/$package"
        xcodebuild test -scheme "$package" \
            -destination "$destination" -derivedDataPath "$derived_data/Packages/$package" -quiet
    )
done

echo "Each iOS test passed."
