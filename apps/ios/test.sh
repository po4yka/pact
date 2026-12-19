#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
case "${1:-all}" in
    all|app|packages) mode=default; configuration=Default ;;
    variants) mode=variants; configuration=Default ;;
    address) mode=address; configuration="Address Sanitizer" ;;
    thread) mode=thread; configuration="Thread Sanitizer" ;;
    *) echo "usage: test.sh [app|packages|variants|address|thread]" >&2; exit 2 ;;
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

timed() {
    local action="$1" start=$SECONDS rc=0
    shift
    "$@" || rc=$?
    local line="- $action ($configuration) took $((SECONDS - start)) s."
    echo "$line"
    if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
        echo "$line" >> "$GITHUB_STEP_SUMMARY" || return 1
    fi
    return "$rc"
}

build_tests() {
    local scheme="$1"
    local products="$derived_data/$scheme/Build/Products"
    shift
    rm -rf "$results/$scheme.xcresult" || return 1
    rm -f "$ios/build/TestResults/inventory/$mode-$scheme.json" "$products"/"$scheme"CI_*.xctestrun || return 1
    python3 "$ios/test-workspace.py" "$scheme" "$configuration" "$derived_data/Plans" "$mode" || return 1
    timed "$scheme build-for-testing" xcodebuild build-for-testing -quiet "$@" -workspace "$derived_data/Plans/${scheme}CI.xcworkspace" \
        -scheme "${scheme}CI" -testPlan "$scheme" -destination "$destination" \
        -derivedDataPath "$derived_data/$scheme"
}

# The warm-up launch of a CI job (docs/STATIC-ANALYSIS.md, section 7). It launches the
# application once before the UI tests and makes no other assertion. Its result and its time
# go to the job summary. A failed warm-up does not fail the job: the UI tests run after it.
warm_up() {
    local bundle="$results/WarmUp.xcresult" start=$SECONDS rc=0
    rm -rf "$bundle" || return 1
    TEST_RUNNER_PACT_UI_WARM_UP=1 xcodebuild test-without-building -quiet -xctestrun "$1" \
        -destination "$destination" -parallel-testing-enabled NO \
        -only-testing:PactUITests/WarmUpUITests -resultBundlePath "$bundle" || rc=$?
    python3 "$ios/../../tools/ios_results.py" warm-up "$mode" "$((SECONDS - start))" "$rc" || true
}

run_tests() {
    local scheme="$1"
    local bundle="$results/$scheme.xcresult"
    local runs=("$derived_data/$scheme/Build/Products"/"$scheme"CI_*.xctestrun)
    local retry=() skip=()
    if [[ "$scheme" == Pact ]]; then
        skip=(-skip-testing:PactUITests/WarmUpUITests)
    fi
    if [[ "$scheme" == Pact && -n "${GITHUB_ACTIONS:-}" ]]; then
        retry=(-retry-tests-on-failure -test-iterations 2)
    fi
    if [[ "${#runs[@]}" != 1 || ! -f "${runs[0]}" ]]; then
        echo "Expected one test run for $scheme ($configuration)" >&2
        return 1
    fi
    if [[ "$scheme" == Pact && -n "${GITHUB_ACTIONS:-}" ]]; then
        warm_up "${runs[0]}"
    fi
    if ! timed "$scheme test-without-building" xcodebuild test-without-building -quiet \
        -xctestrun "${runs[0]}" -destination "$destination" -parallel-testing-enabled NO \
        ${skip[@]+"${skip[@]}"} ${retry[@]+"${retry[@]}"} -resultBundlePath "$bundle"; then
        print_failures "$bundle"
        return 1
    fi
    python3 "$ios/../../tools/ios_results.py" "$mode" "$scheme"
}

status=0
built=()
if [[ "${1:-all}" != packages ]]; then
    build_tests Pact && built+=(Pact) || status=1
fi
if [[ "${1:-all}" != app && "$mode" != variants ]]; then
    build_tests PactPackages -onlyUsePackageVersionsFromResolvedFile \
        -clonedSourcePackagesDirPath "$ios/build/SourcePackages" && built+=(PactPackages) || status=1
fi
if (( ${#built[@]} == 0 )); then exit 1; fi
if [[ -n "${PACT_SIMULATOR_ID:-}" ]]; then
    timed "Simulator startup" xcrun simctl bootstatus "$PACT_SIMULATOR_ID" -b
fi
for scheme in "${built[@]}"; do
    run_tests "$scheme" || status=1
done
exit "$status"
