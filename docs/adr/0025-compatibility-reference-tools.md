<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-025: Host-only compatibility reference programs

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

`tools/compatibility/` has host-only reference programs that check the candidate constructions against independent implementations. They are not product code.

## Decision

- The Go reference uses Go 1.27.4 standard library implementations. The deterministic random source exists only in Go tests.
- The Swift program reads only the public Go test fixture. It has no product keys.
- The recipient material is the published material of draft-ietf-hpke-pq-05 Appendix A.5.1.
- The capsule and quorum references use a one-byte message and one-byte evidence in a private test domain. No test key, message registry, or previous policy is a product input. Message numbers and bundle layouts belong to the host test domain only.
- In the introduction flow, roles come from the order D1, D2, Carol. Each bundle commits to its key generation. The caller reconstructs this context from local pins.
- Neither the published bundle nor the accepted event provides a route. Carol issued the reference to D1 only. This relationship requires Carol's consent before she discloses her pin.
- Only D2 knows its pending inbound route until it issues the offer. Carol learns the first route solely from the signed offer. D2 learns the reverse route solely from Carol's direct, encrypted response.
- No carrier, route identity, or forwarder is an input to quorum verification. The signed event core authenticates the policy subject. Membership is the forwarder's local state, so no recipient has to identify the last hop.
- The storage probe uses a probe-only type. Schema 1 reserves type 2 for the trust root.

## Consequences

A reference program MUST NOT take a product key, registry, or policy as input. One exception has the approval of the owner (24 December 2026): the check of the candidate vectors uses the message types of the candidate registries in `protocol/schemas/`. A change to a flow updates the matching specification text in the same change.

## Code

- `tools/compatibility/capsule_test.go`
- `tools/compatibility/capsule-apple.swift`
- `tools/compatibility/cbor_test.go`: the deterministic CBOR encoder and decoder of the Go references
- `tools/compatibility/introduction_test.go`: the role order and the route knowledge
- `tools/compatibility/quorum_test.go`
- `tools/compatibility/vectors_test.go`: the candidate vectors of `protocol/vectors/`. Their message types come from the candidate registries of `protocol/schemas/`, not from the host test domain.
- `tools/compatibility/storage_probe.py`: the probe-only type
