#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
reports="$HOME/Library/Logs/DiagnosticReports"
output="$ios/build/TestResults/CrashReports"
mkdir -p "$output"
if [[ -d "$reports" ]]; then
    find "$reports" -type f -name 'Pact*' -mmin -240 -exec cp {} "$output/" \;
fi
ls -l "$output"
