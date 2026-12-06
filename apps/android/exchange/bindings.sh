#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail
app="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$app/../../.." && pwd)"
cd "$root"
cargo build --locked -p uniffi-bindgen --target-dir "$root/target"
cd tools/compatibility/approval-exchange
"$root/target/debug/uniffi-bindgen" generate "$1" --config "$app/uniffi.toml" --language kotlin --no-format --out-dir "$2"
base="dev/po4yka/pact/core"
for file in "$2/uniffi/approval_exchange/approval_exchange.kt" "$2/$base/ffi/generated/pact_ffi.kt"; do
    sed -i.bak 's|^@file:Suppress("NAME_SHADOWING")$|@file:Suppress("NAME_SHADOWING", "NO_EXPLICIT_VISIBILITY_IN_API_MODE_WARNING", "NO_EXPLICIT_RETURN_TYPE_IN_API_MODE_WARNING", "REDUNDANT_RETURN_UNIT_TYPE", "CAN_BE_VAL")|' "$file"
    rm "$file.bak"
done
for source in PactCoreException SecureStorage SecureStorageBridge SlotTransfer VaultSession; do
    cp "$app/../core/ffi/src/main/kotlin/$base/ffi/$source.kt" "$2/$base/ffi/"
done
mkdir -p "$2/$base/platform"
cp "$app/../core/platform/src/main/kotlin/$base/platform/"*.kt "$2/$base/platform/"
