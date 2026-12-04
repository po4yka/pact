<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-026: Build profile and repository configuration choices

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

Cargo, REUSE, and cargo-deny settings have reasons that a comment would have held.

## Decision

- The shipped library profiles keep the symbols and the line tables, so a native crash report has Rust file and line data. The application build strips the packaged copy.
- The workspace crates refer to each other by path, without a version. They are not published (`publish = false`), so `deny.toml` does not need a version rule for them.
- Xcode and Gradle write some files and remove a comment that they do not know, so REUSE annotates them in `REUSE.toml`.
- `cargo vet` writes its files again on each change of the audits, so REUSE annotates them.
- For some files REUSE cannot parse the text as a license expression, because the file text contains a quoted example. For these files only, REUSE uses the annotation and ignores the file text.

## Consequences

A new generated file gets a REUSE annotation, not a comment. A change to the release profile MUST keep the symbols in the unstripped library.

## Code

- `Cargo.toml`: the shipped library profiles
- `REUSE.toml`: the annotations of tool-written and quoted files
- `deny.toml`: the workspace path dependencies
