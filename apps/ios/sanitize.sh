#!/usr/bin/env bash
# SPDX-License-Identifier: MPL-2.0

set -euo pipefail

case "$*" in
    address|thread) exec "$(dirname "$0")/test.sh" "$1" ;;
    *) echo "usage: sanitize.sh address|thread" >&2; exit 2 ;;
esac
