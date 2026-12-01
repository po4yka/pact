<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact-Seal-1 capsule format

**Candidate for protocol freeze.** This format covers one HPKE message for one device. The signature and intent registries have their own release checks. A successful open returns bytes for signature and policy checks. It grants no authority.

## Encoding

Use deterministic CBOR as defined in [CRYPTOGRAPHY §5](CRYPTOGRAPHY.md#5-data-format). The following CDDL uses integer map keys. A byte string that contains encoded CBOR holds exactly one item. Reject trailing bytes, unknown or duplicate keys, incorrect lengths, and a non-deterministic encoding. Apply the complete capsule limit of 256 KiB before a key operation. A field limit never increases that budget.

```cddl
capsule = {
  0: header,
  1: bstr .size 1120,       ; X-Wing encapsulation
  2: bstr                   ; ciphertext followed by the 16-byte GCM tag
}
header = {
  0: 1,                     ; capsule format version
  1: 1,                     ; Pact-Seal-1 capsule profile ID
  2: bstr .size 32,         ; random capsule ID
  3: bstr .size 32          ; opaque recipient routing reference
}
signed-payload = {
  0: bstr,                  ; exact ToBeSigned CBOR bytes
  1: bstr .size 64,         ; low-S P-256 signature, r || s
  2: bstr .size 4627,       ; pure ML-DSA-87 signature
  ? 3: bstr                 ; deterministic CBOR evidence for this message type
}
```

The header is a map inside the capsule. Use its exact canonical bytes as the associated data. The integer 1 in header field 1 identifies the candidate capsule profile. Rust enum discriminants and platform algorithm names have no wire role. The route lookup supplies the permitted recipient bundle hash and encryption key version. Neither value appears in the outer header. An unknown route rejects the capsule before decapsulation. For an addressed message, the receiver MUST check the signed recipient and relationship against the authenticated routing entry. An identity-scope trust event follows its own scope and endorsement checks, including when a contact forwards it.

Use HPKE Base with KEM `0x647a`, HKDF-SHA-256 `0x0001`, and AES-256-GCM `0x0002`. Use the X-Wing KEM of revision 11 and the HPKE `DeriveKeyPair` of PQ HPKE revision 05. For one context, encrypt exactly one signed payload at sequence zero. The HPKE implementation constructs the nonce. The capsule carries no separate nonce. [X-Wing revision 11](https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-11.html) · [PQ HPKE revision 05 §4](https://www.ietf.org/archive/id/draft-ietf-hpke-pq-05.html#section-4) · [RFC 9180 §5.2](https://www.rfc-editor.org/rfc/rfc9180.html#section-5.2)

The 64-byte HPKE `info` equals SHA-512 of the deterministic CBOR array below. The label is a CBOR text string in ASCII. The bundle hash is a 64-byte byte string. The key version is an unsigned 64-bit integer in its shortest representation.

```text
["Pact/HPKE/1", 1, recipient_bundle_hash, recipient_key_version]
```

## Reproduce the reference capsule

The [host check](../tools/compatibility/capsule_test.go) uses Go 1.27.4 and only its standard library. It checks the derived recipient seed and the digest of the full 1,216-byte public key against the published values from [PQ HPKE revision 05, Appendix A.5.1](https://www.ietf.org/archive/id/draft-ietf-hpke-pq-05.html#appendix-A.5.1). That appendix uses a different AEAD. Only its recipient key material is used here.

The generator uses the public test random source `testing/cryptotest.SetGlobalRandom(t, 1)`. It signs a CBOR text item in a test domain with P-256 and ML-DSA-87 and verifies both signatures. The item cannot authorize a Pact intent. The reference isolates transport interoperability from the application message registry. The generator writes the full capsule, plaintext and public test inputs with `-emit-capsule`. For each of four mutations (header, context, full-length encapsulation, or tag), recipient setup must succeed and the AEAD open must fail with no plaintext. A separate truncated encapsulation must fail at recipient setup. CryptoKit must report an authentication failure for altered associated data.

The probes parse one fixed reference layout. Rejection of malformed or non-canonical CBOR, unknown or cross-relationship routes, and missing, invalid or unauthorized signatures must also be tested through the product entry points. The reference exchange does not exercise those paths.

| Reference value | Bytes or value |
| --- | --- |
| Capsule ID, route, bundle hash, key version | 32 bytes of `11` hex, 32 bytes of `22` hex, 64 bytes of `33` hex, integer 7 |
| AAD (hex, `*` repeats one byte) | `a400010101025820` + `11*32` + `035820` + `22*32` |
| Input to SHA-512 (hex) | `846b506163742f48504b452f31015840` + `33*64` + `07` |
| HPKE info (hex) | `5170539001744d6be50bb41994dc060d2decdddf5484a2e35dcfa8ef1b2e4694fc4d6ce65f816f4f6594e95c5134896549612c2bbb083706f516b1718997147d` |
| Full capsule | 5,942 bytes |
| SHA-256 of the full capsule | `6bbefb01920e8db92e5c5faec8e735eab61d3a45aa73f8275a18b7e09f98d3da` |

From the repository root, run:

```sh
go test -count=1 -v tools/compatibility/capsule_test.go
```

For the independent Apple check, run these commands on a Mac with an iOS 27 arm64 simulator booted. The [CryptoKit check](../tools/compatibility/capsule-apple.swift) imports the published test seed, verifies the public key, parses the reference framing, opens the Go capsule, and rejects altered associated data. It seals the same plaintext in a new context. Go opens that result. The random return capsule has a different fingerprint.

```sh
(
  set -eu
  work=$(mktemp -d)
  trap 'rm -rf "$work"' EXIT
  go test -count=1 -v tools/compatibility/capsule_test.go -args -emit-capsule > "$work/result"
  sed -n '/^{/p' "$work/result" > "$work/input.json"
  xcrun --sdk iphonesimulator swiftc -sdk "$(xcrun --sdk iphonesimulator --show-sdk-path)" \
    -target arm64-apple-ios27.0-simulator tools/compatibility/capsule-apple.swift -o "$work/apple"
  xcrun simctl spawn booted "$work/apple" < "$work/input.json" > "$work/return.cbor"
  go test -count=1 -v tools/compatibility/capsule_test.go -args -returned-capsule "$work/return.cbor"
)
```

On 1 December 2026, the host and iOS 27.0 Simulator completed this exchange. A separate host probe with Rust hpke 0.14.1 and x-wing 0.1.1 matched the draft recipient key, opened the reference capsule, and sealed a response that Go opened. The Go reference also produced the same 5,942 bytes on an Android API 37 arm64 emulator. It exercises the software providers. Release requires the same exchange on physical iOS and Android devices with the selected product providers, and proof that Keychain or Keystore protects the portable recipient seed at rest. The public test seed checks derivation and interoperability only.
