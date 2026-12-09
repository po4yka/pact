#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail
module="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$module/../../../.." && pwd)"
cd "$root"
cargo build --locked -p uniffi-bindgen --target-dir "$root/target"
cd tools/compatibility/approval-exchange
"$root/target/debug/uniffi-bindgen" generate "$1" --config "$module/uniffi.toml" --language kotlin --no-format --out-dir "$2"
