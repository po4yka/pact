# SPDX-License-Identifier: MPL-2.0
"""Run cargo deny and cargo vet on the separate fuzz workspace.

`tools/workspace_dependencies.py` applies the root `deny.toml` to the fuzz
dependency graph. This script adds only the NCSA license of the libFuzzer
source in libfuzzer-sys. `cargo vet` uses the fuzz store, `fuzz/supply-chain/`.
Its policy sets the "safe-to-run" criteria for pact-fuzz, because the fuzz
targets run only on development and CI hosts and never ship.
"""

import sys
from pathlib import Path

FUZZ = Path(__file__).resolve().parent
sys.path.insert(0, str(FUZZ.parent / "tools"))

from workspace_dependencies import check  # noqa: E402

LICENSES = (("libfuzzer-sys@0.4.13", "NCSA"),)

if __name__ == "__main__":
    sys.exit(check(FUZZ, LICENSES))
