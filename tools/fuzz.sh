#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

readonly toolchain="${PACT_FUZZ_TOOLCHAIN:-nightly-2026-11-28}"

if [[ $# -ne 1 || ! "$1" =~ ^[1-9][0-9]*$ ]]; then
    echo "usage: tools/fuzz.sh <seconds per target>" >&2
    exit 2
fi
readonly seconds="$1"

root="$(git rev-parse --show-toplevel)"
cd "$root"

if [[ ! -f fuzz/Cargo.toml ]]; then
    echo "error: the vault CBOR fuzz project is missing." >&2
    exit 1
fi

targets=()
while IFS= read -r target; do
    [[ -n "$target" ]] && targets+=("$target")
done < <(cargo "+${toolchain}" fuzz list)

if [[ ${#targets[@]} -eq 0 ]]; then
    echo "error: fuzz/Cargo.toml exists, but cargo fuzz list gives no target." >&2
    exit 1
fi

for target in "${targets[@]}"; do
    echo "fuzz target ${target}: ${seconds} s"
    cargo "+${toolchain}" fuzz run "$target" -- -max_total_time="$seconds"
done
