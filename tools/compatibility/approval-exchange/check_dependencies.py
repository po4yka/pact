# SPDX-License-Identifier: MPL-2.0

import subprocess
import sys
import tempfile
import tomllib
from pathlib import Path

STAGE = Path(__file__).resolve().parent
LICENSES = (
    ("curve25519-dalek@5.1.0", "BSD-3-Clause"),
    ("x25519-dalek@3.0.0", "BSD-3-Clause"),
    ("ring@0.17.14", "ISC"),
    ("rustls-webpki@0.103.17", "ISC"),
    ("untrusted@0.9.0", "ISC"),
)


def stage_policy():
    base = (STAGE.parents[2] / "deny.toml").read_text()
    expected = tomllib.loads(base)
    additions = [{"crate": name, "allow": [license_id]} for name, license_id in LICENSES]
    expected["licenses"]["exceptions"][:0] = additions
    entries = "".join(
        f'  {{ crate = "{name}", allow = ["{license_id}"] }},\n'
        for name, license_id in LICENSES
    )
    policy = base.replace("exceptions = [\n", "exceptions = [\n" + entries, 1)
    if tomllib.loads(policy) != expected:
        raise ValueError("Cannot extend the workspace license policy for Stage B")
    return policy


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as tmp:
        config = Path(tmp) / "deny.toml"
        config.write_text(stage_policy())
        sys.exit(subprocess.call(
            ["cargo", "deny", "--locked", "check", "--config", str(config), *sys.argv[1:]],
            cwd=STAGE,
        ))
