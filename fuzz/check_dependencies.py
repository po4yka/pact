# SPDX-License-Identifier: MPL-2.0
"""Run cargo deny and cargo vet on the separate fuzz workspace.

The fuzz workspace has its own `Cargo.lock`, so the root checks do not see
its dependency graph. This script applies the root policies to that graph.
It adds only what the fuzz workspace needs: the NCSA license of the libFuzzer
source in libfuzzer-sys, and the "safe-to-run" criteria for pact-fuzz, because
the fuzz targets run only on development and CI hosts and never ship. The
exemptions of the fuzz-only crates are in `supply-chain/config.toml`. The
policy goes before the first exemption, because `cargo vet` requires this
table order.
"""

import shutil
import subprocess
import sys
import tempfile
import tomllib
from pathlib import Path

FUZZ = Path(__file__).resolve().parent
ROOT = FUZZ.parent
LICENSES = (("libfuzzer-sys@0.4.13", "NCSA"),)
POLICY = (
    "[policy.pact-fuzz]\n"
    'criteria = "safe-to-run"\n'
    'notes = "The fuzz targets run only on development and CI hosts and never ship."\n\n'
)
EXEMPTIONS = "[[exemptions."


def deny_policy() -> str:
    base = (ROOT / "deny.toml").read_text()
    expected = tomllib.loads(base)
    additions = [{"crate": name, "allow": [license_id]} for name, license_id in LICENSES]
    expected["licenses"]["exceptions"][:0] = additions
    entries = "".join(f'  {{ crate = "{name}", allow = ["{license_id}"] }},\n' for name, license_id in LICENSES)
    policy = base.replace("exceptions = [\n", "exceptions = [\n" + entries, 1)
    if tomllib.loads(policy) != expected:
        raise ValueError("Cannot extend the workspace license policy for the fuzz workspace")
    return policy


def vet_store(directory: Path) -> Path:
    store = directory / "supply-chain"
    shutil.copytree(ROOT / "supply-chain", store)
    config = store / "config.toml"
    base = config.read_text()
    if "policy" in tomllib.loads(base):
        raise ValueError("The root vet store has a policy table; merge the pact-fuzz policy into it")
    position = base.index(EXEMPTIONS)
    config.write_text(base[:position] + POLICY + base[position:])
    return store


def main() -> int:
    with tempfile.TemporaryDirectory() as tmp:
        directory = Path(tmp)
        deny = directory / "deny.toml"
        deny.write_text(deny_policy())
        commands = (
            ["cargo", "deny", "--locked", "--config", str(deny), "check"],
            ["cargo", "vet", "--locked", "--store-path", str(vet_store(directory))],
        )
        status = 0
        for command in commands:
            status = subprocess.call(command, cwd=FUZZ) or status
        return status


if __name__ == "__main__":
    sys.exit(main())
