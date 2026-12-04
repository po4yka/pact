#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0
#
# Generates the UniFFI bindings of pact-ffi for Kotlin and Swift.
#
#   generate-bindings.sh --check   Fail if a committed binding file is not
#                                  current (the default).
#   generate-bindings.sh --write   Replace the committed binding files.
#
# The generator is the workspace binary `uniffi-bindgen`, so it always has the
# `uniffi` version of the committed Cargo.lock (docs/ARCHITECTURE.md §15.3).
# Do not edit a generated file by hand.

set -euo pipefail

mode="${1:---check}"
case "$mode" in
    --check | --write) ;;
    *)
        echo "usage: $0 [--check|--write]" >&2
        exit 2
        ;;
esac

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
target_dir="$repo/target"

kotlin_package_dir="dev/po4yka/pact/core/ffi/generated"
kotlin_dest="$repo/apps/android/core/ffi/src/main/kotlin/$kotlin_package_dir"
swift_dest="$repo/apps/ios/Packages/PactCoreFFI/Sources/PactCoreBindings"
header_dest="$repo/apps/ios/Packages/PactCoreFFI/Headers/PactCoreRustFFI"

cd "$repo"
cargo build --locked --package pact-ffi --package uniffi-bindgen --target-dir "$target_dir"

# The host library has one of three names. Exactly one MUST exist.
libraries=()
for name in libpact_ffi.dylib libpact_ffi.so pact_ffi.dll; do
    if [[ -f "$target_dir/debug/$name" ]]; then
        libraries+=("$target_dir/debug/$name")
    fi
done
if [[ "${#libraries[@]}" -ne 1 ]]; then
    echo "error: expected one host library of pact-ffi, found ${#libraries[@]}" >&2
    exit 1
fi

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

"$target_dir/debug/uniffi-bindgen" generate "${libraries[0]}" \
    --language kotlin --language swift --no-format --out-dir "$work/raw"

# Put the files into the layout of the two applications. Clang looks for the
# name `module.modulemap` in the headers directory of an XCFramework slice.
staged="$work/staged"
mkdir -p "$staged/kotlin" "$staged/swift" "$staged/headers"
cp "$work/raw/$kotlin_package_dir/pact_ffi.kt" "$staged/kotlin/pact_ffi.kt"
cp "$work/raw/PactCoreBindings.swift" "$staged/swift/PactCoreBindings.swift"
cp "$work/raw/PactCoreRustFFI.h" "$staged/headers/PactCoreRustFFI.h"
cp "$work/raw/PactCoreRustFFI.modulemap" "$staged/headers/module.modulemap"

# :core:ffi compiles with allWarningsAsErrors, extraWarnings, and the warning
# level of the explicit API mode (docs/STATIC-ANALYSIS.md §4.2). The generated
# Kotlin file does not state the visibility and the return type of each
# declaration, and it has redundant `Unit` return types and a `var` that can
# be a `val`. The generated file alone suppresses these four warnings, so the
# hand-written sources of :core:ffi keep each check.
kotlin_suppress='@file:Suppress("NAME_SHADOWING")'
kotlin_suppress_new='@file:Suppress("NAME_SHADOWING", "NO_EXPLICIT_VISIBILITY_IN_API_MODE_WARNING", "NO_EXPLICIT_RETURN_TYPE_IN_API_MODE_WARNING", "REDUNDANT_RETURN_UNIT_TYPE", "CAN_BE_VAL")'
if [[ "$(grep -c -x -F "$kotlin_suppress" "$staged/kotlin/pact_ffi.kt")" != "1" ]]; then
    echo "error: the generated Kotlin file has no single line '$kotlin_suppress'" >&2
    exit 1
fi
sed -i.bak "s|^@file:Suppress(\"NAME_SHADOWING\")\$|$kotlin_suppress_new|" "$staged/kotlin/pact_ffi.kt"
rm "$staged/kotlin/pact_ffi.kt.bak"

# Remove trailing blanks and end each generated file with one newline.
for file in "$staged"/*/*; do
    printf '%s\n' "$(sed 's/[[:blank:]]*$//' "$file")" > "$file.normalized"
    mv "$file.normalized" "$file"
done

if [[ "$mode" == "--write" ]]; then
    mkdir -p "$kotlin_dest" "$swift_dest" "$header_dest"
    cp "$staged/kotlin/pact_ffi.kt" "$kotlin_dest/pact_ffi.kt"
    cp "$staged/swift/PactCoreBindings.swift" "$swift_dest/PactCoreBindings.swift"
    cp "$staged/headers/PactCoreRustFFI.h" "$header_dest/PactCoreRustFFI.h"
    cp "$staged/headers/module.modulemap" "$header_dest/module.modulemap"
    echo "The bindings were written."
    exit 0
fi

status=0
diff -u "$kotlin_dest/pact_ffi.kt" "$staged/kotlin/pact_ffi.kt" || status=1
diff -u "$swift_dest/PactCoreBindings.swift" "$staged/swift/PactCoreBindings.swift" || status=1
diff -u "$header_dest/PactCoreRustFFI.h" "$staged/headers/PactCoreRustFFI.h" || status=1
diff -u "$header_dest/module.modulemap" "$staged/headers/module.modulemap" || status=1
if [[ "$status" -ne 0 ]]; then
    echo "error: the committed bindings are not current. Run $0 --write" >&2
    exit 1
fi
echo "The committed bindings are current."
