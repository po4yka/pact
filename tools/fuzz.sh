#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0
#
# Runs each cargo-fuzz target for a fixed time (docs/STATIC-ANALYSIS.md §3.6).
# The rust-fuzz-smoke CI job runs a short run on each pull request; the
# scheduled fuzz job runs a long one.
#
# Usage: tools/fuzz.sh <seconds per target>
#
# The script needs the pinned nightly toolchain and cargo-fuzz 0.13.2. Set
# PACT_FUZZ_TOOLCHAIN to select a different installed toolchain name.
#
# No parser exists yet, so there is no fuzz/ directory and no target. Until the
# change that adds the first parser adds fuzz/Cargo.toml and its targets, the
# script prints a notice and exits 0. A fuzz/ directory without a target fails.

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
    echo "notice: fuzz/Cargo.toml does not exist; no fuzz target to run yet."
    exit 0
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
