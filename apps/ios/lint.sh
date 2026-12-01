#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0
#
# Runs SwiftLint 0.65.1 on the hand-written Swift sources of the iOS
# application (docs/STATIC-ANALYSIS.md §5.4). The SwiftLint command plugin of
# the package Tools/ gives the pinned binary.
#
#   lint.sh

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

cd "$ios"
swift package --package-path "$ios/Tools" --disable-sandbox \
    plugin --allow-writing-to-package-directory swiftlint \
    lint --strict --config "$ios/.swiftlint.yml" \
    "$ios/Pact" "$ios/PactTests" "$ios/PactUITests" "$ios/Packages"
