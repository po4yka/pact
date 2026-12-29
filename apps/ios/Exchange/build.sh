#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo="$(cd "$here/../../.." && pwd)"
target="$repo/target"
export IPHONEOS_DEPLOYMENT_TARGET=27.0
cd "$repo"
if [[ "${PACT_CI_BINDGEN:-}" == 1 ]]; then
    bindgen="$target/ci/uniffi-bindgen"
    chmod u+x "$bindgen"
else
    export CARGO_BUILD_JOBS=2
    cargo build --locked -p uniffi-bindgen --target-dir "$target"
    bindgen="$target/debug/uniffi-bindgen"
fi
cd tools/compatibility/approval-exchange
device=aarch64-apple-ios
sim=aarch64-apple-ios-sim
cargo build --locked --target "$device" --target "$sim" --target-dir "$target/exchange"
stage="$(mktemp -d)"
trap 'rm -rf "$stage"' EXIT
headers="$stage/headers/ExchangeRustFFI"
mkdir -p "$headers" "$stage/output/Swift"
"$bindgen" generate "$target/exchange/$device/debug/libapproval_exchange.dylib" \
    --language swift --config "$here/Bridge/uniffi.toml" --no-format --out-dir "$stage"
packages="$repo/apps/ios/Packages"
mkdir -p "$stage/output/PactCoreBindings" "$stage/headers/PactCoreRustFFI"
mv "$stage/PactCoreBindings.swift" "$stage/output/PactCoreBindings/"
mv "$stage/PactCoreRustFFI.h" "$stage/headers/PactCoreRustFFI/"
mv "$stage/PactCoreRustFFI.modulemap" "$stage/headers/PactCoreRustFFI/module.modulemap"
cp "$packages/PactCoreFFI/Headers/PactCoreRustFFI/PactSlot.h" "$stage/headers/PactCoreRustFFI/"
echo '#include "PactSlot.h"' >> "$stage/headers/PactCoreRustFFI/PactCoreRustFFI.h"
for module in PactCoreFFI PactPlatform; do
    cp -R "$packages/$module/Sources/$module" "$stage/output/"
done
cp -R "$packages/PactPlatform/Sources/PactPosix" "$stage/output/"
{ echo 'import PactCoreBindings'; cat "$stage/ExchangeBindings.swift"; } > "$stage/output/Swift/ExchangeBindings.swift"
mv "$stage/ExchangeRustFFI.h" "$headers/"
mv "$stage/ExchangeRustFFI.modulemap" "$headers/module.modulemap"
xcodebuild -create-xcframework \
    -library "$target/exchange/$device/debug/libapproval_exchange.a" -headers "$stage/headers" \
    -library "$target/exchange/$sim/debug/libapproval_exchange.a" -headers "$stage/headers" \
    -output "$stage/output/ExchangeRust.xcframework"
if [[ -d "$here/Bridge/build" ]]; then
    mv "$here/Bridge/build" "$stage/previous"
fi
mv "$stage/output" "$here/Bridge/build"
