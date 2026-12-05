<!-- SPDX-License-Identifier: MPL-2.0 -->

# Schemas

This directory will contain the message schemas of Pact with the registry of the integer field keys (`docs/CRYPTOGRAPHY.md` §5.1).

The constructions in `docs/ARCHITECTURE.md` and `docs/CRYPTOGRAPHY.md` are candidates, not a frozen wire format. Each schema of this directory is a candidate until Stage A (`docs/ARCHITECTURE.md` §18.1).

| Schema | Implementation |
| --- | --- |
| [ApprovalRequest](approval-request.md) | `crates/pact-protocol/src/request.rs`, with the bounded reader of `crates/pact-codec` |
| [Signed object](signed-object.md) | `crates/pact-protocol/src/signed.rs`, with the verifier of `crates/pact-crypto` |
