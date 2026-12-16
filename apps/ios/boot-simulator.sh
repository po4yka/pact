#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

device="$(xcrun simctl list devices available --json | python3 -c '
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
print(uuid.UUID(device["udid"]), device["state"])
' "$1" "$2")"
read -r udid state <<< "$device"
if [[ "$state" == Shutdown ]]; then
    xcrun simctl boot "$udid"
fi
{
    echo "PACT_SIMULATOR_ID=$udid"
    echo "PACT_IOS_DESTINATION=platform=iOS Simulator,id=$udid"
} >> "${GITHUB_ENV:?}"
