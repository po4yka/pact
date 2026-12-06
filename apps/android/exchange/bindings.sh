#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail
app="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$app/../../.." && pwd)"
cd "$root"
cargo build --locked -p uniffi-bindgen --target-dir "$root/target"
cd tools/compatibility/approval-exchange
"$root/target/debug/uniffi-bindgen" generate "$1" --config "$app/uniffi.toml" --language kotlin --no-format --out-dir "$2"
file="$2/uniffi/approval_exchange/approval_exchange.kt"
sed -i.bak 's|^@file:Suppress("NAME_SHADOWING")$|@file:Suppress("NAME_SHADOWING", "REDUNDANT_VISIBILITY_MODIFIER", "REDUNDANT_RETURN_UNIT_TYPE", "CAN_BE_VAL")|' "$file"
rm "$file.bak"
