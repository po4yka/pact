#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

# Draws the icons of the debug, beta and RC builds from Pact/AppIcon.icon.
# It needs blueprint 1.5.0: brew install mustafanatur/tap/blueprint

set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/Pact"
descriptor="$(mktemp)"
trap 'rm -f "$descriptor"' EXIT

draw() {
    local icon="AppIcon$1.icon"
    shift
    blueprint AppIcon.icon --no-open --output "$icon" "$@"
    # Xcode accepts at most four groups. The mark, the badge and the paper have five.
    jq '(.groups | map(select(.name != "Badge" and .name != "Blueprint Paper"))) as $mark
        | .groups = (.groups | map(select(.name == "Badge")))
            + [$mark[0] + {name: "Drawing", layers: ($mark | map(.layers) | add)}]
            + (.groups | map(select(.name == "Blueprint Paper")))' "$icon/icon.json" >"$descriptor"
    cat "$descriptor" >"$icon/icon.json"
}

# Keep the runs in sequence: parallel runs can fill a layer with white and report no error.
draw Debug
draw Beta --badge BETA --color "#FFB74D,#FB8C00,#E65100"
draw RC --badge RC --color "#A78BFA,#8B5CF6,#6D28D9"
