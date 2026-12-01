#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0
#
# Checks the Enhanced Security configuration of the application target
# (docs/ARCHITECTURE.md §13.5, docs/STATIC-ANALYSIS.md §5.6):
#
# 1. tools/check_enhanced_security.py checks the entitlements file and the
#    build settings of the configurations Debug and Release. Enforced memory
#    tagging is required, and soft mode is refused.
# 2. A build of the configuration Release for a generic iOS device shows that
#    the application links with the prebuilt Rust XCFramework. The build is
#    not signed: a signed device build needs a provisioning profile. The
#    script also checks that the executable has only the arm64 slice, because
#    the XCFramework has no arm64e slice.
#
#   check-enhanced-security.sh
#
# Run tools/packaging/build-xcframework.sh first: the package PactCoreFFI
# needs the XCFramework of the Rust core.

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
