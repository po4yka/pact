<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-024: Protocol test data provenance and parser facts

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

Tests and parsers in the protocol crates carry facts that a reader cannot see from the code.

## Decision

- The amount split is in range, because the digits are ASCII and outnumber the minor unit.
- The positive request vectors come from an independent CBOR encoder, not `pact-codec`. It wrote them from the table of `protocol/schemas/approval-request.md`.
- The request terms in the tests are public test data. The assertion message does not print them.
- The vault test derives its reference key with the Python 3 standard library: HKDF-SHA-512 with `hmac` and `hashlib`, L = 32.

## Consequences

A new vector comes from an encoder that is independent of the code under test. A failed assertion MUST NOT print request terms.

## Code

- `crates/pact-protocol/src/money.rs`: the minor-unit split
- `crates/pact-protocol/src/request/tests.rs`: the positive vectors and the term assertions
- `crates/pact-crypto/src/vault/tests.rs`: the HKDF reference
