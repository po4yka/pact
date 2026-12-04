#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0
#
# Builds PactCoreRust.xcframework: the Rust core as a static library for an
# iOS device and for the iOS simulator, with the C header of the generated
# bindings (docs/PLATFORM-STACK.md §2, §4.2).
#
#   build-xcframework.sh
#
# The result is apps/ios/Packages/PactCoreFFI/Artifacts/PactCoreRust.xcframework.
# It is a build output and is not in the repository.

set -euo pipefail

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
target_dir="$repo/target"
package_dir="$repo/apps/ios/Packages/PactCoreFFI"
headers_dir="$package_dir/Headers"
output="$package_dir/Artifacts/PactCoreRust.xcframework"

ffi_module="PactCoreRustFFI"
profile="ios-release"
device_target="aarch64-apple-ios"
simulator_target="aarch64-apple-ios-sim"

# The Rust objects and the application have the same minimum iOS version
# (docs/PLATFORM-STACK.md §4.1).
export IPHONEOS_DEPLOYMENT_TARGET="27.0"

cd "$repo"

# 1. The committed bindings MUST be current: the header in the XCFramework
#    and the Swift file in the package come from the same revision.
"$repo/tools/packaging/generate-bindings.sh" --check

# 2. The Clang module name MUST be unique (docs/PLATFORM-STACK.md §2).
#    Xcode 27 rejects two Clang modules with the same name.
modulemap="$headers_dir/$ffi_module/module.modulemap"
declared="$(sed -n 's/^[[:space:]]*\(framework[[:space:]]\{1,\}\)\{0,1\}module[[:space:]]\{1,\}\([A-Za-z0-9_]\{1,\}\).*/\2/p' "$modulemap")"
if [[ "$declared" != "$ffi_module" ]]; then
    echo "error: $modulemap declares the module '$declared', expected '$ffi_module'" >&2
    exit 1
fi

# 2a. No other module map of the iOS application declares this module.
#     Build outputs are not searched: they are copies of the committed files.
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

# 2b. No Swift module of the iOS application has this name: not a package,
#     a package target, or a target of the Xcode project.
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

# 3. One static library for each slice.
for target in "$device_target" "$simulator_target"; do
    cargo build --locked --package pact-ffi --profile "$profile" --target "$target" \
        --target-dir "$target_dir"
done

# 4. Each slice gets the same header and module map, in a directory with the
#    name of the module. A module map at the root of the headers directory
#    collides with the module map of a second XCFramework.
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/headers/$ffi_module"
cp "$headers_dir/$ffi_module/PactSlot.h" "$headers_dir/$ffi_module/$ffi_module.h" "$headers_dir/$ffi_module/module.modulemap" \
    "$work/headers/$ffi_module/"
# Expose the hand-written slot ABI alongside the generated interface in each slice.
echo '#include "PactSlot.h"' >> "$work/headers/$ffi_module/$ffi_module.h"

xcodebuild -create-xcframework \
    -library "$target_dir/$device_target/$profile/libpact_ffi.a" -headers "$work/headers" \
    -library "$target_dir/$simulator_target/$profile/libpact_ffi.a" -headers "$work/headers" \
    -output "$work/PactCoreRust.xcframework"

# 5. Each slice of the result MUST contain the library and the module.
for slice in ios-arm64 ios-arm64-simulator; do
    for file in libpact_ffi.a "Headers/$ffi_module/PactSlot.h" "Headers/$ffi_module/$ffi_module.h" "Headers/$ffi_module/module.modulemap"; do
        if [[ ! -f "$work/PactCoreRust.xcframework/$slice/$file" ]]; then
            echo "error: the slice $slice has no $file" >&2
            exit 1
        fi
    done
done

# 5b. Each slice MUST export the C functions of the slot transfer
#     (crates/pact-ffi/src/storage/transfer.rs). They are private Rust
#     functions with `no_mangle`, so a change of the name or of the linkage
#     must fail here, not at the first transfer. Mach-O adds a leading `_`.
#     `--no-llvm-bc` reads the Mach-O symbol table: the nm of Xcode cannot
#     read the LLVM bitcode that rustc also puts in each object.
for slice in ios-arm64 ios-arm64-simulator; do
    symbols="$(xcrun nm --no-llvm-bc -g --defined-only -j "$work/PactCoreRust.xcframework/$slice/libpact_ffi.a")"
    for symbol in _pact_slot_read_v1 _pact_slot_write_v1; do
        if ! grep -q -x -F "$symbol" <<<"$symbols"; then
            echo "error: the slice $slice does not export $symbol" >&2
            exit 1
        fi
    done
done
echo "Each slice exports the slot transfer functions."

# 6. Replace the earlier build output of this script.
mkdir -p "$(dirname "$output")"
rm -rf "$output"
mv "$work/PactCoreRust.xcframework" "$output"
echo "Built $output"
