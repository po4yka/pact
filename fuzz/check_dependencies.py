# SPDX-License-Identifier: MPL-2.0
"""Run cargo deny and cargo vet on the separate fuzz workspace.

`tools/workspace_dependencies.py` applies the root policies to the fuzz
dependency graph. This script adds only what the fuzz workspace needs: the
NCSA license of the libFuzzer source in libfuzzer-sys, and the "safe-to-run"
criteria for pact-fuzz, because the fuzz targets run only on development and
CI hosts and never ship. The exemptions of the fuzz-only crates are in
`supply-chain/config.toml`. The policy goes before the first exemption,
because `cargo vet` requires this table order.
"""

import shutil
import sys
import tomllib
from pathlib import Path

FUZZ = Path(__file__).resolve().parent
sys.path.insert(0, str(FUZZ.parent / "tools"))

from workspace_dependencies import STORE, check  # noqa: E402

LICENSES = (("libfuzzer-sys@0.4.13", "NCSA"),)
POLICY = (
    "[policy.pact-fuzz]\n"
    'criteria = "safe-to-run"\n'
    'notes = "The fuzz targets run only on development and CI hosts and never ship."\n\n'
)
EXEMPTIONS = "[[exemptions."


def vet_store(directory: Path) -> Path:
    store = directory / "supply-chain"
    shutil.copytree(STORE, store)
    config = store / "config.toml"
    base = config.read_text()
    if "policy" in tomllib.loads(base):
        raise ValueError("The root vet store has a policy table; merge the pact-fuzz policy into it")
    position = base.index(EXEMPTIONS)
    config.write_text(base[:position] + POLICY + base[position:])
    return store


if __name__ == "__main__":
    sys.exit(check(FUZZ, LICENSES, vet_store))
