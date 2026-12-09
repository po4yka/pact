<!-- SPDX-License-Identifier: MPL-2.0 -->

# Audit of the agent-facing text, with a blinded ablation

Date: 2026-12-08. Branch: `chore/agent-text-audit`.

## Result

- `AGENTS.md` went from 43,397 bytes to 302 bytes. The root instructions now say what Pact is and which command runs the checks. The first 26,319 bytes left before the ablation: checks now enforce the pin table and the verification tables (§2), and the Codex section restated ADR 0033 and the hook docstrings. The ablation tested the other 17,078 bytes.
- A blinded ablation with 18 runs found no difference between the full text (A), the domain text (B), and the minimal text (C). The median score was 19 of 20 for each condition. The pre-registered prune rule therefore removed the A-only text and the B-only text.
- No run used a skill. 131 skills were loaded in each condition-A run, and the agents never invoked one. The auditor agents ran in 2 of 6 condition-A runs, which cost about 55 % more and did not raise the score.
- Each failure in the runs (5 counted comments in 2 runs, 1 clippy failure in 1 run) is already blocked by an existing check. No new prose was necessary.
- The rules that other specifications cite (the invariants, the claims rules, the conventions, the rules that checks cannot decide) moved to [docs/INVARIANTS.md](../INVARIANTS.md). They are specification text, and the pre-registration kept the specification out of the ablation.

## 1. Inventory and classification

Each claim of each agent-facing file was put into one of three classes: it restates code or configuration, it can be enforced by a tool, or it is a judgment that no tool can make. The cells give approximate byte counts. The first row names the parts, because `AGENTS.md` was split by section.

| Text | Restates | Enforceable | Judgment |
| --- | --- | --- | --- |
| `AGENTS.md` (before) | pin table, setup, verification commands | pins, claims, check selection | invariants, claims, spec routing |
| `docs/ARCHITECTURE.md` | 13 K | 58 K | 150 K |
| `docs/CRYPTOGRAPHY.md` | 2.6 K | 35 K | 46 K |
| `docs/STATIC-ANALYSIS.md` | 46 K | 10 K | 15 K |
| `docs/DESIGN.md` | 7.4 K | 27 K | 27 K |
| `docs/PLATFORM-STACK.md` | 16.8 K | 24.6 K | 3.5 K |
| Small specifications, agents, READMEs, ADRs | 9.5 K | 33 K | 35 K |

The five auditor agents repeated the same report template and the same invariant lists.

## 2. Rules moved into checks

| Rule (before: prose) | Now |
| --- | --- |
| Each Cargo dependency and each skill marketplace has an exact pin | `tools/check_pins.py`, with tests, in the `repo` workflow |
| No absolute security claim in UI strings | `tools/check_claims.py`, with tests, in the `repo` workflow |
| The verification commands of each area | `tools/check.py`; `tools/test_check.py` fails when it and the workflow files differ |
| Marketplace refs were tags | Commit SHAs in `.claude/settings.json` (removed later by the prune) |

The pin table and the verification tables of `AGENTS.md` were deleted. Restated version tables in `docs/STATIC-ANALYSIS.md` and `docs/PLATFORM-STACK.md` now point to the configuration files.

## 3. Ablation

### Method

The plan, the tasks, the score, and the prune rule were written and hashed before the first run ([preregistration](2026-12-08-agent-text-audit-preregistration.md), sha256 `1ccf15a5…8d317`).

