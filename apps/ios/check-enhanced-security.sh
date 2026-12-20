#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo="$(cd "$ios/../.." && pwd)"
derived_data="$ios/build/DerivedData-enhanced-security"
log="$ios/build/enhanced-security-xcodebuild.log"

echo "== Entitlements and build settings"
python3 "$repo/tools/check_enhanced_security.py"

mkdir -p "$ios/build"
echo "== Release build for a generic iOS device; log: $log"
if ! xcodebuild build -project "$ios/Pact.xcodeproj" -scheme Pact -configuration Release \
    -destination 'generic/platform=iOS' -derivedDataPath "$derived_data" \
    CODE_SIGNING_ALLOWED=NO >"$log" 2>&1; then
    tail -n 40 "$log" >&2
    echo "error: the Release build for a device failed" >&2
    exit 1
fi

executable="$derived_data/Build/Products/Release-iphoneos/Pact.app/Pact"
archs="$(lipo -archs "$executable")"
if [[ "$archs" != "arm64" ]]; then
    echo "error: the executable has the slices '$archs', not 'arm64'" >&2
    exit 1
fi
echo "Release build for a device: linked, slices: $archs."

symbols="$(xcrun nm -j "$executable")"
if grep -q -E 'uniffi_pact_trial_|PactTrialBindings|TrialExchange|TrialSession|TrialEngine|TrialFailure|TrialRequestSession|DeviceTrialSigner|TrialKeys' <<<"$symbols"; then
    grep -E 'uniffi_pact_trial_|PactTrialBindings|TrialExchange|TrialSession|TrialEngine|TrialFailure|TrialRequestSession|DeviceTrialSigner|TrialKeys' <<<"$symbols" | head -n 5 >&2
    echo "error: the Release executable has a symbol of the trial path" >&2
    exit 1
fi
echo "Release build for a device: no symbol of the trial path."

python3 "$repo/tools/check_release_artifacts.py" --ios "$(dirname "$executable")"
