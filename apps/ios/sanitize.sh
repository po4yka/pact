#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

case "${1:-}" in
address)
    configuration="Address Sanitizer"
    package_flag="-enableAddressSanitizer"
    ;;
thread)
    configuration="Thread Sanitizer"
    package_flag="-enableThreadSanitizer"
    ;;
*)
    echo "usage: sanitize.sh address|thread" >&2
    exit 2
    ;;
esac
readonly sanitizer="$1"

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
derived_data="$ios/build/DerivedData-$sanitizer"

echo "== Pact (application target), $configuration"
xcodebuild test -project "$ios/Pact.xcodeproj" -scheme Pact -testPlan Pact \
    -only-test-configuration "$configuration" \
    -destination "$destination" -derivedDataPath "$derived_data" -quiet

for package in PactCoreFFI PactDesign PactAbout PactPlatform PactVault; do
    echo "== $package (Swift package), $configuration"
    (
        cd "$ios/Packages/$package"
        xcodebuild test -scheme "$package" "$package_flag" YES \
            -destination "$destination" -derivedDataPath "$derived_data/Packages/$package" -quiet
    )
done

echo "Each iOS test passed with the $configuration."
