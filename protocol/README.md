<!-- SPDX-License-Identifier: MPL-2.0 -->

# Protocol

This directory will contain the frozen protocol of Pact as data that does not depend on a programming language (`docs/ARCHITECTURE.md` §4.5).

| Directory | Purpose |
| --- | --- |
| `schemas/` | The message schemas with their field registry |
| `profiles/` | The pinned cryptographic profiles |
| `vectors/` | The positive and negative test vectors |
| `threat-model/` | The threat analysis |

`schemas/` has the candidate schema of the approval request. The other directories are empty at this time. The protocol is not frozen: Stage A of `docs/ARCHITECTURE.md` §18.1 is not complete. The specification in `docs/` leads.
