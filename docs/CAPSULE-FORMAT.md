<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact-Seal-2 capsule format

**Candidate for protocol freeze.** This format covers one HPKE message for one device. The signature and intent registries have their own release checks. A successful open returns bytes for signature and policy checks. It grants no authority.

The [trial carriers](adr/0042-offline-carriers.md#files) impose a smaller limit of 68 KiB per `.pact` file. The same file extension can carry a public self-revocation of at most 8 KiB. Check the contents before selecting a verification procedure. A file extension gives no assurance of confidentiality.

## Encoding

Use deterministic CBOR as defined in [CRYPTOGRAPHY §5](CRYPTOGRAPHY.md#5-data-format). The following CDDL uses integer map keys. A byte string that contains encoded CBOR holds exactly one item. Reject trailing bytes, unknown or duplicate keys, incorrect lengths, and a non-deterministic encoding. Apply the complete capsule limit of 256 KiB before a key operation. Version 1 of the protocol permits at most 68 KiB (69,632 bytes) for the decoded bytes of a capsule in each form, so each signed payload without evidence fits. A text with a capsule has at most 96 KiB with its note. The sender refuses a payload that does not fit before the signature ([decision 12](adr/0049-protocol-freeze.md#decisions)). A field limit never increases that budget. A signed payload of tag 0 without the evidence field (key 3) is at most 64 KiB. A signed payload with evidence is a capsule with additional proofs ([CRYPTOGRAPHY §5.3](CRYPTOGRAPHY.md#53-limits-of-the-first-version)).

```cddl
capsule = {
  0: header,
  1: bstr .size 1120,       ; X-Wing encapsulation
  2: bstr                   ; ciphertext followed by the 16-byte GCM tag
}
header = {
  0: 1,                     ; capsule format version
  1: 2,                     ; Pact-Seal-2 capsule profile ID
  2: bstr .size 32,         ; random capsule ID
  3: bstr .size 32          ; opaque recipient routing reference
}
; One complete canonical CBOR item is the HPKE plaintext.
content = [0, signed-payload] / [1, trust-event-envelope]
signed-payload = { signature-fields, ? 3: bstr }
endorsement = { signature-fields }
signature-fields = (
  0: bstr,                  ; exact ToBeSigned bytes
  1: bstr .size 64,         ; low-S P-256, r || s
  2: bstr .size 4627        ; pure ML-DSA-87
)
trust-event-envelope = {
  0: bstr,                  ; exact canonical TrustEventBody bytes
  1: [1*55 endorsement],
  ? 2: bstr                 ; exact canonical evidence bytes
}
trust-event-body = [event-core, evidence-binding]
event-core = any            ; canonical governing-event core of ARCHITECTURE §11.2
evidence-binding = null / bstr .size 64
```

**Signed content.** For tag 0, the last element (`payload`) of the §7.1 `ToBeSigned` array is `[0, message_body, evidence_binding]`. `message_body` is a byte string that holds the exact canonical body bytes, as field 0 of the trust-event envelope does. The message type selects the schema of the body. The [candidate registry](../protocol/schemas/signed-object.md) assigns the values of the signed object. For tag 1, each endorsement uses the governing-event message type, management key usage and signed payload `[1, event_hash]`. The event hash is `SHA512(C(["Pact/TrustEvent/1", TrustEventBody]))`. Here `TrustEventBody` is the decoded canonical item from envelope field 0. Its first array element is the typed governing-event core, with all fields from `event_type` through `policy_hash`. The second element is the mandatory `evidence_binding` ([ARCHITECTURE §11.2](ARCHITECTURE.md#112-governing-events)). Thus every endorsement covers the same scope, transition and evidence. Dispatch MUST reject a mismatch between the outer tag, signed tag, message type or key usage. A single signed governing endorsement cannot enter the ordinary message path.

**Evidence.** Absent evidence requires a signed CBOR `null` binding and an absent evidence field. Present evidence requires exactly one canonical CBOR item inside the evidence byte string. If the message type has an evidence schema, the item is also valid by that schema. The [admission event](../protocol/schemas/admission.md#evidence) has an evidence schema for tag 1. For tag 0, only the approval response has one: the candidate [Android proof v1](../protocol/schemas/approval-response.md#android-proof-v1). Its binding is the full SHA-512 digest of the byte string contents, excluding the enclosing byte string header. Check presence and digest before using any evidence. Reject a missing, added, substituted, noncanonical or oversized item. Apply the depth, field and element limits of [CRYPTOGRAPHY §5.3](CRYPTOGRAPHY.md#53-limits-of-the-first-version) and the size limit of the enclosing object before expensive verification. In version 1, the message types 1, 12, 13 and 14 have no evidence, and their evidence binding is null. The [trust registry](../protocol/schemas/trust.md#event) gives the evidence rule of each trust event. A later message type with evidence needs its own schema and limits ([ADR-036](adr/0036-cbor-depth-array-and-evidence-limits.md)).

**Quorum.** Tag 1 carries governing events that name a preceding state under [ARCHITECTURE §11.2](ARCHITECTURE.md#112-governing-events). A pre-generated self-revocation has a separate proof and acceptance rule under [§11.9](ARCHITECTURE.md#119-self-revocation-for-a-user-with-one-device). The [trust registry](../protocol/schemas/trust.md#self-revocation) defines its signed bytes and its open form, which is not a capsule. The [trial self-revocation](adr/0039-persistent-requests.md#self-revocation) uses an independently verifiable type 4 commitment and both management signatures. Use the locally pinned preceding state for the signed scope. Check its hash, the next version and the event policy before counting votes. For every endorsement, verify both signatures on its exact bytes with the same authorized management bundle. Resolve the signer to a device in that preceding state. Reject unpermitted signers, repeated device identities (including different keys of one device), a different body hash or invalid component signatures. Require the threshold of distinct authorized devices from that state. Reject excess endorsements before signature checks: the complete object must fit its byte budget, the count cannot exceed the eligible devices, and 56 signature pairs alone exceed 256 KiB. Additional event-specific proofs and permissions still apply. A complete envelope MUST meet the threshold by itself. Identify a repeated transition by its event hash and preceding state. Reordering endorsements or receiving the same event through a different carrier MUST NOT apply it twice.

The [Stage B quorum trial](../tools/compatibility/approval-exchange/QUORUM.md) implements a two-device permission change and contact forwarding. The candidate state and addressing rules apply only to that trial.

In the main trial, the [circle report](adr/0045-device-continuity.md#exchange-evidence-in-a-trust-circle) authenticates the forwarder and can carry the original self-revocation. The following rule describes forwarding a general trust event envelope.

**Forwarding.** The exact canonical `trust-event-envelope` item has the same meaning in an open representation and inside tag 1. A contact MUST forward only an accepted identity-scope event. Version 1 has no relationship-scope event. In a later version, the contact MUST refuse to forward such an event to another contact, even in the same circle. The forwarding device checks common-circle membership locally before sending and preserves all envelope bytes. A new recipient gets a new HPKE context. The receiver authenticates the original endorsements. It requires no proof of the last hop's identity or circle membership. A route and a carrier contribute zero votes.

The header is a map inside the capsule. Use its exact canonical bytes as the associated data. The integer 2 in header field 1 identifies the candidate capsule profile. Profile 1 and untagged content MUST be rejected. Rust enum discriminants and platform algorithm names have no wire role. The route lookup supplies the permitted recipient bundle hash and encryption key version. Neither value appears in the outer header. An unknown route rejects the capsule before decapsulation. For an addressed message, the receiver MUST match the signed sender, recipient, relationship and roles to the authenticated routing entry before a trust update or operation lookup. For a request, use local pins to resolve the signed responder member and device set to the receiving device and epoch. For a response, check the reverse direction and both device epochs. An identity-scope trust event follows its own scope and endorsement checks, including when a contact forwards it.

Use HPKE Base with KEM `0x647a`, HKDF-SHA-256 `0x0001`, and AES-256-GCM `0x0002`. Use the X-Wing KEM of revision 11 and the HPKE `DeriveKeyPair` of PQ HPKE revision 05. For one context, encrypt exactly one tagged content item at sequence zero. The HPKE implementation constructs the nonce. The capsule carries no separate nonce. [X-Wing revision 11](https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-11.html) · [PQ HPKE revision 05 §4](https://www.ietf.org/archive/id/draft-ietf-hpke-pq-05.html#section-4) · [RFC 9180 §5.2](https://www.rfc-editor.org/rfc/rfc9180.html#section-5.2)

The 64-byte HPKE `info` equals SHA-512 of the deterministic CBOR array below. The label is a CBOR text string in ASCII. The bundle hash is a 64-byte byte string. The key version is an unsigned 64-bit integer in its shortest representation.

```text
["Pact/HPKE/1", 2, recipient_bundle_hash, recipient_key_version]
```

## Reproduce the reference capsule

The [host check](../tools/compatibility/capsule_test.go) uses Go 1.27.4 and only its standard library. It checks the derived recipient seed and the digest of the full 1,216-byte public key against the published values from [PQ HPKE revision 05, Appendix A.5.1](https://www.ietf.org/archive/id/draft-ietf-hpke-pq-05.html#appendix-A.5.1). That appendix uses a different AEAD. Only its recipient key material is used here.

The generator uses the public test random source `testing/cryptotest.SetGlobalRandom(t, 1)`. Two independent devices sign the same event hash with P-256 and ML-DSA-87. The test uses its own signed-object domain, one preceding policy, and small message and evidence schemas. It cannot authorize a Pact intent. Go opens the capsule, checks both votes, checks the forwarder's local circle, and seals the unchanged event to a second recipient with independent key material. The receiving verifier takes the preceding policy and decrypted bytes as inputs.

The [content checks](../tools/compatibility/quorum_test.go) cover both tags, present and absent evidence, one missing vote, duplicate device votes, different bundles for one device, unauthorized signers, changed evidence, mixed event bodies and invalid component signatures. They also cover device IDs and a key version of 24 or more, and they reject evidence that is not exactly one deterministic CBOR item. The [CBOR helpers](../tools/compatibility/cbor_test.go) encode each length and integer in its shortest form, and they decode the subset of [CRYPTOGRAPHY §5.1](CRYPTOGRAPHY.md#51-deterministic-serialization) with its depth, map field and array element limits. The capsule checks also reject an altered header, context, encapsulation or AEAD tag. Product message registries, state persistence and product providers have separate release checks.

| Reference value | Bytes or value |
| --- | --- |
| Capsule ID, route, bundle hash, key version | 32 bytes of `11` hex, 32 bytes of `22` hex, 64 bytes of `33` hex, integer 7 |
| AAD (hex, `*` repeats one byte) | `a400010102025820` + `11*32` + `035820` + `22*32` |
| Input to SHA-512 (hex) | `846b506163742f48504b452f31025840` + `33*64` + `07` |
| HPKE info (hex) | `76283a233001a0d9a85c9ec8c01fb906ac0798db050e39929e6cc73b7c2ed9704610cec45a4680c086d83dabada4e15472e4becebdfafce32418a3e27fe7c1b8` |
| Full capsule | 11,083 bytes |
| SHA-256 of the full capsule | `22d98c37571454a929be3bb703f02280ef8bec3fa3bbcdb656e5321d701e8a97` |

From the repository root, run:

```sh
go test -count=1 -v tools/compatibility/capsule_test.go tools/compatibility/quorum_test.go tools/compatibility/cbor_test.go
```

For the independent Apple check, run these commands on a Mac with an iOS 27 arm64 simulator booted. The [CryptoKit check](../tools/compatibility/capsule-apple.swift) imports the published test seed, verifies the public key, parses the reference framing, opens the Go capsule, and rejects altered associated data. It seals the same plaintext in a new context. Go opens that result. The random return capsule has a different fingerprint.

```sh
(
  set -eu
  work=$(mktemp -d)
  trap 'rm -rf "$work"' EXIT
  go test -count=1 -v tools/compatibility/capsule_test.go tools/compatibility/quorum_test.go tools/compatibility/cbor_test.go -args -emit-capsule > "$work/result"
  sed -n '/^{/p' "$work/result" > "$work/input.json"
  xcrun --sdk iphonesimulator swiftc -sdk "$(xcrun --sdk iphonesimulator --show-sdk-path)" \
    -target arm64-apple-ios27.0-simulator tools/compatibility/capsule-apple.swift -o "$work/apple"
  xcrun simctl spawn booted "$work/apple" < "$work/input.json" > "$work/return.cbor"
  go test -count=1 -v tools/compatibility/capsule_test.go tools/compatibility/quorum_test.go tools/compatibility/cbor_test.go -args -returned-capsule "$work/return.cbor"
)
```

Release requires an exchange on physical iOS and Android devices with the selected product providers. The two-provider exchange above passed with Go 1.27.4 and Apple CryptoKit on an arm64 iOS 27.0 simulator.
