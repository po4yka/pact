#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

mode="${1:---check}"
ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

sources=(
    "$ios/Exchange/App"
    "$ios/Exchange/Tests"
    "$ios/Exchange/Bridge/Package.swift"
    "$ios/Pact"
    "$ios/PactShare"
    "$ios/PactTests"
    "$ios/PactUITests"
    "$ios/Packages/PactAbout"
    "$ios/Packages/PactVault"
    "$ios/Packages/PactRequests"
    "$ios/Packages/PactDesign"
    "$ios/Packages/PactPlatform"
    "$ios/Packages/PactCoreFFI/Package.swift"
    "$ios/Packages/PactCoreFFI/Sources/PactCoreFFI"
    "$ios/Packages/PactCoreFFI/Tests"
)

case "$mode" in
    --check)
        xcrun swift-format lint --strict --recursive --configuration "$ios/.swift-format" \
            "${sources[@]}"
        echo "The Swift sources are formatted."
        ;;
    --write)
        xcrun swift-format format --in-place --recursive --configuration "$ios/.swift-format" \
            "${sources[@]}"
        ;;
    *)
        echo "usage: $0 [--check|--write]" >&2
        exit 2
        ;;
esac
