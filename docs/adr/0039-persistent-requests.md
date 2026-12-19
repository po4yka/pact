<!-- SPDX-License-Identifier: MPL-2.0 -->

# 39. Persistent requests and revocation

Status: candidate. This decision extends ADR-038 in candidate builds only.

## Common policy

The application and the candidate exchange use `pact-trust`. After a restart, an interactive request keeps the initial boot identifier and both clock readings. The interval cannot exceed five minutes. A different boot, a clock before its initial value, or expiry on either clock closes the request. If no boot identifier is available, an identifier for the process closes open requests at process death. Full terms stay in the journal for at most 90 days.

## Self-revocation

The first offer fixes one local device card. A device can issue a self-revocation for that card. The candidate event hash is the SHA-512 digest of the deterministic CBOR array `["Pact/TrustEvent/1", [1, device_bundle_hash]]`. The type 4 signed object uses management keys, the initial head `[1, device_bundle_hash]`, two zero references for identity scope, and payload `[1, event_hash]`. The card determines the complete object. A receiver rebuilds it from a local pin and verifies both signatures. No field from an event can select a new key. The user keeps a copy outside the device. An offline peer must receive the event before it can act on it.

## Release boundary

The shared policy does not authorize release of a capsule. A production exchange needs a frozen registry, an approved capsule provider, proof of key possession and key confirmation, an approved vault schema and migration, device acceptance, and the reviews of [the implementation sequence](../ARCHITECTURE.md#18-implementation-sequence). A candidate store is separate from the release vault. A release build must never import its pins or its decisions as trusted data.
