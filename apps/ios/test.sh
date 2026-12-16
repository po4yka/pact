#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
case "${1:-all}" in
    all|app|packages) mode=default; configuration=Default ;;
    address) mode=address; configuration="Address Sanitizer" ;;
    thread) mode=thread; configuration="Thread Sanitizer" ;;
    *) echo "usage: test.sh [app|packages|address|thread]" >&2; exit 2 ;;
esac
if (( $# > 1 )); then exit 2; fi
derived_data="$ios/build/DerivedData-$mode"
results="$ios/build/TestResults/$mode"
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
    local scheme="$1"
    local bundle="$results/$scheme.xcresult"
    shift
    echo "== $scheme ($configuration)"
    rm -rf "$bundle" || return 1
    rm -f "$ios/build/TestResults/inventory/$mode-$scheme.json" || return 1
    if ! xcodebuild test "$@" -scheme "$scheme" -testPlan "$scheme" \
        -only-test-configuration "$configuration" -destination "$destination" \
        -parallel-testing-enabled NO -derivedDataPath "$derived_data/$scheme" \
        -resultBundlePath "$bundle" -quiet; then
        print_failures "$bundle"
        return 1
    fi
    python3 "$ios/../../tools/ios_results.py" "$mode" "$scheme"
}

status=0
if [[ "${1:-all}" != packages ]]; then
    run_tests Pact -project "$ios/Pact.xcodeproj" || status=1
fi
if [[ "${1:-all}" != app ]]; then
    run_tests PactPackages -workspace "$ios/PactPackages.xcworkspace" \
        -onlyUsePackageVersionsFromResolvedFile \
        -clonedSourcePackagesDirPath "$ios/build/SourcePackages" || status=1
fi
exit "$status"
