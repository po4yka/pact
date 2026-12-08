<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-033: Exact text handling in the agent hook scripts

- Status: Accepted; partly superseded on 2026-12-08. The [audit of the agent-facing text](../research/2026-12-08-agent-text-audit.md) deleted `codex_agents.py`, `test_codex_agents.py`, and the verdict check of `subagent_stop_log.py`. The decisions about these files no longer apply.
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

The scripts in `.claude/hooks/` read and write text that comes from agents, from agent definitions, and from transcripts. A small error in text handling changes data without a message. The scripts use the Python standard library only (Python 3.9 or later).

## Decision

- The REUSE tag in `codex_agents.py` is split in the source. REUSE reads each line that has the whole tag as a license declaration. The line of the generator that builds the tag for the generated files is not such a declaration.
- `codex_agents.py` splits text with `split("\n")` and not with `splitlines()`. `splitlines()` also splits on other characters, for example form feed and U+2028. The join that follows would then change those characters without a message.
- `codex_agents.py` escapes each backslash and each quote when it writes a multi-line basic TOML string. A multi-line basic string accepts both escapes. No run of three quotes can then close the string early.
- `subagent_stop_log.py` keeps only the last assistant turn when it reads the final message. An earlier report, for example one before a `SendMessage` continuation, MUST NOT count.
- `test_codex_agents.py` reads TOML with the standard library on Python 3.11 and later only. Python 3.9 and 3.10 have no TOML parser in the standard library, and the hooks do not add a dependency for this.

## Consequences

- A change of the generator keeps the line split, the escaping, and the split tag. The hook tests (`python3 -m unittest discover -s .claude/hooks`) cover them.
- A change of the final-message reader keeps the last-turn rule.
- A test that needs a TOML parser on an older Python skips or uses another check. It does not add a dependency.

## Code

- `.claude/hooks/codex_agents.py` (deleted on 2026-12-08): the SPDX tag of the generated files, the line split, and the TOML string escape.
- `.claude/hooks/subagent_stop_log.py`: the selection of the last assistant turn.
- `.claude/hooks/test_codex_agents.py` (deleted on 2026-12-08): the TOML parser import.
