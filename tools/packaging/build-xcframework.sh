#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

trial=false
case "${1:-}" in
    "") ;;
    --trial) trial=true ;;
    *)
        echo "usage: $0 [--trial]" >&2
        exit 2
        ;;
esac

target_dir="$repo/target"
features=()
if [[ "$trial" == true ]]; then
    target_dir="$repo/target/ios-trial"
    features=(--features trial)
fi
package_dir="$repo/apps/ios/Packages/PactCoreFFI"
headers_dir="$package_dir/Headers"
output="$package_dir/Artifacts/PactCoreRust.xcframework"

ffi_module="PactCoreRustFFI"
trial_module="PactTrialRustFFI"
profile="ios-release"
device_target="aarch64-apple-ios"
simulator_target="aarch64-apple-ios-sim"

export IPHONEOS_DEPLOYMENT_TARGET="27.0"

cd "$repo"

"$repo/tools/packaging/generate-bindings.sh" --check

modulemap="$headers_dir/$ffi_module/module.modulemap"
declared="$(sed -n 's/^[[:space:]]*\(framework[[:space:]]\{1,\}\)\{0,1\}module[[:space:]]\{1,\}\([A-Za-z0-9_]\{1,\}\).*/\2/p' "$modulemap")"
if [[ "$declared" != "$ffi_module" ]]; then
    echo "error: $modulemap declares the module '$declared', expected '$ffi_module'" >&2
    exit 1
fi

modulemaps="$(
    find "$repo/apps/ios" \
        \( -name '*.xcframework' -o -name '.build' -o -name 'build' -o -name 'DerivedData' \) -prune \
        -o -name '*.modulemap' -print
)"
declaration="^[[:space:]]*(framework[[:space:]]+)?module[[:space:]]+$ffi_module([[:space:]]|\\{|\$)"
while IFS= read -r candidate; do
    if [[ "$candidate" == "$modulemap" ]]; then
        continue
    fi
    if grep -q -E "$declaration" "$candidate"; then
        echo "error: the Clang module '$ffi_module' is also declared in $candidate" >&2
        exit 1
    fi
done <<<"$modulemaps"

swift_modules="$(
    {
        find "$repo/apps/ios/Packages" -name Package.swift -not -path '*/.build/*' -print0 |
            xargs -0 grep -h -o -E 'name:[[:space:]]*"[A-Za-z0-9_]+"' |
            sed 's/.*"\(.*\)"/\1/'
        sed -n 's/^[[:space:]]*name = \([A-Za-z0-9_]\{1,\}\);$/\1/p' \
            "$repo/apps/ios/Pact.xcodeproj/project.pbxproj"
    } | sort -u
)"
if grep -q -x -F "$ffi_module" <<<"$swift_modules"; then
    echo "error: a Swift module has the name of the Clang module '$ffi_module'" >&2
    exit 1
fi
echo "The Clang module name '$ffi_module' is unique."

for target in "$device_target" "$simulator_target"; do
    cargo build --locked --package pact-ffi ${features[@]+"${features[@]}"} --profile "$profile" --target "$target" \
        --target-dir "$target_dir"
done

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/headers/$ffi_module"
cp "$headers_dir/$ffi_module/PactSlot.h" "$headers_dir/$ffi_module/$ffi_module.h" "$headers_dir/$ffi_module/module.modulemap" \
    "$work/headers/$ffi_module/"
echo '#include "PactSlot.h"' >> "$work/headers/$ffi_module/$ffi_module.h"
if [[ "$trial" == true ]]; then
    mkdir -p "$work/headers/$trial_module"
    cp "$headers_dir/$trial_module/$trial_module.h" "$headers_dir/$trial_module/module.modulemap" \
        "$work/headers/$trial_module/"
fi

xcodebuild -create-xcframework \
    -library "$target_dir/$device_target/$profile/libpact_ffi.a" -headers "$work/headers" \
    -library "$target_dir/$simulator_target/$profile/libpact_ffi.a" -headers "$work/headers" \
    -output "$work/PactCoreRust.xcframework"

for slice in ios-arm64 ios-arm64-simulator; do
    for file in libpact_ffi.a "Headers/$ffi_module/PactSlot.h" "Headers/$ffi_module/$ffi_module.h" "Headers/$ffi_module/module.modulemap"; do
        if [[ ! -f "$work/PactCoreRust.xcframework/$slice/$file" ]]; then
            echo "error: the slice $slice has no $file" >&2
            exit 1
        fi
    done
done

for slice in ios-arm64 ios-arm64-simulator; do
    symbols="$(xcrun nm --no-llvm-bc -g --defined-only -j "$work/PactCoreRust.xcframework/$slice/libpact_ffi.a")"
    for symbol in _pact_slot_read_v1 _pact_slot_write_v1; do
        if ! grep -q -x -F "$symbol" <<<"$symbols"; then
            echo "error: the slice $slice does not export $symbol" >&2
            exit 1
        fi
    done
    if [[ "$trial" == true ]]; then
        if ! grep -q -E '^_uniffi_pact_trial_' <<<"$symbols"; then
            echo "error: the trial slice $slice exports no symbol of the trial path" >&2
            exit 1
        fi
        if [[ ! -f "$work/PactCoreRust.xcframework/$slice/Headers/$trial_module/module.modulemap" ]]; then
            echo "error: the trial slice $slice has no module $trial_module" >&2
            exit 1
        fi
    elif grep -q -E '^_uniffi_pact_trial_' <<<"$symbols"; then
        echo "error: the slice $slice exports a symbol of the trial path (_uniffi_pact_trial_)" >&2
        exit 1
    fi
done
if [[ "$trial" == true ]]; then
    echo "Each slice exports the slot transfer functions and the trial path (debug and trial builds only)."
else
    echo "Each slice exports the slot transfer functions and no symbol of the trial path."
fi

mkdir -p "$(dirname "$output")"
rm -rf "$output"
mv "$work/PactCoreRust.xcframework" "$output"
echo "Built $output"
