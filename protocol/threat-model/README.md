<!-- SPDX-License-Identifier: MPL-2.0 -->

# Threat analysis of the candidate protocol

This page connects each protocol threat to its mechanism, its evidence and its gap. The subject is the candidate protocol in the [schemas](../schemas/README.md) and [profiles](../profiles/README.md). The [product threat model](../../docs/ARCHITECTURE.md#3-threat-model) defines the assets, the adversaries and the assumptions. No independent person has reviewed this analysis. Review it again after the pairing model and the phone tests.

In the "Evidence" column, "vector" means a row in [protocol/vectors](../vectors/README.md). "Design only" means that no release code implements the mechanism.

## Attacks on a request and a response

| Threat | Mechanism | Evidence | Gap |
| --- | --- | --- | --- |
| Change of the terms, the parties or the deadline | Both signatures cover the exact `ToBeSigned` | Vector `changed trust head`, [signed request tests](../../crates/pact-protocol/src/signed/tests.rs) | None known |
| One algorithm is broken or one signature is removed | The verifier needs both signatures for one pinned bundle | Vectors `no classical signature`, `no post-quantum signature` and the signatures of another key | The composition is weakly non-separable ([§7.1](../../docs/CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object)). Do not use a component key outside `Pact-Sign-1` |
| Two readings of one message | One canonical encoding, closed field sets and strict types | Vectors for the encoding, unknown fields and duplicate fields. The [Go construction](../../tools/compatibility/vectors_test.go) agrees with Rust | None known |
| Text that looks different from its bytes | Rejection of control, invisible and unassigned characters. Exact amounts | Vectors for control characters in a name | Similar letters of different scripts pass. The user must check the name |
| Replay of an answer | Random request ID and challenge, request hash and one-time completion | [Binding tests](../../crates/pact-protocol/src/signed/tests/bindings.rs), [journal tests](../../crates/pact-vault/src/controller/tests/journal.rs) | A restore of the local state and the platform anchor together is outside the protection |
| Reflection of a request to its author | The binding checks sender, recipient and relationship against pinned values | [Binding tests](../../crates/pact-protocol/src/signed/tests/bindings.rs) for substituted routes and pins | No shared vector of a complete reflected exchange |
| Relay of a real request to another person | The object names the responder member and the relationship. The screen shows the terms | Vectors `different recipient` and `different relationship` | A person can still be persuaded by other means |
| Late answer | A signed deadline and a freshness value | Vector `deadline at the issue time`, binding tests for expiry | The deadline depends on the clock of the device |
| Message of the trial in production | Separate labels and new keys | Test that a trial signature and a release signature never verify for each other | New keys in the first production installation |

## Attacks on pairing

The release crates implement the [pairing registry](../schemas/pairing.md), but no release application uses this code. The trial uses it with its own labels. The linked tests are Rust tests with their own data, not vectors.

| Threat | Mechanism | Evidence | Gap |
| --- | --- | --- | --- |
| Man in the middle, or a substituted bundle | Each person scans the commitment of the other phone. The commitment covers the bundle hash | Vectors of the offers and the transcript fix the bytes only. [Offer tests](../../crates/pact-protocol/src/pairing/tests/offers.rs) for items that the commitment does not cover | Tamarin model. A forwarded QR image defeats the scan |
| Unknown key share: a party has a wrong view of the peer | The transcript contains both members, both bundles, both routes and the relationship. Both parties sign it | [Message tests](../../crates/pact-protocol/src/pairing/tests/messages.rs) for swapped routes, another relationship and another policy | Tamarin model |
| Binding of keys from different devices | One bundle hash covers all keys. The approval keys sign possession, and the capsule challenge proves the decryption key | [Message tests](../../crates/pact-protocol/src/pairing/tests/messages.rs) for a possession statement of the wrong key and for a wrong challenge | Tamarin model and negative vectors |
| Encryption treated as proof of the decryption key | A fresh secret challenge must come back inside a signed acknowledgment | [Message tests](../../crates/pact-protocol/src/pairing/tests/messages.rs) for a wrong challenge | Tamarin model of the challenge secrecy |
| Reflection of a pairing message | Signed role, and rejection of an offer with an own value | [Message tests](../../crates/pact-protocol/src/pairing/tests/messages.rs) for reflected messages and repeated offer values | Negative vectors |
| A contact who claims the member value of another person | The device stops at a stored member value, unless the user selected that contact first. An added device must agree with the stored state, so a revoked device cannot bring its own state | [Contact tests](../../crates/pact-protocol/src/pairing/tests/contacts.rs) for stored members, devices and states | The value is a claim. A user who selects "replace" for the wrong person gives away the contact, also when the offer has an unknown value. A person who does not know the victim sees no conflict. Negative vectors |
| Permissions that the responder did not see | The confirmation carries the policy content, and the transcript contains its hash | Vector `initiator pairing confirmation` fixes the bytes only. [Message tests](../../crates/pact-protocol/src/pairing/tests/messages.rs) for another policy | Release implementation of the review screen |
| A contact who claims the bundle of another person | Possession proofs of the management and approval keys | [Message tests](../../crates/pact-protocol/src/pairing/tests/messages.rs) for a possession statement of the wrong key | Tamarin model |

## Attacks on trust changes

The release crates implement the identity state and the two policies of the [trust registry](../schemas/trust.md). The events are design only. The current self-revocation code has an older form, with a different label and head, and its tests cover only that form.

| Threat | Mechanism | Evidence | Gap |
| --- | --- | --- | --- |
| Return to an old device list | Version, hash of the preceding state, and the pinned head in each request. Pairing gives the first state and policy | Vectors for the trust head. The [Stage B quorum tests](../../tools/compatibility/approval-exchange/src/quorum/tests.rs) cover one transition | Release implementation of the events and of the version check. A restore of old local data stays a limit |
| Two different states with one version | The hash of the state must agree. A conflict closes the exchange | Design only in the release | Negative vectors |
| One stolen device admits or removes others | None in version 1: the threshold is 1. Only a device with management permission can do this | Stage B tests a [two-device quorum](../../tools/compatibility/approval-exchange/QUORUM.md), but version 1 has none | [Decision 13](../../docs/adr/0049-protocol-freeze.md#decisions). Give the management permission to as few devices as possible |
| A carrier hides a revocation | None in the cryptography. The next request carries a newer head | The product tells the user about the limit ([§11.4](../../docs/ARCHITECTURE.md#114-limit-of-offline-revocation)) | A contact accepts the revoked device until it gets the event |
| An admission of a bundle without its private keys | Possession of both signing bundles, and a secret challenge for the decryption key, in the [admission registry](../schemas/admission.md) | Vectors `admission …`, bytes only | A contact relies on the admitting device for the freshness and for the decryption key. Tamarin model and negative vectors |
| A user who scans the code of an attacker's phone and admits it | A direct scan, a signed device name, and a last confirmation with the name and the permissions | Design only | The name is a claim of the phone. The user must look at the phone. Test the screen text |
| Proofs of a pairing reused for an admission, or the opposite | Different transcript labels, and a zero relationship only in an admission | Design only | Tamarin model and negative vectors |
| A thief uses the self-revocation | It can only end trust. It cannot add a device | [Self-revocation tests](../../crates/pact-trust/src/lib.rs) | A thief can deny service to the owner. In the other direction, a thief with a stolen phone can admit another device before the self-revocation arrives, and the self-revocation does not remove that device |
| One label with two contents | One content for each label | The trial and Stage B use separate `Pact/Trial/` labels for their own content. [Vectors](../vectors/README.md) fix the bytes under the candidate labels | `Pact/Trial/TrustEvent/1` and `Pact/Trial/TrustState/1` still have more than one content ([details](../schemas/trust.md#difference-from-the-current-code)). They are not part of the candidate protocol. [Decisions 1 and 6](../../docs/adr/0049-protocol-freeze.md#decisions) |

## Attacks on the capsule and the profile

| Threat | Mechanism | Evidence | Gap |
| --- | --- | --- | --- |
| Recording now and decryption later | X-Wing combines X25519 and ML-KEM-768 | [Reference capsule](../../docs/CAPSULE-FORMAT.md#reproduce-the-reference-capsule), which Go and Apple CryptoKit read | Base mode has no forward secrecy after a theft of the recipient key |
| Capsule for another device or key version | The HPKE `info` contains the bundle hash and the key version | Vector `capsule info`, Stage B tests | Release implementation |
| Attribution of the sender from the capsule | HPKE Base gives none. Only the inner signature identifies the author | [Capsule format](../../docs/CAPSULE-FORMAT.md) | An implementation must not show a sender before it verified the signatures |
| Downgrade to another profile | One value for each profile, inside the signed bytes. There is no negotiation | Vectors for a wrong and an unassigned profile | The removal of a weak profile needs an application update |
| Metadata | The routing reference is random for each relationship and direction | [§16.2](../../docs/ARCHITECTURE.md#162-metadata) | Time, size and carrier accounts stay visible. The carrier of a pairing offer also sees the names, members and first routes |

## Open conditions

1. The Tamarin models of the [pairing registry](../schemas/pairing.md) and the [admission registry](../schemas/admission.md) do not exist. No property of these protocols is proved.
2. The device spike did not run on physical phones, so no evidence shows the platform signatures under these profiles.
3. An independent analysis starts after the freeze ([§17.7](../../docs/ARCHITECTURE.md#177-external-review)).
