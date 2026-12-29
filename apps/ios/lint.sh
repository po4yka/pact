#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

cd "$ios"
swift package --package-path "$ios/Tools" --disable-sandbox \
    plugin --allow-writing-to-package-directory swiftlint \
    lint --strict --config "$ios/.swiftlint.yml" \
    "$ios/Exchange/App" "$ios/Exchange/Tests" "$ios/Exchange/Bridge/Package.swift" \
    "$ios/Pact" "$ios/PactShare" "$ios/PactTests" "$ios/PactUITests" "$ios/Packages"
