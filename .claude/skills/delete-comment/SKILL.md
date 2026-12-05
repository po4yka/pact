---
name: delete-comment
description: "Remove the comments that tools/check_comments.py still counts: classify each one as a tautology, stale, an excuse, or a decision record, then delete it, file an issue, or move it into an ADR, and lower the comment budget. Use for /delete-comment, 'delete comments', 'lower the comment budget', or a red check_comments job."
argument-hint: "[path or directory ...]"
---

<!-- SPDX-License-Identifier: MPL-2.0 -->

# Delete comments

Pact bans comments (`docs/STATIC-ANALYSIS.md` §6.7). `tools/comment_budget.json` holds the comment lines that existed before the ban; its counts only go down. This skill removes the remaining comments and lowers the budget.

The specification and `AGENTS.md` win over this skill. Do not edit `protocol/`, the generated UniFFI bindings, or `tools/check_comments.py` here.

## 1. Pick the scope

- With arguments: the files or directories the user named.
- Without arguments: the files with the largest budget first, about 100 comment lines per run. Read `tools/comment_budget.json`.
- With a red `check_comments` job: the files the job names. A file over its budget has a new comment; a file under its budget only needs step 5.

Print the counted comments of the scope: `python3 tools/check_comments.py --list <files>`. Exempt comments (doc comments, SPDX lines, `SAFETY:`, tool directives, suppression reasons, pinned-action versions) are not listed. Do not touch them.

## 2. Classify each comment unit

A unit is a run of adjacent comment lines, or one trailing comment. Read the code around it, and the file or document it names, before you decide.

| Kind | Test | Action |
| --- | --- | --- |
| Tautology | The code, a name, a doc comment, or a README already says it. Section labels (`// MARK:`) are tautologies. | Delete. |
| Stale | It describes a version, path, tool, file, or behavior that is no longer true. Prove it with `rg` or by reading the target. | Delete. |
| Excuse | It justifies a workaround, a hack, a TODO, "for now", "until X", a fallback, a retry or sleep, a disabled check, or duplicated logic. | Delete, then file an issue (step 3). |
| Decision record | It records an important, non-obvious decision: why this approach and not the obvious one, a platform constraint, an ordering or security requirement. | If the cited `docs/*.md` section already states it, delete. Otherwise move it into an ADR (step 4), then delete. |
| Usage text | How to run a script, its arguments, its exit codes. | Move it into the nearest README unless the README says it, then delete. |
| Required | A tool, a license, or a rule needs it and the exemptions miss it. | Keep it. Tell the user, and propose an exemption in `tools/check_comments.py` with a test. |

When a unit mixes kinds, keep the decision or the excuse and delete the whole unit.

Remove only comment text. Do not change code. Leave no trailing whitespace and no two blank lines in a row.

## 3. File an issue for each excuse

Merge excuses that describe the same workaround into one issue. Before you file, search for an open issue: `gh issue list --search "<words>" --state open`. File with:

```bash
gh issue create --title "<imperative fix, under 72 characters>" --label tech-debt --body-file <file>
```

The body has three short parts: the location (`path:line` at the current commit), the removed comment in a quote block, and the problem and the proper fix in Simplified Technical English. If the label does not exist, file without it. Report the issue URLs to the user.

## 4. Write an ADR for each new decision

ADRs are `docs/adr/NNNN-<slug>.md`. The number continues the register of `docs/ARCHITECTURE.md` §20 (the next free `ADR-NNN`). Copy the shape of an existing file in `docs/adr/`: the SPDX line, the title, Status, Context, Decision, Consequences, and the code locations. Merge related comments into one ADR. Then add one row to the register in §20 that links to the file. Use Simplified Technical English.

## 5. Lower the budget and check

```bash
python3 tools/check_comments.py --update
python3 tools/check_comments.py
python3 -m unittest discover -s tools
```

Then run the checks of each part that the change touched (`AGENTS.md`, section "Verification"): at least the formatter of each language, `typos`, `reuse lint`, and the offline link check when a document changed.

## 6. Report

Give the user a table of counts by kind, the comment lines deleted, the new budget total, the issue URLs, and the new ADRs. Name each comment you kept as Required, with its reason.
