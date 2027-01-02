#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

if [[ "${3:-}" == --create ]]; then
    runtime="com.apple.CoreSimulator.SimRuntime.iOS-${2//./-}"
    if ! xcrun simctl list runtimes available | grep -Fq -- " - $runtime"; then
        xcodebuild -downloadPlatform iOS -buildVersion "$2" -architectureVariant universal
    fi
    device_id="$(xcrun simctl create "Pact $2" "com.apple.CoreSimulator.SimDeviceType.${1// /-}" "$runtime")"
else
    device_id="$(xcrun simctl list devices available --json | python3 -c '
import json
import sys
import uuid

name, version = sys.argv[1:]
runtime = "com.apple.CoreSimulator.SimRuntime.iOS-" + version.replace(".", "-")
devices = json.load(sys.stdin)["devices"].get(runtime, [])
matches = [device for device in devices if device["name"] == name]
if len(matches) != 1:
    sys.exit(f"Expected one {name} with iOS {version}, found {len(matches)}.")
device = matches[0]
print(str(uuid.UUID(device["udid"])).upper())
' "$1" "$2")"
fi
{
    echo "PACT_SIMULATOR_ID=$device_id"
    echo "PACT_IOS_DESTINATION=platform=iOS Simulator,id=$device_id"
} >> "${GITHUB_ENV:?}"
