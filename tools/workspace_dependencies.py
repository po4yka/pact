# SPDX-License-Identifier: MPL-2.0
"""Apply the root dependency policies to a separate Cargo workspace.

The fuzz workspace and the Stage B workspace have their own `Cargo.lock`, so
the root `cargo deny` and `cargo vet` do not see their dependency graphs.
`check` runs both tools in such a workspace with the root `deny.toml` and the
root `supply-chain/` store. The caller gives the license exceptions that only
that workspace needs, and it can give a temporary copy of the vet store.
"""

import subprocess
import tempfile
import tomllib
from collections.abc import Callable, Sequence
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
STORE = ROOT / "supply-chain"

License = tuple[str, str]


def deny_policy(licenses: Sequence[License], workspace: str) -> str:
    """Return the root `deny.toml` with the license exceptions added at the start."""
    base = (ROOT / "deny.toml").read_text()
    expected = tomllib.loads(base)
    additions = [{"crate": name, "allow": [license_id]} for name, license_id in licenses]
    expected["licenses"]["exceptions"][:0] = additions
    entries = "".join(f'  {{ crate = "{name}", allow = ["{license_id}"] }},\n' for name, license_id in licenses)
    policy = base.replace("exceptions = [\n", "exceptions = [\n" + entries, 1)
    if tomllib.loads(policy) != expected:
        raise ValueError(f"Cannot extend the workspace license policy for {workspace}")
    return policy


def check(
    workspace: Path,
    licenses: Sequence[License],
    vet_store: Callable[[Path], Path] = lambda directory: STORE,
) -> int:
    """Run cargo deny and cargo vet in `workspace`. Return the first failed status, else 0.

    `vet_store` gets a temporary directory and returns the store path. The
    default is the root store, which the check does not change.
    """
    with tempfile.TemporaryDirectory() as tmp:
        directory = Path(tmp)
        deny = directory / "deny.toml"
        deny.write_text(deny_policy(licenses, workspace.name))
        commands = (
            ["cargo", "deny", "--locked", "--config", str(deny), "check"],
            ["cargo", "vet", "--locked", "--store-path", str(vet_store(directory))],
        )
        status = 0
        for command in commands:
            status = subprocess.call(command, cwd=workspace) or status
        return status
