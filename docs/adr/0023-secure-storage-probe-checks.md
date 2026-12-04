<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-023: Secure storage probe checks

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

The probe in `pact-crypto` tests that a platform provider keeps its contract. Three details of its checks have reasons that the code does not show.

## Decision

- A provider that reports success with a rejected level broke its contract, so the probe rejects.
- The probe deletes its item also when the open failed.
- The probe value is not secret, so its comparison does not need to be constant time.

## Consequences

A change to the probe keeps the delete on the failure path. A secret comparison MUST be constant time; this exception covers only the probe value.

## Code

- `crates/pact-crypto/src/secure_storage.rs`: the probe, its level check, and the value comparison
