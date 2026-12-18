#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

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
kotlin_dest="$repo/apps/android/core/ffi/bindings/src/main/kotlin/$kotlin_package_dir"
swift_dest="$repo/apps/ios/Packages/PactCoreFFI/Sources/PactCoreBindings"
header_dest="$repo/apps/ios/Packages/PactCoreFFI/Headers/PactCoreRustFFI"
trial_target_dir="$repo/target/trial"
trial_kotlin_dir="$kotlin_package_dir/trial"
trial_kotlin_dest="$repo/apps/android/core/ffi/bindings/src/debug/kotlin/$trial_kotlin_dir"
trial_swift_dest="$repo/apps/ios/Packages/PactCoreFFI/Sources/PactTrialBindings"
trial_header_dest="$repo/apps/ios/Packages/PactCoreFFI/Headers/PactTrialRustFFI"

cd "$repo"
cargo build --locked --package uniffi-bindgen --target-dir "$target_dir"
cargo build --locked --package pact-ffi --target-dir "$target_dir"
cargo build --locked --package pact-ffi --features trial --target-dir "$trial_target_dir"

host_library() {
    local found=()
    for name in libpact_ffi.dylib libpact_ffi.so pact_ffi.dll; do
        if [[ -f "$1/debug/$name" ]]; then
            found+=("$1/debug/$name")
        fi
    done
    if [[ "${#found[@]}" -ne 1 ]]; then
        echo "error: expected one host library of pact-ffi in $1, found ${#found[@]}" >&2
        exit 1
    fi
    printf '%s\n' "${found[0]}"
}
library="$(host_library "$target_dir")"
trial_library="$(host_library "$trial_target_dir")"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

"$target_dir/debug/uniffi-bindgen" generate "$library" \
    --language kotlin --language swift --no-format --out-dir "$work/raw"
"$target_dir/debug/uniffi-bindgen" generate "$trial_library" --crate pact_trial \
    --language kotlin --language swift --no-format --out-dir "$work/trial"

staged="$work/staged"
mkdir -p "$staged/kotlin" "$staged/swift" "$staged/headers" \
    "$staged/trial-kotlin" "$staged/trial-swift" "$staged/trial-headers"
cp "$work/raw/$kotlin_package_dir/pact_ffi.kt" "$staged/kotlin/pact_ffi.kt"
cp "$work/raw/PactCoreBindings.swift" "$staged/swift/PactCoreBindings.swift"
cp "$work/raw/PactCoreRustFFI.h" "$staged/headers/PactCoreRustFFI.h"
cp "$work/raw/PactCoreRustFFI.modulemap" "$staged/headers/module.modulemap"
cp "$work/trial/$trial_kotlin_dir/pact_trial.kt" "$staged/trial-kotlin/pact_trial.kt"
{
    echo '#if DEBUG && canImport(PactTrialRustFFI)'
    cat "$work/trial/PactTrialBindings.swift"
    echo
    echo '#endif'
} > "$staged/trial-swift/PactTrialBindings.swift"
cp "$work/trial/PactTrialRustFFI.h" "$staged/trial-headers/PactTrialRustFFI.h"
cp "$work/trial/PactTrialRustFFI.modulemap" "$staged/trial-headers/module.modulemap"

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
    mkdir -p "$trial_kotlin_dest" "$trial_swift_dest" "$trial_header_dest"
    cp "$staged/trial-kotlin/pact_trial.kt" "$trial_kotlin_dest/pact_trial.kt"
    cp "$staged/trial-swift/PactTrialBindings.swift" "$trial_swift_dest/PactTrialBindings.swift"
    cp "$staged/trial-headers/PactTrialRustFFI.h" "$trial_header_dest/PactTrialRustFFI.h"
    cp "$staged/trial-headers/module.modulemap" "$trial_header_dest/module.modulemap"
    echo "The bindings were written."
    exit 0
fi

status=0
diff -u "$kotlin_dest/pact_ffi.kt" "$staged/kotlin/pact_ffi.kt" || status=1
diff -u "$swift_dest/PactCoreBindings.swift" "$staged/swift/PactCoreBindings.swift" || status=1
diff -u "$header_dest/PactCoreRustFFI.h" "$staged/headers/PactCoreRustFFI.h" || status=1
diff -u "$header_dest/module.modulemap" "$staged/headers/module.modulemap" || status=1
diff -u "$trial_kotlin_dest/pact_trial.kt" "$staged/trial-kotlin/pact_trial.kt" || status=1
diff -u "$trial_swift_dest/PactTrialBindings.swift" "$staged/trial-swift/PactTrialBindings.swift" || status=1
diff -u "$trial_header_dest/PactTrialRustFFI.h" "$staged/trial-headers/PactTrialRustFFI.h" || status=1
diff -u "$trial_header_dest/module.modulemap" "$staged/trial-headers/module.modulemap" || status=1
if [[ "$status" -ne 0 ]]; then
    echo "error: the committed bindings are not current. Run $0 --write" >&2
    exit 1
fi
echo "The committed bindings are current."
