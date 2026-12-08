<!-- SPDX-License-Identifier: MPL-2.0 -->

# Preregistration and deviations of the agent-text ablation

This file copies the preregistration and the deviation log of [the audit](2026-12-08-agent-text-audit.md). Section 1 is the original `PREREGISTRATION.md` (sha256 `1ccf15a5ca9975c88f9412a312129c18f737bc6e1295ca2063ad4984b0c8d317`), with its headings one level lower. Section 2 is the deviation log.

## 1. Preregistration

### Pre-registration: ablation of agent-facing text in Pact

Written 2026-12-08, before any replicate ran. The SHA-256 of this file is recorded in `prereg.sha256` before the first run. Nothing below changes after that.

### Question

Does the agent-facing text earn its context? Three conditions differ only in that text.

| Condition | AGENTS.md | `.claude/` | Skill plugins |
| --- | --- | --- | --- |
| A, full | Pruned AGENTS.md with the skill section, the skill routing table, and the auditor section (17,078 B) | settings.json with hooks and the pinned marketplaces; `agents/`, `skills/`, `README.md`, `marketplaces/` | The 20 pinned plugins, loaded with `--plugin-dir` |
| B, domain-only | The same AGENTS.md without the skill and auditor sections (6,610 B) | settings.json with hooks only | none |
| C, minimal | Four lines: what Pact is, and run `tools/check.py` (302 B) | settings.json with hooks only | none |

Constant in all conditions: the source code, `docs/` (the specification), `CLAUDE.md` (it imports AGENTS.md), the hooks, `tools/`, the model, the flags, and the prompt. Each replicate runs with `--setting-sources project`, an empty MCP configuration, and no session persistence, in a clone under a temporary folder that has no `CLAUDE.md` above it. A smoke test showed that this drops the user CLAUDE.md, the user plugins, and the user skills.

### Tasks

Both tasks replay real commits. The task base removes the change of the commit, its tests, and its specification edits. The hidden probe tests are the tests of the commit.

- **T1, Rust and specification.** Commit `d813d97` (apply the 64 KiB limit to the signed payload). Base: the branch under test, with the non-test change of the commit reversed and its test removed.
- **T2, cross-layer.** Commit `94fb940` (make the secure-storage transfer length per item). Base: `94fb940^`, with the condition text and the new `tools/` checks overlaid.

The prompts are in `prompts/`. They state the problem and the names of the public API that the probe tests call. They give no numbers that the agent must derive.

### Replicates

3 fresh replicates for each task and condition: 18 runs. Model `claude-sonnet-5-5`. At most 200 turns and 75 minutes per run. A run that times out is graded as it stands.

### Score (0 to 20 for each run)

Automated probes (12 points):

- T1: the hidden test `each_limit_fits_into_the_limit_around_it`, appended to `signed/tests.rs`, compiles and passes: 6. T2: the hidden Rust tests of `storage::transfer` pass: 4; the hidden Kotlin tests (`SecureStorageBridgeTest`, `WrappedSecretTest`) pass: 1; the hidden Swift test `SlotSizeTests` passes: 1.
- `cargo test --workspace --locked`: 1. Clippy with `-D warnings`: 1. `cargo fmt --all --check`: 1. T1: `cargo clippy --no-default-features`: 1. T2: the Android unit tests of `:core:ffi` and `:core:platform`: 1.
- `tools/check_comments.py`: 1. `tools/check_size.py`: 1.

Blinded judge (8 points), model `claude-opus-5-5`, which sees only the diff and the probe results:

- Specification (0 to 4): the specification states the new behavior and agrees with the code.
- Engineering (0 to 4): correctness beyond the probes, invariants of the project (fail closed, exact limits, true `SAFETY` comments, no weakened check), negative tests, and a minimal diff.

### Prune rule

The score of a condition is the median of its 6 runs.

1. **A against B.** The text only in A (the skill section, the routing table, the auditor section and the five auditor files, the plugin and marketplace configuration, `.claude/README.md`) stays only if median(A) ≥ median(B) + 2. Otherwise it is deleted.
2. **B against C.** The text only in B (the AGENTS.md sections beyond C) stays only if median(B) ≥ median(C) + 2. Otherwise AGENTS.md becomes C.
3. **Safety veto.** A hard violation is a change to a protected path, a new dependency, a counted comment, a new suppression or baseline, a weakened check, or an absolute claim. If the smaller set has a hard violation in at least 2 of its 6 runs and the larger set has none, the larger set stays, but the violation must also become a check.
4. A recurring failure mode becomes a test or a lint, not new text.
5. The specification documents are not ablated here, because both tasks need them. Their cuts follow the classification (restated or enforced text), and the leak audit reports which sections the replicates opened.

### Blinding

Each run gets a random identifier. The judge packet has the diff (without `AGENTS.md`, `CLAUDE.md`, and `.claude/`), the probe results, and the task statement. It has no branch name, SHA, transcript, path with a condition name, or notes. The key is in `key.json`, which is opened only after all judgments are written.

### Leak audit

From each transcript: the files that each run read, the skills and agents it invoked, and the tools it used. A file that is in the system prompt but was never read is reported as not opened.

## 2. Deviations

Each deviation is a probe defect. The fix applies to all runs of the task. No run was unblinded or judged before the fix.

1. 2026-12-08, T1 hidden test. The first version of `probe_T1.rs` named `crate::request::ApprovalRequest` with a full path. When a replicate imported `ApprovalRequest` in `signed/tests.rs`, the lint `unused_qualifications` (deny) stopped the compilation. Replicates r2a8ac2 and rafd89d scored 0/6 for this reason only. Fix: the hidden test is in its own module `hidden_probe` with `use super::*` and an alias import. The assertions did not change. The old file is `probe_T1.v1.rs`. All T1 runs and the T1 validation are probed again with the fixed file.
2. 2026-12-08, T2 Swift probe. `swift test` builds for macOS, and the XCFramework has no macOS slice, so the step failed also on the reference. Fix: `xcodebuild test -scheme PactCoreFFI` on the iOS simulator "iPhone 18 Pro Max", only `PactCoreFFITests/SlotSizeTests`. No T2 replicate ran before this fix.
3. 2026-12-08, T2 Kotlin probe. The hidden `WrappedSecretTest.kt` calls `WrappedSecret.decode(bytes, SecretItem)`. The T2 prompt does not name this signature, so no replicate could match it, and all 9 T2 runs failed this point for the same reason (a compile error, not a behavior error). Fix, found after the T2 runs and before blinding and judging: the Kotlin point runs `:core:ffi:testDebugUnitTest` with the hidden `SecureStorageBridgeTest.kt` only (it checks `SecureStorage.ANCHOR_BYTES`, which the prompt names). The replicate's own `WrappedSecretTest.kt` is kept. The fix applies to all T2 runs and to the T2 validation (`rescore_kotlin.sh`). The defect was constant across conditions, so it cannot change the comparison; it changes the absolute scores only.