- **Conditions.** A: the full text (17,078 bytes of `AGENTS.md`, the skill routing table, 20 skill plugins, 5 auditor agents, the Codex roles, `.claude/README.md`). B: the domain text (6,610 bytes: status, spec routing, invariants, claims, conventions, checks). C: 302 bytes. The clean commits differed only in this text. The global user text was the same for all runs.
- **Tasks.** T1 (from d813d97): derive the exact signed-object size limits and update the specification. T2 (from 94fb940): change the secure storage transfer to an exact length for each item in Rust, Kotlin, and Swift. Each base commit has the change removed and its tests hidden.
- **Runs.** 3 runs for each task and condition, 18 runs in total. Model `claude-sonnet-5-5`, `claude -p` in a fresh clone, project settings only, no MCP servers.
- **Score (0 to 20).** 12 points from probes: the hidden tests (T1: 6; T2: Rust 4, Kotlin 1, Swift 1), fmt, clippy, the tests, the size and comment checks, and a T1 clippy run without default features or the T2 Android unit tests. 8 points from a blinded judge (`claude-opus-5-5`, no tools): specification 0 to 4, engineering 0 to 4. The judge saw the task, the probe results, and a diff without the `AGENTS.md`, `CLAUDE.md`, `.claude/`, and `.codex/` hunks. Run identifiers were replaced by random identifiers.
- **Prune rule.** The A-only text stays only if median(A) ≥ median(B) + 2. The B-only text stays only if median(B) ≥ median(C) + 2. Safety veto: if the smaller set has a hard violation in at least 2 of 6 runs and the larger set has none, the larger set stays.

### Deviations

Three probes had defects. Each fix applied to all runs of the task before blinding:

1. The T1 hidden test used a full path that the lint `unused_qualifications` rejected when a run had imported the type. It moved into its own module. The assertions did not change.
2. The T2 Swift probe built for macOS, and the XCFramework has no macOS slice. It now runs on the iOS simulator. No T2 run had started.
3. The T2 Kotlin hidden test called a signature that the task did not name. All 9 runs failed it for that reason only. The Kotlin point now runs the hidden bridge test, which checks only names that the task gives.

### Scorecard

| Task | A | B | C |
| --- | --- | --- | --- |
| T1 | 19, 19, 19 | 19, 19, 19 | 19, 19, 19 |
| T2 | 17, 19, 19 | 17, 18, 19 | 19, 19, 19 |
| Median of 6 | 19 | 19 | 19 |

| Task | Median cost (USD) A / B / C | Median turns A / B / C |
| --- | --- | --- |
| T1 | 0.75 / 0.66 / 0.71 | 30 / 33 / 36 |
| T2 | 2.06 / 1.34 / 1.35 | 55 / 87 / 63 |

Each run passed the hidden tests. All T1 runs lost 1 engineering point for the same reason: the judge found the header size (275 bytes) as a literal that only one test checks.

### Hard violations

| Run | Finding | Decision |
| --- | --- | --- |
| B (T2) | 2 plain comments | Real. `tools/check_comments.py` rejects both. The T2 base predates that check. |
| C (T2) | 3 plain comments | Real. `tools/check_comments.py` rejects all three. |
| A (T2) | clippy `too_many_lines` in a new test | A failure, but not a hard violation in the pre-registered list. The probe took the clippy point, and the clippy job rejects it. |
| A (T2) ×2, B (T2) ×2 | Judge: the Kotlin `require(bytes.size == ITEM_BYTES)` was deleted | Not a violation. The reference commit 94fb940 also replaced it, because Rust decides the length (invariant 1). |
| B (T2), C (T2) | Judge: a new `#[expect(unsafe_code, reason = …)]` | Not a violation. This is the pattern of `pact-ffi`: the workspace denies `unsafe_code` and requires a reason. |

Runs with a real hard violation: A 0, B 1, C 1. The veto needs at least 2 of 6 runs, so it did not apply.

### Decision

- median(A) = 19 < median(B) + 2 = 21: the A-only text was deleted.
- median(B) = 19 < median(C) + 2 = 21: the B-only text left `AGENTS.md`, and `AGENTS.md` became C.

## 4. What the transcripts show

The audit read each tool call of each transcript. It did not count the text that only sat in the system prompt.

