#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

ios="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
prefix="Pact CI"
marker="${RUNNER_TEMP:?}/pact-simulator"

case "${1:-}" in
    create)
        (( $# == 3 )) || { echo "usage: simulator.sh create NAME VERSION" >&2; exit 2; }
        xcrun simctl list devices --json | python3 -c '
import json
import subprocess
import sys
import time

prefix = sys.argv[1]
limit = time.time() - 6 * 3600
for devices in json.load(sys.stdin)["devices"].values():
    for device in devices:
        words = device["name"].split()
        if device["name"].startswith(prefix + " ") and len(words) > 2 and words[2].isdigit():
            if int(words[2]) < limit:
                subprocess.run(["xcrun", "simctl", "shutdown", device["udid"]], check=False)
                subprocess.run(["xcrun", "simctl", "delete", device["udid"]], check=False)
' "$prefix"
        runtime="com.apple.CoreSimulator.SimRuntime.iOS-${3//./-}"
        device_type="$(xcrun simctl list devicetypes --json | python3 -c '
import json
import sys

name = sys.argv[1]
matches = [item["identifier"] for item in json.load(sys.stdin)["devicetypes"] if item["name"] == name]
if len(matches) != 1:
    sys.exit(f"Expected one device type {name}, found {len(matches)}.")
print(matches[0])
' "$2")"
        name="$prefix $(date +%s) ${GITHUB_RUN_ID:-local}-${GITHUB_RUN_ATTEMPT:-1} ${GITHUB_JOB:-job}"
        device_id="$(xcrun simctl create "$name" "$device_type" "$runtime")"
        echo "$device_id" > "$marker"
        {
            echo "PACT_SIMULATOR_ID=$device_id"
            echo "PACT_IOS_DESTINATION=platform=iOS Simulator,id=$device_id"
        } >> "${GITHUB_ENV:?}"
        echo "Created $name ($device_id)."
        ;;
    collect)
        reports="$ios/build/TestResults/CrashReports"
        mkdir -p "$reports"
        if [[ -f "$marker" ]]; then
            device_id="$(cat "$marker")"
            find "$HOME/Library/Logs/DiagnosticReports" -type f -name 'Pact*' -newer "$marker" \
                -exec grep -l -F "$device_id" {} + | while IFS= read -r report; do
                cp "$report" "$reports"
            done || true
        fi
        ls -l "$reports"
        ;;
    delete)
        if [[ -f "$marker" ]]; then
            device_id="$(cat "$marker")"
            xcrun simctl shutdown "$device_id" || true
            xcrun simctl delete "$device_id" || echo "The device $device_id stays. The next create deletes it."
            rm -f "$marker"
        fi
        ;;
    *)
        echo "usage: simulator.sh create NAME VERSION | collect | delete" >&2
        exit 2
        ;;
esac
