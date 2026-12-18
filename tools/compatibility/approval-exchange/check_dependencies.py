# SPDX-License-Identifier: MPL-2.0
"""Run cargo deny and cargo vet on the separate Stage B workspace.

`tools/workspace_dependencies.py` applies the root policies to the Stage B
dependency graph. This script adds only the ISC licenses of ring,
rustls-webpki and untrusted. The Stage B apps run on test devices, so the
graph keeps the default "safe-to-deploy" criteria. `cargo vet` uses the
Stage B store, `tools/compatibility/approval-exchange/supply-chain/`.
"""

import sys
from pathlib import Path

STAGE = Path(__file__).resolve().parent
sys.path.insert(0, str(STAGE.parents[2] / "tools"))

from workspace_dependencies import check  # noqa: E402

LICENSES = (
    ("ring@0.17.14", "ISC"),
    ("rustls-webpki@0.103.17", "ISC"),
    ("untrusted@0.9.0", "ISC"),
)

if __name__ == "__main__":
    sys.exit(check(STAGE, LICENSES))
