<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-022: Vault setup order and database open rules

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

First setup creates a staged database, protects slots, and writes an anchor. A crash or a background transition can stop it at any point. The order of the steps decides whether a resumed setup finds a consistent state.

## Decision

- The controller snapshots the epoch before it does I/O. A background transition while it waits for a file or generates an ID then also cancels setup and unlock.
- Only a crash between a commit and its anchor leaves the previous version alone.
- Setup writes the anchor before the DEK. A resumed setup then always finds an anchor, and the write removes an anchor of an earlier vault.
- Setup creates the staged database before it protects a slot, and only after all four slots report absence. With an empty file, require all four key slots to report absence. An earlier setup can leave an anchor before it protects the DEK.
- A staged database can be a copy of a published vault. Before protecting a key, setup writes the exact anchor of the staged snapshot to both protected anchor slots. Only this pair permits cleanup after an A slot presence failure. The confirmation removes the duplicate before publication. With only one anchor, intact keys can still pass the normal confirmation.
- Without a staged database, a seed is the state of a lost vault.
- If DEK A is absent, delete seed A only when both protected anchors match the generation-1 staged snapshot. A present DEK that fails to authenticate the snapshot stops setup.
- Healthy A slots of a vault whose live database is gone stay for a separate recovery.
- The setup reserves the file with `create_new`, so setup cannot reopen or replace a vault. It first establishes that all protected slots are empty.
- Setup enables WAL on an empty file before its first write, so each vault with pages is already in WAL mode. The code never writes a different file before its schema is checked.
- The connection enters WAL mode as a reader before the platform applies per-file attributes. It keeps its opened sidecars until it closes.
- A child process holds a copy of the open file between its fork and exec.
- Check for the live database and its sidecars before setup and immediately before the rename. A remaining WAL can contain an older authenticated snapshot. The rename to the live database publishes setup. Before release, compare the reopened bootstrap and its protected anchor with the expected snapshot. A failure of the parent directory sync, a failed confirmation or a session lock after that point returns `OutcomeUnknown`. Earlier setup errors keep their original category.
- After the commit of a change, the change is durable. A failure of the confirmation, the anchor write, or the deletion of the retired slot is then reported as `OutcomeUnknown`, never as a failure of the change.
- After a live commit, retry a failed anchor replacement once. Once the new anchor is protected, retry only the deletion of the previous one. A failed deletion can have removed the previous anchor. If a locked device or a closed session prevents completion, the next open checks both slots ([VAULT-AND-ARCHIVE.md](../VAULT-AND-ARCHIVE.md), the anchor table).
- The lease test needs no guard against spawned processes. A child that another test spawns can copy the lock descriptor, but the drop of the lease unlocks each copy, so the next acquire cannot see `StaleState`.

## Consequences

A change of the setup steps MUST keep the order: epoch snapshot, absence check of the four key slots, staged database, anchor, then DEK. A reviewer checks the crash points between each pair of steps.

## Code

- `crates/pact-vault/src/controller.rs`: the epoch snapshot and the commit-anchor window
- `crates/pact-vault/src/controller/setup.rs`: the anchor write, the slot absence check, the lost-vault seed cases
- `crates/pact-vault/src/controller/tests.rs`: the interrupted-setup and healthy-slot tests
- `crates/pact-vault/src/database.rs`: file creation, WAL entry, and the fork note
- `crates/pact-vault/src/controller.rs`: the error mapping after `commit` and the anchor retry in `release`
- `crates/pact-vault/src/database.rs`: the lease test after `publish`
