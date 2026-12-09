<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-036: CBOR nesting depth, array limit, and evidence check

- Status: Accepted
- Date: 2026-12-09
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

[CRYPTOGRAPHY.md §5.3](../CRYPTOGRAPHY.md#53-limits-of-the-first-version) gave a nesting depth of 16 without a method to count it. [§5.1](../CRYPTOGRAPHY.md#51-deterministic-serialization) requires a limit on the number of elements, but §5.3 gave a limit only for the fields of one map. [CAPSULE-FORMAT.md](../CAPSULE-FORMAT.md) required schema-valid evidence and a registered evidence limit. Only the approval response has a candidate evidence schema, the [Android proof v1](../../protocol/schemas/approval-response.md#android-proof-v1). The [signed object registry](../../protocol/schemas/signed-object.md#open) lists the evidence of the other message types as open. The Rust decoders follow fixed schemas, so these gaps apply to a decoder without a schema: the Go reference in `tools/compatibility/cbor_test.go` and a future evidence check. The project owner decided the three questions on 9 December 2026.

## Decision

- **Depth.** The root item has depth 1. An element of an array and a value of a map have the depth of their container plus 1. A map key does not add depth. An item at a depth of more than 16 is rejected. Thus 15 nested arrays around a scalar are accepted, and 16 nested arrays around a scalar are rejected. The Go reference already counts this way.
- **Arrays.** Each schema states the bound of each array. A decoder without a schema rejects an array with more than 64 elements, the same limit as for the fields of one map.
- **Evidence.** A message type with an evidence schema also checks the evidence by that schema: today only the Android proof v1 of the approval response. For the other message types, a check of present evidence covers the canonical encoding, the depth, the field and element limits, and the size limit of the enclosing object. Their evidence schemas stay open until the protocol freeze.

## Consequences

- Each Rust decoder reads an array with an exact length or a stated bound of 12 or less, for example the routes array of the vault recipient codec (`routes::LIMIT` is 10). A future schema with an array of more than 64 elements states its bound.
- An attestation chain has 2 to 8 certificates (`tools/compatibility/approval-exchange/src/attestation.rs`), so the array limit permits it. The final limits are refined on real attestation chains ([CRYPTOGRAPHY.md §5.3](../CRYPTOGRAPHY.md#53-limits-of-the-first-version)).
- An evidence schema of another message type, when registered, adds a schema check and its own limits to the evidence rule of [CAPSULE-FORMAT.md](../CAPSULE-FORMAT.md).

## Code

- `tools/compatibility/cbor_test.go`: `maxDepth`, `maxMapFields`, `maxArrayElements`, `item`, and the vectors of `TestCanonicalItem`.
