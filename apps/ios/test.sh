#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"
case "${1:-all}" in
    all|app|packages) mode=default; configuration=Default ;;
    variants|compatibility) mode="$1"; configuration=Default ;;
    address) mode=address; configuration="Address Sanitizer" ;;
    thread) mode=thread; configuration="Thread Sanitizer" ;;
    *) echo "usage: test.sh [app|packages|variants|compatibility|address|thread]" >&2; exit 2 ;;
esac
if (( $# > 1 )); then exit 2; fi
first_part=(AboutFlowUITests SavedPairingUITests TrialInboxUITests)
part="${PACT_IOS_TEST_PART:-}"
ui_part=()
if [[ "$mode" == compatibility ]]; then
    destination="${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 17 Pro,OS=26.0}"
    if [[ -n "$part" ]]; then echo "The compatibility run has one part" >&2; exit 2; fi
fi
case "$part" in
    "") ;;
    1) for class in $(sed -nE 's/^.*class ([A-Za-z0-9_]+): XCTestCase.*/\1/p' "$ios"/PactUITests/*.swift); do
           [[ " ${first_part[*]} " == *" $class "* ]] || ui_part+=("-skip-testing:PactUITests/$class")
       done ;;
    2) for class in "${first_part[@]}"; do ui_part+=("-skip-testing:PactUITests/$class"); done ;;
    *) echo "PACT_IOS_TEST_PART must be 1, 2 or empty" >&2; exit 2 ;;
esac
if [[ "$part" == 2 && "${1:-all}" == packages ]]; then echo "Part 1 runs the package tests" >&2; exit 2; fi
derived_data="$ios/build/DerivedData-$mode"
results="$ios/build/TestResults/$mode"
mkdir -p "$results"

print_failures() {
    echo "== Test failures in $1"
    xcrun xcresulttool get test-results tests --path "$1" --compact |
        python3 -c '
import json
import sys


def failures(node, test="?"):
    if node.get("nodeType") == "Test Case":
        test = node.get("nodeIdentifier") or node.get("name", "?")
    if node.get("nodeType") == "Failure Message":
        source = node.get("sourceLocation") or {}
        name = source.get("filePath", "").rsplit("/", 1)[-1]
        place = " (" + name + ":" + str(source.get("lineNumber", "?")) + ")" if name else ""
        yield test + place + ": " + node.get("name", "")
    for child in node.get("children", []):
        yield from failures(child, test)


found = [line for node in json.load(sys.stdin).get("testNodes", []) for line in failures(node)]
print("\n".join(found) or "No test failed. Read the xcodebuild output above.")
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
    local inventory="$ios/build/TestResults/inventory/$mode-$scheme"
    shift
    rm -rf "$results/$scheme.xcresult" || return 1
    rm -f "$inventory.json" "$inventory-${part:-1}.json" "$inventory-${part:-2}.json" \
        "$products"/"$scheme"CI_*.xctestrun || return 1
    python3 "$ios/test-workspace.py" "$scheme" "$configuration" "$derived_data/Plans" "$mode" || return 1
    timed "$scheme build-for-testing" xcodebuild build-for-testing -quiet "$@" -workspace "$derived_data/Plans/${scheme}CI.xcworkspace" \
        -scheme "${scheme}CI" -testPlan "$scheme" -destination "$destination" \
        -derivedDataPath "$derived_data/$scheme"
}

warm_up() {
    local bundle="$results/WarmUp.xcresult" start=$SECONDS rc=0
    rm -rf "$bundle" || return 1
    TEST_RUNNER_PACT_UI_WARM_UP=1 xcodebuild test-without-building -quiet -xctestrun "$1" \
        -destination "$destination" -parallel-testing-enabled NO \
        -only-testing:PactUITests/WarmUpUITests -resultBundlePath "$bundle" || rc=$?
    python3 "$ios/../../tools/ios_results.py" warm-up "$mode" "$((SECONDS - start))" "$rc" || true
}

test_part() {
    local action="$1" run="$2" bundle="$3"
    shift 3
    rm -rf "$bundle" || return 1
    timed "$action" xcodebuild test-without-building -quiet -xctestrun "$run" -destination "$destination" \
        -parallel-testing-enabled NO "$@" -resultBundlePath "$bundle"
}

run_tests() {
    local scheme="$1"
    local bundle="$results/$scheme.xcresult"
    local runs=("$derived_data/$scheme/Build/Products"/"$scheme"CI_*.xctestrun)
    local retry=() parts=() rc=0
    if [[ "$scheme" == Pact && -n "${GITHUB_ACTIONS:-}" ]]; then
        retry=(-retry-tests-on-failure -test-iterations 2)
    fi
    if [[ "${#runs[@]}" != 1 || ! -f "${runs[0]}" ]]; then
        echo "Expected one test run for $scheme ($configuration)" >&2
        return 1
    fi
    rm -rf "$bundle" || return 1
    if [[ "$scheme" != Pact ]]; then
        local package_tests=()
        if [[ "$mode" == compatibility ]]; then
            while IFS= read -r filter; do package_tests+=("$filter"); done < "$derived_data/Plans/package-tests.txt"
            (( ${#package_tests[@]} > 0 )) || return 1
        fi
        rm -rf "$results/Snapshots" || return 1
        TEST_RUNNER_SNAPSHOT_ARTIFACTS="$results/Snapshots" \
            test_part "$scheme test-without-building" "${runs[0]}" "$bundle" \
                ${package_tests[@]+"${package_tests[@]}"} || rc=1
    else
        if [[ -n "${GITHUB_ACTIONS:-}" ]]; then
            warm_up "${runs[0]}"
        fi
        if [[ "$mode" != variants && "$part" != 2 ]]; then
            test_part "PactTests test-without-building" "${runs[0]}" "$results/PactTests.xcresult" \
                -skip-testing:PactUITests || rc=1
            parts+=("$results/PactTests.xcresult")
        fi
        test_part "PactUITests test-without-building" "${runs[0]}" "$results/PactUITests.xcresult" \
            -skip-testing:PactTests -skip-testing:PactUITests/WarmUpUITests \
            ${ui_part[@]+"${ui_part[@]}"} ${retry[@]+"${retry[@]}"} || rc=1
        parts+=("$results/PactUITests.xcresult")
        if (( ${#parts[@]} == 1 )); then
            mv "${parts[0]}" "$bundle" || return 1
        else
            xcrun xcresulttool merge "${parts[@]}" --output-path "$bundle" || return 1
            rm -rf "${parts[@]}" || return 1
        fi
    fi
    if (( rc != 0 )); then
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
if [[ "${1:-all}" != app && "$mode" != variants && "$part" != 2 ]]; then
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