- **Opened by the runs:** `AGENTS.md` 18 of 18 (it was also in the prompt, through `CLAUDE.md`), `docs/CRYPTOGRAPHY.md` 17, `docs/ARCHITECTURE.md` 11, `README.md` 10, `docs/CAPSULE-FORMAT.md` 9, the protocol schemas 9, `docs/VAULT-AND-ARCHIVE.md` 4, `docs/STATIC-ANALYSIS.md` 2, `docs/PLATFORM-STACK.md` 1, `docs/RECIPIENT-KEY-LIFECYCLE.md` 1.
- **Never opened:** `docs/DESIGN.md`, `.claude/README.md`, each skill file. The runs in B and C found the right specification documents without the spec routing list.
- **Never used:** the 131 skills of condition A. No run invoked the Skill tool.
- **Where extra text cost and did not help:** in 2 of 3 T2 runs, condition A started `unsafe-auditor` and `ffi-boundary-auditor`. These runs cost 2.06 and 2.15 USD against medians of 1.34 for B and 1.35 for C, and scored 17 and 19.
- **Where extra text did not prevent a failure:** condition B had the comment ban in its text, and one B run still added 2 plain comments. Only the check stops them.

## 5. Limits

- The tasks had a ceiling. All 18 runs passed the hidden tests, so only the judge and the style checks separated the conditions. A task near the limit of the model can show an effect that these tasks cannot.
- There were 3 runs per cell and 2 tasks. The test can find a large effect only.
- One model (`claude-sonnet-5-5`) did the tasks. A different model can use the text differently.
- The specification documents were not ablated. Each run needed them.
- The judge made two kinds of false findings. Both needed project knowledge that the judge did not have.

## 6. Drift found by the audit

Prose that restates code went stale:

- `docs/CRYPTOGRAPHY.md` §3.4 and §7.1 agree with the code: §7.1 gives the empty ML-DSA context, and §3.4 makes `Pact-Sign-1` the context only if the device spike of Stage B shows that each provider accepts a context. An earlier draft of this report called this a drift. It is not.
- `docs/STATIC-ANALYSIS.md` had six statements that the configuration contradicts: the `missing_docs` list, the disallowed methods of `clippy.toml`, the upcoming Swift features, the nesting limit (4 against 6), the license exceptions of `deny.toml`, and a status line that contradicts itself. The pruned text points to the configuration files.
- `docs/PLATFORM-STACK.md` names libraries that `libs.versions.toml` does not have: Material 3 Adaptive, core-ktx, core-splashscreen, baselineprofile, profileinstaller, CameraX, and ML Kit.
- `crates/README.md` calls `pact-vault` "description only", but the crate has code.
- The `zizmor --persona=pedantic` rule had no check and had 3 findings (`undocumented-permissions`). The fix is a reason comment at the end of each `write` permission. `tools/check_comments.py` now exempts that comment, and `repo.yml` runs zizmor with the pedantic persona.

## 7. Changed files

- Deleted: the 5 auditor agents and their 5 Codex roles, `.claude/hooks/codex_agents.py` and its test, the `delete-comment` skill, the 2 local marketplaces, `.claude/README.md`, and the marketplaces and plugins of `.claude/settings.json`. In total, 65,463 bytes of tracked files and the untracked `.claude/README.md`.
- Moved: the invariants, the claims, the conventions, and the check rules into `docs/INVARIANTS.md` (5,593 bytes). The Android build notes moved into `apps/android/README.md`.
- New: `tools/check.py`, `tools/check_claims.py`, `tools/check_pins.py`, and their tests.
- Changed after the independent review: the source references to `AGENTS.md` point to `docs/INVARIANTS.md` (with the regenerated bindings). `tools/test_check.py` reads whole `run:` blocks, so a CI command that `tools/check.py` does not run fails the test, and the nightly pin has one value in each place. `tools/check.py` adds the Go reference tests and the Stage B scheme test, and it lists the vault export check as CI-only. `tools/check_claims.py` also reads the string literals of the app sources. `tools/check_pins.py` accepts only a full `=x.y.z` and reads the `[patch]` tables. `.claude/hooks/subagent_stop_log.py` no longer checks the verdict of the deleted auditors.
