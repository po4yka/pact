<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: Cryptography

- **Document version:** 0.4
- **Date:** 1 December 2026 for the check of the external sources. Later decisions have their own dates.
- **Status:** detailed draft of the technical specification; the basis for implementation and independent analysis
- **Platforms:** iOS 26.0+ and Android 17 / API 37+

> The cryptographic primitives follow published standards. The Pact composition in this document is an application protocol design. Tests cover individual implementations. Formal analysis, external review and acceptance of the complete profile remain open. The document explicitly marks the decisions that must be final before the release of a compatible wire format.

This document describes the algorithms, keys, encodings, and the objects that Pact signs and encrypts. The companion document [ARCHITECTURE.md](ARCHITECTURE.md) describes the system: components, trust model, protocols, state, storage, platforms, and release conditions.

## Contents

1. [Scope and status](#1-scope-and-status)
2. [Quantum threats, RSA, and P = NP](#2-quantum-threats-rsa-and-p--np)
3. [Cryptographic profiles](#3-cryptographic-profiles)
4. [Keys: purposes and lifecycle](#4-keys-purposes-and-lifecycle)
5. [Data format](#5-data-format)
6. [Key bundle](#6-key-bundle)
7. [Pact-Sign-1: signed objects](#7-pact-sign-1-signed-objects)
8. [Pact-Seal-2: capsule encryption](#8-pact-seal-2-capsule-encryption)
9. [Pact-Vault-1: local storage encryption](#9-pact-vault-1-local-storage-encryption)
10. [Archive encryption and password export](#10-archive-encryption-and-password-export)
11. [Forward secrecy and post-compromise security](#11-forward-secrecy-and-post-compromise-security)
12. [Research: information-theoretic mode](#12-research-information-theoretic-mode)
13. [Research: voice code mode](#13-research-voice-code-mode)
14. [Cryptographic libraries and trusted code base](#14-cryptographic-libraries-and-trusted-code-base)
15. [Mandatory cross-platform vectors](#15-mandatory-cross-platform-vectors)
16. [Open cryptographic decisions](#16-open-cryptographic-decisions)
17. [Primary sources](#17-primary-sources)

## 1. Scope and status

[ARCHITECTURE.md](ARCHITECTURE.md#how-to-read-this-document) defines the reading conventions: the four kinds of statement (platform or standard fact, Pact decision, release condition, research direction) and the requirement keywords **MUST**, **MUST NOT**, and **SHOULD**. The keywords state requirements for the future implementation. They do not mean that an implementation exists or that it passed a check.

The pseudocode, profile names, and data structures explain the design. They are not a finished cryptographic library and not the final binary specification. The [candidate registries](../protocol/schemas/README.md) have the field numbers and the message types, and the [vectors](../protocol/vectors/README.md) have the bytes. They stay candidates until the protocol freeze. The storage schema and its migration are not part of the wire protocol and do not block the freeze ([ADR-049](adr/0049-protocol-freeze.md#decisions)).

See the [implementation status](IMPLEMENTATION-STATUS.md) for the release vault, main trial exchange and separate Stage B applications. The [schema index](../protocol/schemas/README.md) links the candidate registries to the Rust implementation.

The proposed identifiers `Pact-Sign-1`, `Pact-Seal-2`, and `Pact-Vault-1` are local profile names of this project. They are not registered standard names.

Pact does not claim absolute guarantees. See [ARCHITECTURE.md §1.3](ARCHITECTURE.md#13-what-a-successful-verification-means) for the wording that a result can and cannot use.

## 2. Quantum threats, RSA, and P = NP

### 2.1. Practical goal

Pact does not use RSA as the basis of end-to-end trust or capsule encryption. Thus, a specific breakthrough in RSA factorization is not a direct break of the selected ML-KEM or ML-DSA. But the infrastructure of TLS, attestation, application stores, and updates has its own trust chains. Their strength does not automatically belong to the Pact protocol.

ML-KEM is standardized in FIPS 203, ML-DSA in FIPS 204, and SLH-DSA in FIPS 205. These algorithms are designed to resist known classical and quantum attacks. They are not proof that future cryptanalysis is impossible. [FIPS 203][s-fips203], [FIPS 204][s-fips204], [FIPS 205][s-fips205].

### 2.2. What the hybrid gives

A hybrid combines a classical component and a post-quantum component in a defined construction. For X-Wing, these are X25519 and ML-KEM-768. Its properties belong to the specific combiner and its assumptions. Two secrets that are combined in an arbitrary way do not give the same guarantee. [X-Wing draft-11][s-xwing].

Against a sufficiently strong quantum adversary, the classical elliptic curve is not an independent second post-quantum protection. The PQ part of the encryption depends on ML-KEM, and the PQ part of the signature depends on ML-DSA.

Pact retains X-Wing and the two mandatory signatures as candidates after the November 2026 lattice results. The [lattice cryptanalysis review](research/2026-12-01-lattice-cryptanalysis.md) records the evidence for the current parameters, the conditions for review, and the device measurements needed before freeze.

Different components have different security parameters. A profile with ML-KEM-768, ML-DSA-87, P-256, and a 128-bit AEAD tag SHOULD NOT be described with the general slogan "256 bits of post-quantum strength".

Agency guidance has timelines that concern these profiles. NIST IR 8547 deprecates ECDSA after 2030 and disallows it after 2035. Thus the classical half of `Pact-Sign-1` has a limited lifetime, and a profile change is necessary before that date. CNSA 2.0 selects ML-KEM-1024 and ML-DSA-87. X-Wing contains ML-KEM-768, so `Pact-Seal-2` does not meet CNSA 2.0. [NIST IR 8547][s-ir8547], [CNSA 2.0 profile][s-cnsa].

### 2.3. P = NP

As of the date of this document, the Clay Mathematics Institute still lists P versus NP as an open problem. Architecture decisions MUST NOT depend on unconfirmed claims of its solution. [Clay][s-clay].

A proof of P = NP does not necessarily give a practically fast algorithm: polynomial time can have a very large degree or constants. But a practically efficient general solver of the related search problems would break the usual computational assumptions of cryptography. For this reason, Pact does not claim that AES, ML-KEM, ML-DSA, or hash functions are independent of each such breakthrough. This is fundamentally different from a special attack on RSA. The basis of the difference between computational and perfect secrecy is in [Boaz Barak's cryptography course][s-barak-computational].

### 2.4. What really does not depend on computational power

Perfect secrecy is possible with a correctly applied one-time pad: an independent uniform secret key that is not shorter than the message and is used one time. This is a confidentiality property of the mathematical model, not of the full phone. Authenticity needs a separate mechanism. The device, key delivery, and storage have separate assumptions. The details of the research mode are in [§12](#12-research-information-theoretic-mode). [One-time pad][s-barak-otp], [Wegman–Carter][s-wegman].

## 3. Cryptographic profiles

### 3.1. Status and versioning

As of the date of this document:

- ML-KEM and ML-DSA have final FIPS standards.
- HPKE is defined by the published RFC 9180.
- X-Wing is described by `draft-connolly-cfrg-xwing-kem-11`.
- PQ algorithms for HPKE are described by `draft-ietf-hpke-pq-05`.

The last two documents are Internet-Drafts. An API in an OS or a number in a registry does not make them final RFCs. Pact MUST pin specific versions, parameters, encodings, and test vectors. [HPKE][s-hpke], [X-Wing][s-xwing], [PQ HPKE][s-pqhpke].

A successor of RFC 9180, `draft-ietf-hpke-hpke-06`, is in the RFC Editor queue. It obsoletes RFC 9180 when it is published. It does not specify the Auth and AuthPSK modes. The Base mode, which Pact uses, stays. [HPKE successor][s-hpke-bis].

The two drafts do not agree fully. For the KEM identifier `0x647a`, the X-Wing draft and `draft-ietf-hpke-pq-05` define a different HPKE `DeriveKeyPair` function, and the PQ HPKE draft names the KEM `MLKEM768-X25519`. Encapsulation, decapsulation, and the sizes agree. Thus the rule "exact conformance to the selected draft" needs one governing document for key derivation and for the test vectors. The governing document is `draft-ietf-hpke-pq`, revision 05. It governs `DeriveKeyPair` and the test vectors of KEM `0x647a`. The libraries and CryptoKit also cite earlier revisions: X-Wing revision 06 and PQ HPKE revision 04. A comparison of the published test vectors shows no change of the X-Wing KEM between revisions 06 and 11. An interoperability test against CryptoKit is a release condition ([ARCHITECTURE.md §19](ARCHITECTURE.md#19-decisions-to-finalize-before-production)). The details are in the [technology review](research/2026-11-30-technology-review.md#1-cryptographic-standards-and-drafts).

### 3.2. Algorithm table

| Purpose | Candidate | Rule |
| --- | --- | --- |
| Capsule secret exchange | X-Wing: ML-KEM-768 + X25519 | X-Wing per `draft-connolly-cfrg-xwing-kem-11`; `DeriveKeyPair` and the test vectors of `0x647a` per `draft-ietf-hpke-pq-05` ([§3.1](#31-status-and-versioning)) |
| Internal X-Wing combiner | SHA3-256 | The exact inputs and label from X-Wing |
| Capsule key derivation | HPKE HKDF-SHA-256 | The standard HPKE key schedule |
| Capsule content | AES-256-GCM | Full 128-bit tag; HPKE controls the nonce |
| Classical signature | ECDSA P-256 with SHA-256 | Signature of the full domain-separated object |
| Post-quantum signature | Pure ML-DSA-87 | The same object; the selected context is fixed |
| Hash of objects and bundles | SHA-512, all 64 bytes | A short UI representation is not a trust key |
| Random IDs and challenges | 32 bytes from the system CSPRNG | An RNG error stops the operation |
| Local vault | XChaCha20-Poly1305 | A separate 256-bit key, a random 192-bit nonce |
| Derived local keys | HKDF-SHA-512 | Separate labels and contexts |
| Data export | A separate random 256-bit key + AEAD | Do not use the device identity key |
| Password export, if enabled | Argon2id | The parameters are recorded in a verified header |
| Research perfect secrecy | OTP + information-theoretic MAC | A separate model, not a fallback of the first version |

AES-GCM and HKDF follow [SP 800-38D][s-gcm] and [RFC 5869][s-hkdf]. XChaCha20-Poly1305 is selected for the local format because of its large nonce. This is not a claim that it is identical to ChaCha20-Poly1305 from RFC 8439 or that it has a separate FIPS certification. [XChaCha20-Poly1305][s-xchacha].

### 3.3. ML-KEM: role and use

ML-KEM is a mechanism to establish a shared secret. It is not a function that encrypts arbitrary text:

```text
(public_key, private_key) = KeyGen()
(shared_secret_sender, kem_ciphertext) = Encaps(public_key)
shared_secret_receiver = Decaps(private_key, kem_ciphertext)
```

The output order of `Encaps` follows FIPS 203, Algorithm 20: the shared secret first, then the ciphertext. Only `kem_ciphertext` leaves the device. A provider interface returns the two values as named fields, so that code cannot swap the secret output and the public output.

After that, the secret is used in the key derivation protocol and the AEAD. Pact does not implement the polynomial arithmetic and the transforms of the standard itself. That is the task of the selected verified library. Checks of encodings, official vectors, and correct behavior on incorrect ciphertexts are mandatory. The KEM details and the requirements for its use are in [FIPS 203][s-fips203] and [NIST SP 800-227][s-kem-guidance].

The 1024 parameter set is not put inside X-Wing in place of 768. That is a different construction and a separate profile.

Inside X-Wing, the SHA3-256 combiner that the draft defines combines the ML-KEM and X25519 secrets with the necessary public components and a label. Key generation uses the specified SHAKE256 expansion. This is part of the KEM itself, separate from the subsequent HKDF in HPKE. The application Rust code calls the implementation of the selected profile. It does not build this combiner again. [X-Wing][s-xwing].

### 3.4. ML-DSA: role and use

ML-DSA creates and verifies a digital signature:

```text
(verification_key, signing_key) = KeyGen()
signature = Sign(signing_key, message, context)
valid = Verify(verification_key, message, signature, context)
```

Pact selects pure ML-DSA-87 over the full signed object. The context is empty ([decision 2](adr/0049-protocol-freeze.md#decisions)). The label inside the object separates the domains. Native providers MUST confirm the selected behavior with test vectors. A silent switch to HashML-DSA or manual prehashing of the data is prohibited.

Candidate: Pact uses the hedged signing variant of ML-DSA, which FIPS 204 and BSI prefer to the deterministic variant. The platform documentation does not state which variant a native provider uses, so this is an open check for each provider. A deterministic signature also verifies, so verification does not show the variant: a test checks that two signatures of one message are different. On 28 December 2026 they were different on an iPhone 17 Pro Max and on a Pixel 8 Pro ([results of B5](adr/0049-protocol-freeze.md#results-of-b5)). Other models are not tested. The reaction to a provider that signs deterministically is part of the hybrid signature decision ([ARCHITECTURE.md §19](ARCHITECTURE.md#19-decisions-to-finalize-before-production)). [FIPS 204][s-fips204], [BSI TR-02102-1][s-bsi].

ML-DSA-87 is selected as a conservative choice for rare small approvals. Its cost and the availability of hardware authorization must be measured. The more compact ML-DSA-65 can be a separate future profile, but not a silent replacement. [FIPS 204][s-fips204].

### 3.5. Sizes that have an effect on the product

| Object | Size |
| --- | ---: |
| ML-KEM-768 public key | 1184 bytes |
| ML-KEM-768 ciphertext | 1088 bytes |
| X-Wing public key | 1216 bytes |
| X-Wing ciphertext | 1120 bytes |
| X-Wing shared secret | 32 bytes |
| ML-DSA-87 public key | 2592 bytes |
| ML-DSA-87 signature | 4627 bytes |
| P-256 signature as `r \|\| s` | 64 bytes |
| Two Pact signatures without framing | 4691 bytes |

Sources of the primitive sizes: [FIPS 203][s-fips203], [FIPS 204][s-fips204], [X-Wing][s-xwing]. The last row is the sum of the sizes of the selected signatures.

Design consequence: Pact SHOULD NOT try to always fit a full bundle with several keys, signatures, and an attestation into one ordinary QR code. The primary QR code contains a commitment, and the data goes through a separate channel.

### 3.6. Cryptographic agility

A profile has a fixed composition. An incoming message cannot decide which checks to do.

The permitted profile is defined by the compatibility of the application versions, the stored relationship policy, and a signed update of that policy. An unknown profile is rejected. Removal of ML-DSA from a message, an error of a native provider, or a timeout does not permit a change to one classical signature.

The algorithms, versions, and purpose are part of the signed data and of the encryption context. A profile change needs a separate trust transition. Emergency disabling of a vulnerable profile is permitted. A silent weakening is not.

Pact withdraws a vulnerable profile only through an application update. No central signing key exists for this purpose. An updated device rejects each object in the withdrawn profile, also from a contact that runs an older version. A device on an older version learns about the withdrawal only from its own update.

[ARCHITECTURE.md §11.2.1](ARCHITECTURE.md#1121-profile-changes) defines the candidate rules for a planned transition, local emergency withdrawal, and trust in replacement keys. Its [Rust acceptance criteria](ARCHITECTURE.md#1751-rust-acceptance-criteria-for-profile-changes) cover pending operations, stored results, and delivery after withdrawal.

### 3.7. Why not add all algorithms at once

Additional primitives increase the code volume, the compatibility matrix, and the number of ambiguous fallbacks. The first version uses a minimal fixed set.

SLH-DSA is a different family of post-quantum signatures. It can be considered for a separate backup scenario or for the update infrastructure. It SHOULD NOT be connected automatically "for maximum reliability" without an evaluation of sizes, speed, and the meaning of the composition. [FIPS 205][s-fips205].

### 3.8. Hash, HKDF, and AEAD do different tasks

SHA-512 creates a fixed digest, but it does not authenticate the author by itself. Trust comes from a signature, a MAC, or a different authenticated context. SHA-2 is defined in [FIPS 180-4][s-sha2], and classical signatures in [FIPS 186-5][s-dss].

HKDF does extract and expand:

```text
PRK = HKDF-Extract(salt, input_key_material)
key = HKDF-Expand(PRK, encoded_domain_and_context, output_length)
```

For the local vault, the proposal is a separate random 32-byte salt for each DEK generation and different purpose labels. The salt is stored together with the format version. It does not have to be secret. The parameters are part of the verified context. HPKE uses its own key schedule without changes. [RFC 5869][s-hkdf].

The local vault key is 32 bytes, which is less than the SHA-512 output length. Thus HKDF-Expand needs only one block. `pact-crypto` composes HKDF-SHA-512 from HMAC-SHA-512 as RFC 5869 §2.2 and §2.3 specify: `PRK = HMAC(salt, DEK)` and `T(1) = HMAC(PRK, context || 0x01)`. The key is the first 32 bytes of `T(1)`. The output MUST be equal to the HKDF output for each input. A test compares it with the `hkdf` crate and with an independent implementation.

HKDF does not replace Argon2id for a weak password. AEAD protects the ciphertext and the AAD from changes under its assumptions. It does not establish the identity of a person, and it does not detect a replay of a full old message by itself.

## 4. Keys: purposes and lifecycle

### 4.1. Key categories

| Key | Purpose | Storage | Recovery |
| --- | --- | --- | --- |
| Device management signing keys | Change of the trusted set and the policy | Hardware, if the required configuration is available | Issue of new keys |
| Approval signing keys | Approval of specific intents | Hardware, or an explicitly marked software PQ component | Issue of new keys |
| Biometric approval signing keys, optional | An approval that shows the contact that this key signed ([ADR-054](adr/0054-biometric-approval-key.md)) | The same as for the approval signing keys | A new key at a new pairing |
| Recipient encryption key | Decryption of capsules | A portable software key; Keychain or Keystore protects its seed at rest under the [seed access policy](RECIPIENT-KEY-LIFECYCLE.md#seed-storage-and-session-access) | Never exported or moved; a new key on a new device |
| Vault DEK | Encryption of local records | A system-protected container that opens only with the presence of the user; opened into session memory | A new key on a new device |
| Recovery archive key | Decryption of the user export | A separate high-entropy secret of the user | Only through the defined recovery process |
| Temporary keys | One operation / a future session | Memory with a limited lifetime | Not recovered |

Do not use one key for signature, encryption, and backup. Do not derive all hardware keys from one portable master seed.

The authorization of management signing keys MUST NOT be weaker than the authorization of approval keys. Admission of a device, a change of recovery/quorum, and an extension of permissions need a confirmation of the specific operation. A background provider is not permitted to do them through a universal handle that was unlocked earlier. The approval keys and the management keys need the presence of the user for each use: the biometrics or the device passcode. A change of the biometric set does not destroy the keys ([ARCHITECTURE.md §13.3](ARCHITECTURE.md#133-keychain-and-biometrics), [§14.3](ARCHITECTURE.md#143-authorization-of-each-operation)). The optional biometric approval keys are different: they accept only the biometrics, and a change of the biometric set ends them. The exact rules for each management action are fixed separately.

### 4.2. Initial device setup

```text
initialize_device():
    require_supported_os_and_lock_configuration()
    probe_exact_crypto_capabilities()
    create_management_and_approval_key_pairs()
    create_encryption_key_for_pinned_profile()
    derive_device_id_from_public_keys()
    create_random_vault_key()
    protect_vault_key_with_platform_policy()
    construct_and_self_verify_key_bundle()
    durably_commit_initial_state()
    expose_pairing_only_after_successful_commit()
```

A self-signature of the bundle shows access to the private keys that made it. It does not prove possession of the other keys in the bundle, and it does not bind the bundle to a known person by itself. The proof for each key purpose is in [§4.5](#45-proof-of-possession-by-key-purpose).

### 4.3. Hardware and software parts

The availability of Secure Enclave ML-KEM or Android ML-DSA does not mean that the full selected hybrid operates in hardware.

X-Wing in the current draft defines its own key generation and its own format of the private seed. A native API that creates an arbitrary hardware ML-KEM key is not automatically compatible with this lifecycle. The use of an opaque ML-KEM component inside X-Wing needs a separate analysis of the provider and of compatibility. For this reason, the X-Wing decryption key is a portable software key. Keychain on iOS and Keystore on Android protect its seed at rest. During use, the key is in process memory. The UI does not claim a hardware key for it.

The properties of each operation are recorded separately: `software`, `TEE`, `StrongBox`, `SecureEnclave`, the authorization restrictions, and the source of verification. Data that a remote application claims is not equivalent to verified hardware attestation.

The platform-specific behavior is in [ARCHITECTURE.md §13](ARCHITECTURE.md#13-ios-native-implementation) and [§14](ARCHITECTURE.md#14-android-17-native-implementation).

### 4.4. Rotation and deletion

The [recipient key lifecycle](RECIPIENT-KEY-LIFECYCLE.md) specifies planned receive-only use, immediate closure after compromise, and deletion after offline delivery. Only a planned key rotation within a permitted profile has a receive-only period.

Version 1 of the protocol has no message that changes a key of a paired device. A device that must change a key gets a new device identity and pairs again with each contact ([decision 8](adr/0049-protocol-freeze.md#decisions)). The rotation rules of this section are for a later version. Stage B and the trial test parts of them.

In the isolated Stage B trial, [signed object type 3](RECIPIENT-KEY-LIFECYCLE.md#stage-b-remote-update) changes the recipient key of a paired device. Only the preceding management bundles can authorize the change. Both signatures and proof of the new private key are mandatory.

A rotation creates new keys and a new bundle. It does not change the material under the earlier identifier. The old bundle stays in the verification history, but its current permissions end by the rules of the event.

Deletion of a local record or an encrypted blob does not prove the destruction of all earlier copies. For this reason, a compromise needs a key revocation in the protocol. Senders MUST stop encryption to a revoked recipient key.

For completed operations, Pact keeps the full terms for 90 days. After that, it keeps a minimal journal with the type, the parties, the time, and the decision. The user can delete the history before the 90 days end ([ARCHITECTURE.md §16.4](ARCHITECTURE.md#164-history-and-transferability-of-proofs)). Deletion of the own copy does not delete the copies of the other party.

### 4.5. Proof of possession by key purpose

A signature proves access only to the private keys that created it. Pact reports possession of a key only after the check for its purpose is complete. Each proof contains a fresh value from the verifier. Thus a copied bundle with its old self-signature is not a proof.

| Key | Proof that the verifier checks | Pact can report possession |
| --- | --- | --- |
| Device management signing keys | The P-256 signature and the ML-DSA-87 signature of the management bundle over the `PairingConfirmation`, which contains the nonces of the two parties. In a device admission, the new device signs the acknowledgment with the admission hash and the challenge | After the two signatures verify against the pinned bundle |
| Approval signing keys | The P-256 signature and the ML-DSA-87 signature of the approval bundle over a possession statement. The statement contains the pairing ID, the transcript hash, and `device_bundle_hash`, and its key usage is not an approval | After the two signatures verify. A signature of the management bundle is not sufficient |
| Recipient encryption key | The key confirmation with a secret challenge ([ARCHITECTURE.md §6.2](ARCHITECTURE.md#62-transcript-binding)) | After the matching acknowledgment |
| Biometric approval signing keys, if present | The P-256 signature and the ML-DSA-87 signature of the biometric bundle over an approval | After the first valid approval with key usage 4. Before that, the key is registered but not proven |
| Trusted confirmation key, if present | The key attestation with the required parameters, and a confirmation proof that this key signed ([ARCHITECTURE.md §14.4](ARCHITECTURE.md#144-protected-confirmation)) | After the first valid proof. Before that, the key is registered but not proven |

For a device admission, the admission challenge replaces the pairing nonces. The possession statement of the approval keys needs the user authorization of those keys, so pairing can show a system prompt. The [pairing registry](../protocol/schemas/pairing.md) has the exact formats for pairing. The [admission registry](../protocol/schemas/admission.md) has the formats for a device admission.

## 5. Data format

### 5.1. Deterministic serialization

The format is CBOR with the **Core Deterministic Encoding Requirements from RFC 8949 §4.2.1**. This is a specific variant. It SHOULD NOT be confused with the earlier length-first Canonical CBOR. [RFC 8949][s-cbor].

Pact rules:

- field keys in the wire format are fixed integers from the schema registry;
- integers have the minimal permitted representation;
- map keys are in the bytewise lexicographic order of their deterministic encodings;
- indefinite lengths, duplicate keys, floats, and arbitrary CBOR tags are prohibited;
- strings are strict UTF-8; binary IDs and keys are byte strings;
- an unknown message type or an unknown critical field causes a rejection;
- the parser limits the depth, the number of elements, and the total size before it allocates large buffers;
- after the parse, a check confirms that the received bytes are the single permitted encoding;
- cryptographic fields are not interpreted through a universal CBOR → JSON → CBOR conversion.

In version 1, the preferred behavior is to reject all unknown fields in critical schemas. Extensions are introduced explicitly by a new version, not by ignoring unknown conditions.

`C(x)` in this document and in [ARCHITECTURE.md](ARCHITECTURE.md) is this permitted deterministic serialization of `x`.

No Rust CBOR crate in the review enforces the limits and also validates the deterministic encoding during the decode ([technology review](research/2026-11-30-technology-review.md#4-rust-core-libraries-and-tooling)). For the local vault, the owner selected minicbor 2.3.1 with the alloc feature. The `pact-codec` wrapper checks widths, definite lengths, bounded fields, exact keys and trailing bytes. The candidate subset is unsigned and negative integers, byte strings, text strings, the simple value null, arrays, and maps with integer keys. No current schema uses a negative integer, and the Rust codec does not accept one. The wire messages use the same wrapper and a second encoding check ([decision 10](adr/0049-protocol-freeze.md#decisions)). The fuzz target `approval_request` covers the decoder of the request. The decoder enforces the limits before it allocates, and it checks the canonical encoding. Unit tests cover the codec, and fuzz targets cover decoders that use it.

### 5.2. Text and money

An amount is stored as an integer of minor units together with the currency and the version of the formatting rules. In the example, `amount_minor = 50000`, `currency = "GEL"` is shown as 500.00 GEL. The amount of a payment request is not zero: Rust rejects an amount of 0. Calculations check for overflow. The candidate rules of version 1 are in [DESIGN.md §6.1](DESIGN.md#61-languages-and-formats): the Rust core formats each critical value, and an intent whose currency has no minor unit in ISO 4217 is rejected. Stage A freezes the identifier of the rules.

Payment details have their own type: a bank account, a wallet address, a phone identifier, and other variants are not mixed. Normalization depends on the type and MUST NOT change the meaning. For example, it is not permitted to convert all addresses to lowercase unconditionally.

Pact signs and shows the exact bytes of names and comments. It applies no Unicode normalization form ([decision 11](adr/0049-protocol-freeze.md#decisions)). It is not permitted for the receiving side to silently correct them and show a different text. Control characters and ambiguous bidi characters in critical fields are prohibited or are explicitly visualized by the rules of the schema.

The full significant payment details are available on the confirmation screen. A shortened address or the last four digits can be an additional hint, but not the only display.

### 5.3. Limits of the first version

These are proposed engineering limits, not limits of the cryptographic primitives:

| Object | Proposed limit |
| --- | ---: |
| Structured intent | 16 KiB |
| Usual signed request or response: the signed payload of a capsule without evidence, with the `ToBeSigned` and both signatures | 64 KiB |
| Capsule with additional proofs. Not in version 1, where a complete capsule has at most 68 KiB ([decision 12](adr/0049-protocol-freeze.md#decisions)) | 256 KiB |
| Key bundle together with bounded evidence. In version 1, the evidence of a device admission contains the bundle core and has at most 24 KiB ([admission registry](../protocol/schemas/admission.md#evidence)) | 128 KiB |
| Nesting depth | 16 |
| Fields of one map | 64 |
| Elements of one array | The bound of the schema; 64 for a decoder without a schema |
| Usual text field | 4 KiB or less by the specific schema |
| Simultaneously pending requests of one contact | A small quota, for example 10 |
| One value in the platform secure storage | Exactly 32 bytes for a DEK, a recipient seed and the probe; exactly 72 bytes for a vault rollback anchor |

The root item has depth 1. An element of an array and a value of a map have the depth of their container plus 1; a map key does not add depth. Thus 15 nested arrays around a scalar have depth 16 ([ADR-036](adr/0036-cbor-depth-array-and-evidence-limits.md)).

The limit of an inner object comes from the limit of the object around it, so that each valid inner object fits. For a signed request, the `ToBeSigned` is at most 60,833 bytes and the request body is at most 60,558 bytes ([signed object registry](../protocol/schemas/signed-object.md)). The capsule of the largest signed payload has 66,761 bytes and fits in the limit of 68 KiB. The final limits are refined on real attestation chains and devices. An object over the limit is rejected before expensive cryptographic processing. Compressed attachments and automatically loaded URLs are not necessary in the first version.

## 6. Key bundle

Logical structure:

```text
DeviceKeyBundleCore {
    bundle_format_version
    device_id: Bytes32
    device_epoch: UInt64
    device_signing_bundle
    approval_signing_bundle
    encryption_key
    trusted_confirmation_key: optional
    supported_protocol_profiles
    authorization_policy_version
}

CompositeSigningBundle {
    profile_id
    p256_public_key
    mldsa87_public_key
    purpose
    key_version
}
```

Device management keys and approval keys SHOULD be separate. A key that is permitted to sign transport data does not get the right to change trusted guardians.

`trusted_confirmation_key` is the public key of the Android Protected Confirmation key, if the device has one. It is a candidate field. It binds the confirmation key to the device and to `device_epoch`. A verifier accepts a trusted confirmation proof only from the key in the pinned bundle of the responding device ([ARCHITECTURE.md §14.4](ARCHITECTURE.md#144-protected-confirmation)).

The two parts of a composite bundle are pinned together. It is not permitted to take the P-256 key of one device and the ML-DSA key of a different device and to present them as an already verified combination.

`device_id` is not random. It is the first 32 bytes of a hash of the public keys, so another bundle cannot copy it with other keys. A verifier rejects a core with a different value ([key bundle registry](../protocol/schemas/key-bundle.md#device-id)):

```text
device_id = Truncate(
    SHA512(C([
        "Pact/DeviceId/1",
        device_signing_bundle,
        approval_signing_bundle,
        encryption_key,
        trusted_confirmation_key
    ])),
    first 32 bytes
)
```

The bundle hashes are defined without self-references:

```text
device_bundle_hash = SHA512(C([
    "Pact/DeviceKeyBundle/1", DeviceKeyBundleCore
]))

signing_bundle_hash = SHA512(C([
    "Pact/SigningBundle/1",
    device_bundle_hash,
    key_usage,
    CompositeSigningBundle
]))
```

`recipient_bundle_hash` is the `device_bundle_hash` of the recipient device. The profile and the key reference additionally define the version of the encryption key.

The full `DeviceKeyBundle` consists of the core and external evidence. Signatures, attestations, and their hashes are not part of the core hash that they bind. Evidence can bind an already calculated hash to a new challenge without a cyclic dependency. The verifier calculates the hashes itself.

## 7. Pact-Sign-1: signed objects

### 7.1. Domain separation and the common signed object

The proposed object:

```text
ToBeSigned = C([
    "Pact/SignedObject/1",
    protocol_version,
    signature_profile_id,
    message_type,
    key_usage,
    signing_bundle_hash,
    sender_device_reference,
    intended_recipient_reference,
    relationship_reference,
    sender_trust_head,
    payload
])
```

Then:

```text
sig_classic = ECDSA_P256_SHA256_Sign(classic_key, ToBeSigned)
sig_pq      = Pure_MLDSA87_Sign(pq_key, ToBeSigned, context = empty)
```

The two algorithms sign one logical object. ECDSA applies its defined SHA-256. ML-DSA receives the full `ToBeSigned`. Pact does not introduce a common outer SHA-256 digest that replaces the object for the two signatures.

**Both signatures are mandatory.** The verifier accepts the object only if the two signatures are valid for the registered composite bundle.

The [candidate registry](../protocol/schemas/signed-object.md) assigns the values and the encodings of the fields. `intended_recipient_reference` is the member reference of the recipient person, but in version 1 each device of that person has its own relationship, so one signature covers one device ([additional decision 1](adr/0049-protocol-freeze.md#additional-decisions)).

This composition is weaker than a composite signature scheme. In the terms of RFC 9955, it gives weak non-separability. `signature_profile_id` and `signing_bundle_hash` are inside the signed object, so a Pact verifier rejects an object with one signature, and a key of a different bundle does not verify. But one component signature is still a valid signature of its algorithm over the same bytes for a verifier outside Pact. Composite ML-DSA binds the two signatures more strongly, but it has no pairing of ML-DSA-87 with P-256. Pact keeps this AND composition with P-256, because P-256 is the curve of the ECDSA keys in the Apple Secure Enclave. An external analysis of the composition is a release condition ([ARCHITECTURE.md §17.7](ARCHITECTURE.md#177-external-review)). [RFC 9955][s-rfc9955], [RFC 10073][s-rfc10073].

A component key of a composite signing bundle signs only `ToBeSigned` objects of `Pact-Sign-1`. It MUST NOT sign in a different protocol or format. A Pact verifier MUST NOT accept one component signature alone. The platform flows that need a different signed format use separate keys: the trusted confirmation key ([ARCHITECTURE.md §14.4](ARCHITECTURE.md#144-protected-confirmation)), the attested key for pairing ([§14.5](ARCHITECTURE.md#145-verification-of-hardware-attestation)), and the App Attest key ([§13.7](ARCHITECTURE.md#137-app-attest)).

`sender_trust_head` is the version and the hash of the sender's canonical trust state in the identity scope: the device set and the permissions of the sender ([ARCHITECTURE.md §11.2](ARCHITECTURE.md#112-governing-events)). It is a candidate field. The identity scope exists from the setup of the device, so an object that is signed during pairing also has a head. An endorsement of an identity-scope event carries the state before the event. A [self-revocation](../protocol/schemas/trust.md#self-revocation) carries the state at the time of its signature, and the verifier does not compare it. The head shows a recipient that a newer state exists or that two states conflict. Its limits are in [ARCHITECTURE.md §11.4](ARCHITECTURE.md#114-limit-of-offline-revocation).

The main trial exchange first pins [version 1](../crates/pact-trial/src/identity.rs) and [checks for a matching head](../crates/pact-trial/src/pair.rs). After a [signed change of a linked phone](adr/0052-trust-and-offline-recovery.md#change-the-permissions-of-a-linked-phone), the two linked phones use the newer agreed head. A [circle report](adr/0045-device-continuity.md#exchange-evidence-in-a-trust-circle) can carry a signed self-revocation. It cannot establish that the recipient has all events.

The [introduction](../crates/pact-trial/src/introduction/wire.rs) and [circle](../crates/pact-trial/src/circle.rs) procedures in the main trial use separate management statements with the labels `Pact/Trial/Introduction/1` and `Pact/Trial/Circle/1`. The [remote pairing](adr/0046-remote-contacts.md) signs a third statement with the label `Pact/Trial/RemoteConfirm/1`, also with the approval keys. The witness of an invitation signs the file with its management keys. These experimental inputs are outside the candidate `ToBeSigned` registry. They do not satisfy the production signing rule above.

Hash of the request reference:

```text
request_hash = SHA512(ToBeSigned_request)
```

The signatures are not part of this hash. Thus, a second receipt of a different correct signature of the same request does not create a new action.

This is an application composition. A check of its binding of keys, contexts, and roles is a mandatory part of the external protocol analysis.

### 7.2. Encodings of keys and signatures

For the `Pact-Sign-1` candidate:

- P-256 public key: the uncompressed representation `0x04 || X || Y`, exactly 65 bytes;
- P-256 signature: `r || s`, two 32-byte unsigned big-endian integers;
- during verification, the ranges of `r` and `s` MUST be correct;
- low-S is proposed: the provider normalizes `s` to `min(s, n-s)`, and the verifier rejects the non-canonical form;
- ML-DSA public key and signature: the fixed raw formats of the selected FIPS parameter set;
- a strict adapter converts native DER/SPKI; arbitrary ASN.1 variants are not accepted as the Pact wire format;
- on import of a classical public key, the validity of the point is verified;
- the pure/prehash profile, the context, and the signing variant are fixed identically on Rust, iOS, and Android.

Low-S decreases the representation ambiguity, but it does not make a signature an action identifier. The identifier is the canonical request and its ID.

### 7.3. Signing in the application flow

The request, response, and trust event structures that become `payload` are in [ARCHITECTURE.md §7](ARCHITECTURE.md#7-intent-approval-protocol) and [§11.2](ARCHITECTURE.md#112-governing-events). The pairing transcript and the key confirmation are in [ARCHITECTURE.md §6.2](ARCHITECTURE.md#62-transcript-binding).

An endorsement of an identity-scope trust event is not addressed to one contact. In its signed object, `intended_recipient_reference` and `relationship_reference` are 32 zero bytes. This value means each holder of a pinned bundle of this identity. Thus the same signed event is valid for each contact, and a contact or the holder of a paper copy can forward it without a change. In a later version, a relationship-scope event keeps the two references of its relationship. The [trust registry](../protocol/schemas/trust.md#event) has the encoding.

The [Stage B quorum trial](../tools/compatibility/approval-exchange/QUORUM.md) implements a two-device permission change and contact forwarding. The candidate state and addressing rules apply only to that trial.

A signing provider receives the exact immutable `ToBeSigned` bytes or a handle to the related buffer. A hash in an operation token binds a callback to the operation. It does not replace the message to sign. See [ARCHITECTURE.md §15.2](ARCHITECTURE.md#152-native-interfaces).

### 7.4. Domain separation labels

| Label | Use | Defined in |
| --- | --- | --- |
| `Pact/DeviceId/1` | Device ID from the public keys of the core | [§6](#6-key-bundle) |
| `Pact/DeviceKeyBundle/1` | Hash of the device key bundle core | [§6](#6-key-bundle) |
| `Pact/SigningBundle/1` | Hash of a composite signing bundle | [§6](#6-key-bundle) |
| `Pact/ProtectedConfirmation/1` | Domain of the Android v1 proof in `extraData` | [ARCHITECTURE §14.4](ARCHITECTURE.md#144-protected-confirmation) |
| `Pact/SignedObject/1` | Common signed object | [§7.1](#71-domain-separation-and-the-common-signed-object) |
| `Pact/HPKE/1` | Input of the hash that gives the HPKE `info` of a capsule | [§8.3](#83-context-and-aead) |
| `Pact/VaultRecord/1` | Key derivation of a vault record | [§9.1](#91-record-format) |
| `Pact/VaultAnchor/1` | Hash of the vault bootstrap in the rollback anchor | [VAULT-AND-ARCHIVE.md](VAULT-AND-ARCHIVE.md#rollback-anchor) |
| `Pact/TrustEvent/1` | Hash of a trust event body | [ARCHITECTURE.md §11.2](ARCHITECTURE.md#112-governing-events) |
| `Pact/SelfRevocation/1` | Hash of a self-revocation body | [Trust registry](../protocol/schemas/trust.md#self-revocation) |
| `Pact/Admission/1` | Hash of an admission transcript | [Admission registry](../protocol/schemas/admission.md) |
| `Pact/TrustState/1` | Hash of the canonical trust state | [ARCHITECTURE.md §11.2](ARCHITECTURE.md#112-governing-events) |
| `Pact/PairingOffer/1`, `Pact/Pairing/1` | Pairing offer and transcript | [Pairing registry](../protocol/schemas/pairing.md) |
| `Pact/RemotePairing/1` | Remote pairing transcript, a draft | [Remote pairing registry](../protocol/schemas/remote-pairing.md) |
| `Pact/TrustPolicy/1`, `Pact/RelationshipPolicy/1`, `Pact/ResponderSet/1` | Identity policy, request policy and responder set | [Trust registry](../protocol/schemas/trust.md) |
| `Pact/VoiceKey/1` | Research: derivation of the pairwise voice key | [§13.2](#132-model) |
| `Pact/VoiceCode/1` | Research: voice code | [§13.2](#132-model) |

The debug trial and Stage B use labels that start with `Pact/Trial/`. They are not part of the candidate protocol ([decision 1](adr/0049-protocol-freeze.md#decisions)). The Android storage adapter uses the local label `Pact/SecureStorage/1/` in the associated data of a wrapped secret. That label is not part of the protocol. The exceptions to the trial prefix are `Pact/ProtectedConfirmation/1` and the labels of the shared test vault: their content is the same as in this table. Only the Cargo feature `trial` compiles the trial label of a signed request, and the release check rejects that feature.

The candidate manifest uses a separate derived key with the label `Pact/VaultManifest/1`. The [record and manifest format](VAULT-AND-ARCHIVE.md#vault-records) specifies the derivation, authenticated headers, and rollback limits.

## 8. Pact-Seal-2: capsule encryption

### 8.1. Candidate

Each capsule gets a new HPKE context. The context encrypts exactly one message. After that, the context is destroyed.

Pact uses **HPKE Base**, because X-Wing does not give AuthEncap/AuthDecap. Signatures inside the ciphertext authenticate the author. Any party that knows the public key of the recipient can create an HPKE Base ciphertext. Thus, a successful decryption does not prove the identity of the sender. [X-Wing][s-xwing], [RFC 9180][s-hpke].

### 8.2. Logical structure

The [candidate capsule format](CAPSULE-FORMAT.md) assigns the CBOR keys and lengths. Its compatibility check reproduces the complete capsule and tests authenticated decryption with a second provider.

```text
Capsule {
    header: {
        format_version
        encryption_profile_id
        capsule_id: Bytes32
        recipient_key_reference
    }
    encapsulated_key
    ciphertext_and_tag
}
```

Each HPKE plaintext is one tagged content item. Tag 0 carries one signed payload. Tag 1 carries one complete governing-event envelope. Each endorsement signs the same event hash with the signer's own binding. The signed message or event body binds the presence and SHA-512 digest of any attached evidence. The receiver applies the preceding policy to the original endorsements. See [the encoding and acceptance rules](CAPSULE-FORMAT.md#encoding).

The recipient issues a random 32-byte routing reference for each relationship, direction, and recipient key generation. The cleartext header carries this reference. The receiver obtains the bundle hash and key version for HPKE from the local routing record. Names, intent terms, the bundle hash, and the recipient key version stay out of the header.

### 8.3. Context and AEAD

Candidate context:

```text
info = SHA512(C([
    "Pact/HPKE/1",
    encryption_profile_id,
    recipient_bundle_hash,
    recipient_key_version
]))

aad = C(header)
```

The `info` value is a 64-byte hash. RFC 9180 recommends a limit of 64 bytes for this value, and its successor requires support for 64 bytes only. The structure before the hash is longer, because it contains a 64-byte bundle hash. [RFC 9180][s-hpke], [HPKE successor][s-hpke-bis].

Sequence:

```text
seal(content, recipient):
    verify_recipient_key_and_profile_policy()
    (enc, context) = HPKE.SetupBaseS(recipient_public_key, info)
    ciphertext = context.Seal(aad, C(content))
    erase_context()
    return Capsule(header, enc, ciphertext)
```

`Open` uses the same profile, key, `info`, and AAD. Each error gives one general refusal to open the capsule. A network response MUST NOT give a detailed oracle about which internal cryptographic check failed.

The AAD is authenticated but not encrypted. If a stable ID is added to it, that ID becomes transport metadata.

### 8.4. Nonce and resend

The standard HPKE key schedule and sequence number control the AES-GCM nonce. Pact does not replace this logic with its own random 96-bit nonce.

At each handoff, Rust checks that the current key and profile still permit release. A permitted redelivery sends **the same stored capsule bytes**. The application does not restore an old HPKE context with a counter that is reset to zero. If a new capsule is necessary, a fully new context is created.

A second encryption of an identical signed response does not create a new approval: the application still verifies the same request ID and state. But storage of the original capsule makes idempotency and error investigation simpler.

## 9. Pact-Vault-1: local storage encryption

The vault design, the manifest, and the lock procedure are in [ARCHITECTURE.md §10](ARCHITECTURE.md#10-local-storage). The [vault record specification](VAULT-AND-ARCHIVE.md#vault-records) defines the candidate CBOR fields and the exact HKDF and AEAD inputs for the record and manifest.

### 9.1. Record format

SQLite MUST store only the opaque record ID and the AEAD ciphertext with its tag in each record row. The encrypted manifest holds the complete record header and the SHA-512 digest of the sealed value.

```text
records(id, sealed)
manifest_entry = [header, SHA512(sealed)]
header = {0: 1, 1: vault_id, 2: record_id, 3: record_type,
          4: record_version, 5: key_generation, 6: record_nonce}
```

Derive the record key from the generation salt and the vault DEK through HKDF-SHA-512 with the label `Pact/VaultRecord/1`, the vault ID, the record type and the record ID. Generate a fresh 24-byte record nonce for each encryption. For the record nonce and the manifest nonce, the vault seal operation MUST get the nonce from the system CSPRNG and MUST return it with the ciphertext. The public API of the vault seal operation MUST NOT accept a nonce from the caller. Use the entire canonical `C(header)` as AAD. The sealed value MUST NOT include a clear header or nonce prefix.

One [bootstrap row](VAULT-AND-ARCHIVE.md#local-schema-version-2) supplies the vault ID, salt, key generation, manifest version and manifest nonce needed to open the encrypted manifest. Authenticate the manifest before using its entries. Verify exact row membership, digests and record authentication before releasing any value. A complete older snapshot can still authenticate. The [rollback rules](VAULT-AND-ARCHIVE.md#vault-records) apply.

### 9.2. Why XChaCha20-Poly1305

A 192-bit nonce is convenient for independent random records and decreases the risk of an accidental collision in comparison with a short nonce. The primitive does not permit intentional nonce reuse with one key. It does not correct a bad RNG, and it does not make the database current. [XChaCha20-Poly1305 documentation][s-xchacha].

On Android, a hardware AES key protects the DEK at rest, and this key needs user authentication for each use. On iOS, the DEK is a system-protected Keychain item with the `userPresence` access control. Each open of the DEK needs the presence of the user ([ARCHITECTURE.md §10.2](ARCHITECTURE.md#102-vault-design)). This is not equivalent to a universal public API for an arbitrary non-exportable AES key in the Secure Enclave.

## 10. Archive encryption and password export

The content of the archive and the import rules are in [ARCHITECTURE.md §11.6](ARCHITECTURE.md#116-data-archive). The [trial archive](adr/0043-trial-data-recovery.md) supports the recovery key mode only.

### 10.1. Recovery key

The default export generates a fresh random 256-bit recovery key per archive. The [archive envelope](VAULT-AND-ARCHIVE.md#archive-envelope) specifies XChaCha20-Poly1305, the nonce, the authenticated header and the key modes. The [import rules](VAULT-AND-ARCHIVE.md#complete-import-or-no-change) require one durable transaction for the full import. Do not use the device identity key for this purpose.

### 10.2. Password export

If the product supports a password in place of a random recovery key, the key is derived through Argon2id. The format stores the version, the salt, the parameters, and the AEAD identifier. The header is authenticated.

The initial configuration for measurements is the second recommended option of RFC 9106: 64 MiB of memory, three passes, four lanes, a 128-bit salt, and a 256-bit output. The real limits of a mobile application are verified on the target devices. The parameters do not decrease silently. [RFC 9106][s-argon2].

The password stays the limit of strength. One Argon2id run does not make a short PIN a high-entropy key. For a hostile archive, the upper limits of memory and time are checked before the KDF starts, so that the header does not become a DoS vector.

## 11. Forward secrecy and post-compromise security

### 11.1. Guarantee of the first version

The first capsule profile **does not claim forward secrecy against a later compromise of the long-term private key of the recipient**. If an attacker stored the ciphertext and then got this key, HPKE lets the attacker open the related past capsules. A fresh encapsulation for each message does not change this by itself. [RFC 9180, security considerations][s-hpke].

This limit is especially important for the history of intents and payment details. A short validity period protects the acceptance of a response, but it does not delete the old ciphertext from the archive of the adversary.

### 11.2. What the base architecture can do now

- store a minimum of plaintext history;
- keep unnecessary data out of the intent;
- separate keys by purpose;
- in a later version, rotate recipient keys with clear epochs;
- stop the use of revoked keys;
- delete unnecessary old secrets, with the limits of backups and blob copies taken into account.

This decreases the scope of a compromise. It does not automatically make the profile a protocol with FS.

### 11.3. The next session protocol

Full messaging SHOULD use an analyzable construction with authenticated prekeys, management of one-time keys, a ratchet, and rules for recovery after compromise.

The public Signal specifications describe PQXDH, Double Ratchet, Sparse Post-Quantum Ratchet, and Triple Ratchet. They are a useful base for analysis. A change of the identity keys, the signatures, or the Pact scenarios makes it necessary to verify again which properties stay. [Signal Double Ratchet][s-signal-ratchet], [PQXDH][s-signal-pqxdh].

Recommendation for the project: a separate session design document and an independent review before the product makes these promises.

### 11.4. FS and PCS are different

**Forward secrecy** limits the ability to read past messages after a specific future key compromise.

**Post-compromise security** describes the restoration of confidentiality of future exchange after the adversary loses access, when the protocol gets the necessary new secret material.

The operation `new_key = Hash(old_key)` does not give PCS against an adversary that knows `old_key` and can calculate the next chain. A change of network keys also does not remove continued control of the end device.

### 11.5. One-time native keys

CryptoKit has a software `MLKEM768.OneTimePrivateKey` with consuming semantics: the object is not intended for storage or for a second decapsulation. This type starts with iOS 27. The current iOS 26.0 deployment target does not depend on this type. iOS 27 also adds `XWingMLKEM768X25519.OneTimePrivateKey`. The Secure Enclave does not support these one-time types. [MLKEM768.OneTimePrivateKey][s-apple-onetime], [X-Wing one-time key][s-apple-xwing-onetime]. This is a useful local restriction, not ready proof of FS for the full protocol. [Quantum workflows][s-apple-quantum].

In the future, these rules are equally important: issue of a prekey, its consumption, crash recovery, and the prohibition to restore used material from a backup.

## 12. Research: information-theoretic mode

### 12.1. Status

This section answers the requirement to consider protection that does not depend on computational breakthroughs. It describes the mathematical model and the engineering obstacles. The mode **is not part of the claimed guarantees of Pact's normal mode** and is not called ready "unbreakable mobile encryption".

### 12.2. One-time pad

For a message of the same length that is selected in advance:

```text
K <- uniform independent secret bits, length(K) = length(M)
C = M XOR K
M = C XOR K
```

With an independent uniform `K` that the adversary does not know and that is used one time, the ciphertext gives no information about the content of `M`. The length and the metadata need a separate analysis. [Perfect secrecy of the OTP][s-barak-otp].

Strictly prohibited:

- reuse of a pad segment;
- use of one segment in two directions;
- expansion of a short seed with an ordinary CSPRNG and the name "information-theoretic OTP" for the result;
- a claim that the full mode is unconditional if the pad was delivered only under computational encryption;
- disregard of pad copies in a backup or cloud storage.

### 12.3. Wegman–Carter authentication

The OTP does not protect against changes of the ciphertext. Conceptually, an independent information-theoretic MAC is necessary:

```text
tag_i = h_auth_key(encode(header, ciphertext_i)) XOR one_time_mask_i
```

The hash family and the key consumption MUST give the necessary bound on the forgery probability. The mask is independent and one-time. The authentication keys are not the same as the encryption pad. The classical basis of this construction is the work of Wegman and Carter. [Wegman–Carter][s-wegman].

It is not permitted to claim a forgery probability of exactly `2^-128` only because the tag has 128 bits. The claim needs the properties of the selected family, a length limit, an analysis of multiple attempts, and rules for reuse of its key material.

### 12.4. Material consumption

Separate pools:

```text
pair A -> B: encryption pads, authentication material
pair B -> A: encryption pads, authentication material
```

Each material gets an unambiguous range/ID. Before the release of the ciphertext, the sender durably marks the consumption. If the write result is uncertain, the range is considered consumed.

The recipient does not release the plaintext before the MAC check. A repeated message does not consume the same material for a new action and does not return the record to the "free" state.

### 12.5. Why an ordinary phone is not sufficient for an absolute promise

The system CSPRNG gives practical computational randomness, but one API call does not prove the physical entropy that the full scheme needs.

If the pad is stored in a file under AES, the protection of that file stays computational. If it arrived through a PQ channel, the secrecy of the delivery depends on PQ cryptography. If an attacker rolls back the two sides to the state before consumption, there is a risk of a repeated pad.

A strict mode needs independently justified generation, secret transfer, storage, authentication, destruction, and rollback protection. Physical proximity does not prove by itself that no camera recorded the QR code with the secret pad.

### 12.6. Product decision

The first version does not offer an "absolute protection" switch. A research implementation is possible only as a separate profile with explicitly stated assumptions and a check on a specialized operation model.

When the material is exhausted, the operation stops. A change to ordinary PQ encryption is possible only as an explicitly different action with different guarantees, not as a silent continuation of the same mode.

## 13. Research: voice code mode

### 13.1. Status

This section describes a direction for networks where no data carrier works and only a voice call or SMS is available. These channels are not always available: in the shutdown in Iran in January 2026, SMS returned only after about eight days. The channel between two devices that are near each other is the only channel that does not depend on a network operator. [Al Jazeera][s-aljazeera-sms]. The mode **is not part of the first version**. It is a feature for version 2, and it needs a separate specification and an independent analysis ([ARCHITECTURE.md §2.2](ARCHITECTURE.md#22-functions-that-need-a-separate-specification)). This document gives it no profile identifier.

A capsule cannot go through such a channel: its size is several kilobytes ([§3.5](#35-sizes-that-have-an-effect-on-the-product)). The mode replaces the signed capsule with a short code that one person reads to the other. A challenge-response code over transaction data is an established construction, and OCRA is one example. [RFC 6287][s-ocra].

### 13.2. Model

During pairing, the two devices establish an additional pairwise symmetric key for the relationship. Candidate: each party sends a random 32-byte contribution inside its key confirmation capsule ([ARCHITECTURE.md §6.2](ARCHITECTURE.md#62-transcript-binding)):

```text
K_voice = HKDF-SHA-512(
    ikm    = initiator_contribution || responder_contribution,
    info   = C(["Pact/VoiceKey/1", relationship_id, pairing_transcript_hash]),
    length = 32
)
```

First-version pairing does not send these contributions and does not create `K_voice`. A later version can establish the key through signed capsules between paired devices. That exchange, the storage of the key, and its exclusion from the archive are part of the separate specification.

The exchange on a call:

1. The two users enter the same small set of intent fields by hand, for example the intent type, the amount, the currency, and the last digits of the account.
2. The device of the initiator shows a short random challenge. The initiator says it.
3. The responder enters the challenge. The device of the responder shows the fields, gets the user authorization, and calculates the code. The responder says the code.
4. The device of the initiator calculates the same code and compares the two values in constant time.

```text
code = Truncate(
    HMAC-SHA-512(K_voice, C(["Pact/VoiceCode/1", direction, intent_fields, challenge])),
    8 decimal digits
)
```

### 13.3. Why the guarantees are weaker

- **The key is symmetric.** Each of the two parties can calculate each code. The code proves nothing to a third party. A compromise of one device lets the attacker create the codes of the two directions for this relationship.
- **The code is short.** The forgery probability for one attempt depends on the code length. The mode needs a limit on attempts, a challenge that is used one time, and a short validity period. NIST SP 800-63B-4 gives reference values for a short secret: at least six decimal digits, a validity of at most 10 minutes, and at most 100 consecutive failed attempts. [NIST SP 800-63B-4][s-sp80063b].
- **The fields are entered by hand.** Only a small fixed set of fields is possible. The last digits of an account are not the full payment details. A difference in one field gives a failure, not a partial result.
- **The key is not a hardware signing key.** The storage and the authorization of `K_voice` on the two platforms need a separate analysis.
- **A social relay stays possible**, as in the signed protocol ([ARCHITECTURE.md §7.9](ARCHITECTURE.md#79-what-the-protocol-does-not-do)).

The mode has one property that the signed protocol does not have: a code does not prove which of the two parties made it. This is a limited property. A seized device still contains the key and the relationship record, and a call log or an SMS log still shows the exchange.

### 13.4. Product decision

The first version does not contain this mode. Version 2 can add it after its separate specification and analysis. If it adds the mode, a voice code is a separate message purpose with its own result wording. It MUST NOT be shown as a signed approval. A change from the signed protocol to the voice code is an explicitly different action with different guarantees, not a silent fallback.

## 14. Cryptographic libraries and trusted code base

### 14.1. Selection criteria

For local vault keys, use RustCrypto x-wing 0.1.1 with zeroization enabled. The library clears owned private keys. It does not explicitly clear all temporary buffers used for key expansion. The stored 32 bytes are the private X-Wing seed. Import them directly. Do not apply HPKE `DeriveKeyPair` to an existing seed. Compare the derived public key with its authenticated commitment at each use. Stage B checks this import against its draft-05 vector and opens a sealed response with the previous seed. The approval covers local key management only. It grants no production transport or signing authority.

The [Stage B crate](../tools/compatibility/approval-exchange/Cargo.toml) and [main trial crate](../crates/pact-trial/Cargo.toml) pin hpke 0.15.3 for X-Wing. The [Stage B test](../tools/compatibility/approval-exchange/README.md) checks the draft-05 key derivation against the Go and Apple check. Only Stage B uses rustls-webpki 0.103.17, ring 0.17.14, rustls-pki-types 1.16.0 and der 0.8.3 for Android key attestation. These tests do not complete the evaluation for production. The owner selected this `hpke` version for the capsules on 22 December 2026 ([decision 3](adr/0049-protocol-freeze.md#decisions)), and its evaluation on phones stays open.

A candidate MUST pass an evaluation of the specific version and the specific modules:

1. Conformance to the necessary FIPS/RFC/draft and its errata.
2. Support of the exact parameters, context, and encodings.
3. Cross-platform test vectors.
4. Constant-time / secret independence properties and their scope.
5. Operation on real ARM64 targets and in hardening modes.
6. Management of secret memory.
7. History of external analysis, fixes, and open advisories.
8. Volume of `unsafe`, FFI, and transitive dependencies.
9. The ability to pin versions and reproduce the build.
10. Support of the selected organization of native key providers.

This document does not declare a cryptographic library "verified" only because the crate is popular.

A portable backend enters release code only after an evaluation against these criteria. The [signature spike](research/2026-12-04-signature-backend-spike.md) compared RustCrypto, libcrux, and aws-lc-rs. The owner then selected RustCrypto for signature verification ([§14.5](#145-evaluated-dependencies)). For the capsules, the owner selected RustCrypto `hpke` 0.15.3 ([decision 3](adr/0049-protocol-freeze.md#decisions)). Its evaluation on phones stays a condition, and no release crate uses it before that evaluation and the audit of its crates ([ADR-038](adr/0038-candidate-decisions-and-trial-path.md#consequences)). No other library of [§14.2](#142-candidates) enters release code without a decision of the owner.

### 14.2. Candidates

| Option | Strength | What must be verified |
| --- | --- | --- |
| Native CryptoKit / AndroidKeyStore | System keys and hardware restrictions | Exact configuration, wire compatibility, authorization |
| libcrux subcrates | Rust and formally verified components | Status of each component, targets, API, side channels, zeroization, open advisories |
| Selected RustCrypto crates | Small portable primitives and explicit dependencies | Audit of the specific version and parameters |
| aws-lc-rs | Rust API to AWS-LC | C/C++ dependency, mobile build, necessary modes, and FFI |

`libcrux` is explicitly marked as pre-release on the date of the check. Its documentation tells apart the areas of formal verification. It does not claim proven resistance of all compiled binaries to side channels or full zeroization. It is a good candidate for evaluation, not a ready guarantee of the full system. [libcrux][s-libcrux].

Facts of 2026 that concern the selection: the libcrux project moved to a new repository owner. RustSec lists four advisories for `libcrux-ml-dsa`, two of them in signature verification, and advisories for `hpke-rs`, one of them a nonce reuse in an HPKE context with a critical rating. The RustCrypto crates `ml-kem`, `ml-dsa`, and `x-wing` had no independent audit. The versions and the sources are in the [technology review](research/2026-11-30-technology-review.md#4-rust-core-libraries-and-tooling). [libcrux repository][s-libcrux-repo], [RustSec: libcrux-ml-dsa][s-rustsec-mldsa], [RustSec: hpke-rs][s-rustsec-hpke].

`aws-lc-rs` calls AWS-LC through FFI and needs a C/C++ toolchain. It is not pure Rust. A FIPS feature or the use of a FIPS algorithm does not mean certification of a full mobile application. [aws-lc-rs][s-aws-lc].

### 14.3. Minimal combinations

A release selects one portable backend for each profile and explicitly defined native providers. A different independent backend is useful in CI for differential verification.

On an error, the application does not try all libraries and algorithms until some check returns success. Such behavior creates ambiguity and a downgrade surface.

### 14.4. Randomness and side channels

Production gets randomness from the system CSPRNG through a verified adapter. A test RNG with a fixed or reproducible test seed is permitted only in test builds and is excluded from the release. This requirement does not prohibit a standardized internal deterministic expansion of correctly obtained secret state.

All required checks, with KEM input validation and the handling of an incorrect ciphertext, come from the specific specification and implementation. Own "accelerations" of the mathematics and early exits that depend on secrets are prohibited without a separate analysis.

Comparison of secret values and MACs uses suitable constant-time primitives. Stage B uses the RustCrypto constant-time slice comparison for both the direct challenge digest and the full expected signed input of a recipient key proof. The encoded lengths are public. Rate limits and size limits are necessary even with correct cryptography: an expensive signature does not make DoS impossible.

### 14.5. Evaluated dependencies

This section records the evaluation of [§14.1](#141-selection-criteria) for each dependency that handles secrets and that the owner approved. The `config.toml` file of each `cargo vet` store that has such a dependency refers to it ([STATIC-ANALYSIS.md §3.5](STATIC-ANALYSIS.md#35-supply-chain)).

**Local vault provider.** On 2 December 2026 the owner selected RustCrypto for the local vault. The exact pins are `chacha20poly1305` 0.11.0 (alloc and zeroize), `hkdf` 0.13.0, `sha2` 0.11.3 (zeroize), and `getrandom` 0.4.3. The workspace uses `getrandom` 0.4.4 since 16 December 2026, and the owner approved this version on 24 December 2026. These crates have their default features disabled. On 3 December 2026 the owner approved `hmac` 0.13.0 (zeroize) as a direct dependency in place of `hkdf`, which was already its transitive dependency. `hkdf` 0.13.0 keeps the HKDF output block `T(1)` in a buffer that it does not clear, and the first 32 bytes of that block are the AEAD key. Thus `pact-crypto` composes the derivation from HMAC ([§3.8](#38-hash-hkdf-and-aead-do-different-tasks)). `hkdf` 0.13.0 stays as a test dependency, as the reference for that derivation. Cargo.lock records the transitives. Native Keychain and Keystore still enforce per-open user presence. Later decisions selected the provider for signature verification (below), `x-wing` 0.1.1 for the local vault keys ([§14.1](#141-selection-criteria)) and `hpke` 0.15.3 for the capsules ([decision 3](adr/0049-protocol-freeze.md#decisions)). A production archive provider requires its own decision.

The optimized ARM64 comparison used the public XChaCha20-Poly1305 appendix A.1 vector on a physical iPhone and Pixel. RustCrypto and libcrux-chacha20poly1305 0.0.11 produced the expected ciphertext and tag. Each opened the other's output and refused a changed ciphertext. RustCrypto HKDF-SHA-512 produced the expected 32-byte output for Wycheproof case 74 on each phone. The aws-lc-rs 1.19.0 AEAD interface offers the 12-byte ChaCha nonce and lacks the required XChaCha construction. [XChaCha vector](https://datatracker.ietf.org/doc/html/draft-irtf-cfrg-xchacha-03#appendix-A.1) · [Wycheproof HKDF-SHA-512](https://github.com/C2SP/wycheproof/blob/main/testvectors_v1/hkdf_sha512_test.json)

The RustCrypto AEAD enables explicit cipher key erasure. Pact clears the extract output, the HKDF output block, derived record keys and its owned plaintext buffers. The HMAC outputs are `CtOutput` values, which clear themselves on drop. Platform and library temporaries can survive a return. The upstream constant-time claim for the portable Poly1305 path requires constant-time multiplication. The crates include architecture-specific code and intrinsics. Bundled SQLite also adds native code to both clients. The historical NCC review covered earlier code. These device tests establish interoperability for the tested paths. They do not establish binary-level constant time, memory erasure by the compiler, or a security audit of the pinned releases. [RustCrypto security notes](https://docs.rs/chacha20poly1305/0.11.0/chacha20poly1305/#security-notes)

**Signature verification provider.** On 4 December 2026 the owner selected RustCrypto for the verification of the two signatures of `Pact-Sign-1` ([§7](#7-pact-sign-1-signed-objects)), after the comparison spike of RustCrypto, libcrux and aws-lc-rs. The exact pins are `ml-dsa` 0.1.2 and `p256` 0.14.0 (with `ecdsa` 0.17.1 since 10 December 2026), with their default features disabled. `p256` has only the `ecdsa` feature. The spike, its vectors and the full results are in [the research note](research/2026-12-04-signature-backend-spike.md). The Rust core uses these crates to verify public data. The device signing keys are in the native providers ([ARCHITECTURE.md §13.2](ARCHITECTURE.md#132-secure-enclave-provider), [§14.1](ARCHITECTURE.md#141-hardware-ml-dsa)); a software signing path needs its own decision. The workspace uses `ml-dsa` 0.1.3 since 16 December 2026. Its Wycheproof tests pass, and the owner approved this pin on 22 December 2026 ([decision 4](adr/0049-protocol-freeze.md#decisions)).

| Criterion | Result |
| --- | --- |
| 1. Conformance | The two crates pass the Wycheproof ML-DSA-87 verification vectors (241) and the ECDSA P-256 SHA-256 `r \|\| s` vectors (262) |
| 2. Parameters and encodings | Pure ML-DSA-87 with a context of 0 to 255 bytes, raw key and signature formats. `p256` also accepts a compressed key and a high-S signature, so `pact-crypto` checks the exact uncompressed key and low-S itself ([§7.2](#72-encodings-of-keys-and-signatures)) |
| 3. Vectors | The same results on macOS, the iOS simulator and the Android emulator; interop with libcrux and aws-lc-rs in both directions |
| 4. Constant time | Not measured. Verification uses public inputs. `ml-dsa` had a timing advisory in signing, RUSTSEC-2025-0144, fixed before 0.1.0 |
| 5. ARM64 targets | Builds and runs on `aarch64-apple-ios-sim` and `aarch64-linux-android`; builds for `aarch64-apple-ios` |
| 6. Secret memory | Not applicable to verification: no secret enters the crates |
| 7. Advisories | No open RustSec advisory for the pins on 4 December 2026. `ml-dsa` was never independently audited |
| 8. `unsafe` and dependencies | No `unsafe` code in `ml-dsa`, `p256` and `ecdsa`; four lines in `elliptic-curve`. Pure Rust. `p256` uses `sha2` 0.11.3, the pin of the vault |
| 9. Pins | Exact pins in `crates/pact-crypto/Cargo.toml` and `Cargo.lock`; `cargo vet` exemptions until audits exist |
| 10. Native providers | The native signers produce the signatures; a test of the Secure Enclave and Android Keystore output against this verifier is part of the device spike |

**`zeroize` 1.9.2** (RustCrypto, `Apache-2.0 OR MIT`), approved by the owner on 1 December 2026. `pact-crypto` uses it for the secret buffer type `SecretBytes` ([ARCHITECTURE.md §15.7](ARCHITECTURE.md#157-memory)). It is not a cryptographic primitive.

| Criterion | Result |
| --- | --- |
| 1. Conformance | Not applicable: the crate implements no standard |
| 2. Parameters and encodings | Not applicable |
| 3. Vectors | Not applicable. The unit tests of `SecretBytes` cover the use |
| 4. Constant time | The zeroing writes do not depend on the secret values. The crate does not compare secrets |
| 5. ARM64 targets | The crate has an `aarch64` module and builds for the iOS and Android targets of the workspace |
| 6. Secret memory | The writes are volatile, with an optimization barrier. The crate does not prevent copies by moves, by reallocation, in registers, or on the stack, and it does not lock memory. `SecretBytes` does not reallocate its buffer ([ARCHITECTURE.md §15.7](ARCHITECTURE.md#157-memory)) |
| 7. Advisories | No RustSec advisory for the crate on 1 December 2026 (`cargo deny check`) |
| 8. `unsafe` and dependencies | About 20 `unsafe` sites for the volatile writes and the barriers. No dependency with the default features; `serde` and `zeroize_derive` are optional. The release graph does not enable them. The trial enables `zeroize_derive` through its dependencies |
| 9. Pins | `=1.9.2` in the workspace and in `Cargo.lock`; a `cargo vet` exemption until an audit exists |
| 10. Native providers | The native adapter clears the temporary transfer buffers that it controls. It does not clear the Keychain `NSData` and `CFData` copies, the intermediate buffers of the Keystore cipher, or the wrapped bytes of the secret file ([ARCHITECTURE.md §15.2](ARCHITECTURE.md#152-native-interfaces), [§15.3](ARCHITECTURE.md#153-uniffi)) |

## 15. Mandatory cross-platform vectors

These are acceptance requirements. The [protocol inventory](../protocol/README.md) distinguishes the available test inputs from the planned common suite.

- Pairing rejects swapped or substituted directional routing references in the signed transcript.
- A contact verifies a second device's admission under the preceding policy. The contact and the device use fresh directional references and prove access to their own X-Wing keys (§4.5). A broker's signature alone MUST NOT activate either route.
- Signature on iOS → verification in Rust and on Android.
- Signature on Android → verification on iOS and in Rust.
- Pure ML-DSA with the selected context ([§3.4](#34-ml-dsa-role-and-use)), negative cases with a different context/prehash.
- Two ML-DSA signatures of one message from one provider: the two are different, and each one verifies.
- P-256 DER ↔ raw, low-S, incorrect lengths and ranges.
- Exact X-Wing/HPKE ciphertexts, public keys, the structure before the `info` hash, the 64-byte `info`, and AAD.
- A change of one field of the request, the addressee, the epoch, the profile, or the key usage.
- One missing signature with a correct second signature.
- The same document with a non-canonical CBOR encoding.
- Duplicate fields, unexpected types, large lengths, and deep nesting.
- A conflict of two decisions for one authenticated request ID.
- The same capsule bytes from the file, the QR image, and the text representation.
- Negative: a signed object without `sender_trust_head`, and a signed object with a changed head.
- A trust head with the same version and a different hash, and a head that is older than an earlier head of the same device.
- A trust head with version 0, which no trust state has.
- An identity-scope trust event that is accepted from a capsule and as an open signed object.
- Negative: a self-revocation event for a bundle whose earlier policy does not list this path.
- Negative: a valid trusted confirmation proof from a confirmation key that is not registered in the bundle of the responding device (a different phone).
- Negative: a trusted confirmation proof for the opposite decision on the same request.
- Negative: a possession statement of the approval keys that only the management bundle signed.

The other verification levels (protocol attacks, fault injection, device tests, fuzzing, supply chain, external review) are in [ARCHITECTURE.md §17](ARCHITECTURE.md#17-security-verification-and-release-conditions).

## 16. Open cryptographic decisions

The full list of decisions to finalize before production is in [ARCHITECTURE.md §19](ARCHITECTURE.md#19-decisions-to-finalize-before-production). The rows that concern this document are: the HPKE/X-Wing wire profile, the portable backend, hardware X-Wing, pure ML-DSA, the hybrid signature, management keys, two auth-per-use operations, pairing key confirmation, history, updates of a vulnerable profile, capsule representations, the trust head, self-revocation, the voice code mode, the CBOR codec, the external review, and zeroization.

The initial decisions of the project owner date from 1 December 2026. On 22 December 2026 the owner accepted the [decisions for the protocol freeze](adr/0049-protocol-freeze.md#decisions). The register records each decision and the work that stays open. Some decisions still need a device test, for example the boot identifier. A construction that this document calls a candidate stays a candidate until Stage A freezes the profile. Before Stage A is complete ([ARCHITECTURE.md §18.1](ARCHITECTURE.md#181-stage-a-freeze-the-protocol)), experimental implementations MUST NOT exchange production approvals or promise long-term compatibility.

## 17. Primary sources

The documentation was checked on the date of this document. Dynamic pages of libraries and platforms can change. A release MUST also pin the versions of the SDKs, the sources, and the applied errata. FIPS 203 and FIPS 204 have lists of potential updates; one FIPS 204 item changes the minimum loop limit of internal signing from 814 to 821. A check of these statements against current sources is in the [technology review](research/2026-11-30-technology-review.md). [FIPS 204 potential updates][s-fips204-errata]. The platform sources (Apple, Android, tooling) are in [ARCHITECTURE.md §22](ARCHITECTURE.md#22-primary-sources-and-context).

### 17.1. Cryptography and formats

- [FIPS 203: ML-KEM][s-fips203].
- [FIPS 204: ML-DSA][s-fips204].
- [FIPS 205: SLH-DSA][s-fips205].
- [FIPS 186-5: Digital Signature Standard][s-dss].
- [FIPS 180-4: Secure Hash Standard][s-sha2].
- [NIST SP 800-227: recommendations for KEMs][s-kem-guidance].
- [NIST SP 800-38D: GCM][s-gcm].
- [RFC 9180: HPKE][s-hpke] and its [successor draft][s-hpke-bis].
- [X-Wing draft-11][s-xwing].
- [PQ HPKE draft-05][s-pqhpke].
- [RFC 5869: HKDF][s-hkdf].
- [RFC 8949: CBOR][s-cbor].
- [RFC 9106: Argon2][s-argon2].
- [RFC 6287: OCRA][s-ocra].
- [RFC 9955: hybrid signature spectrums][s-rfc9955] and [RFC 10073: composite ML-DSA][s-rfc10073].
- [NIST IR 8547: transition to post-quantum cryptography][s-ir8547], the [CNSA 2.0 profile][s-cnsa], and [BSI TR-02102-1][s-bsi].
- [NIST SP 800-63B-4][s-sp80063b].
- [Apple: MLKEM768.OneTimePrivateKey][s-apple-onetime] and [X-Wing one-time key][s-apple-xwing-onetime].
- [Al Jazeera: SMS restored in Iran, January 2026][s-aljazeera-sms] — context of the voice code direction.
- [XChaCha20-Poly1305: documentation of the libsodium implementation][s-xchacha].
- [Signal: PQXDH][s-signal-pqxdh] and [Double Ratchet / PQ ratchets][s-signal-ratchet].
- [Apple: quantum-secure workflows][s-apple-quantum].

### 17.2. Libraries

- [libcrux: status and areas of verification][s-libcrux].
- [aws-lc-rs: FFI and build requirements][s-aws-lc].
- [libcrux repository][s-libcrux-repo], [RustSec: libcrux-ml-dsa][s-rustsec-mldsa], and [RustSec: hpke-rs][s-rustsec-hpke].

### 17.3. Theoretical basis

- [Clay Mathematics Institute: P versus NP][s-clay].
- [Boaz Barak: perfect secrecy and the one-time pad][s-barak-otp].
- [Boaz Barak: computational security][s-barak-computational].
- [Wegman–Carter: authentication with universal hashing][s-wegman].

[s-fips203]: https://csrc.nist.gov/pubs/fips/203/final
[s-fips204]: https://csrc.nist.gov/pubs/fips/204/final
[s-fips205]: https://csrc.nist.gov/pubs/fips/205/final
[s-dss]: https://csrc.nist.gov/pubs/fips/186-5/final
[s-sha2]: https://csrc.nist.gov/pubs/fips/180-4/upd1/final
[s-kem-guidance]: https://csrc.nist.gov/pubs/sp/800/227/final
[s-gcm]: https://csrc.nist.gov/pubs/sp/800/38/d/final
[s-hpke]: https://www.rfc-editor.org/rfc/rfc9180.html
[s-xwing]: https://datatracker.ietf.org/doc/html/draft-connolly-cfrg-xwing-kem-11
[s-pqhpke]: https://datatracker.ietf.org/doc/html/draft-ietf-hpke-pq-05
[s-hkdf]: https://www.rfc-editor.org/rfc/rfc5869.html
[s-cbor]: https://www.rfc-editor.org/rfc/rfc8949.html
[s-argon2]: https://www.rfc-editor.org/rfc/rfc9106.html
[s-ocra]: https://www.rfc-editor.org/rfc/rfc6287.html
[s-hpke-bis]: https://datatracker.ietf.org/doc/draft-ietf-hpke-hpke/
[s-rfc9955]: https://www.rfc-editor.org/rfc/rfc9955.txt
[s-rfc10073]: https://www.rfc-editor.org/rfc/rfc10073.txt
[s-ir8547]: https://csrc.nist.gov/pubs/ir/8547/final
[s-cnsa]: https://www.ietf.org/archive/id/draft-jenkins-cnsa2-pkix-profile-07.txt
[s-bsi]: https://www.bsi.bund.de/SharedDocs/Downloads/EN/BSI/Publications/TechGuidelines/TG02102/BSI-TR-02102-1.pdf?__blob=publicationFile&v=10
[s-sp80063b]: https://pages.nist.gov/800-63-4/sp800-63b.html
[s-fips204-errata]: https://csrc.nist.gov/files/pubs/fips/204/final/docs/fips-204-potential-updates.xlsx
[s-apple-onetime]: https://developer.apple.com/documentation/cryptokit/mlkem768/onetimeprivatekey.md
[s-apple-xwing-onetime]: https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519/onetimeprivatekey.md
[s-aljazeera-sms]: https://www.aljazeera.com/news/2026/1/17/iran-restores-sms-as-phased-rollback-of-internet-blackout-begins
[s-libcrux-repo]: https://github.com/celabshq/libcrux
[s-rustsec-mldsa]: https://rustsec.org/packages/libcrux-ml-dsa.html
[s-rustsec-hpke]: https://rustsec.org/packages/hpke-rs.html
[s-xchacha]: https://doc.libsodium.org/secret-key_cryptography/aead/chacha20-poly1305/xchacha20-poly1305_construction
[s-signal-pqxdh]: https://signal.org/docs/specifications/pqxdh/
[s-signal-ratchet]: https://signal.org/docs/specifications/doubleratchet/
[s-apple-quantum]: https://developer.apple.com/documentation/cryptokit/enhancing-your-app-s-privacy-and-security-with-quantum-secure-workflows.md
[s-libcrux]: https://docs.rs/crate/libcrux/latest
[s-aws-lc]: https://docs.rs/aws-lc-rs/latest/aws_lc_rs/
[s-clay]: https://www.claymath.org/millennium/p-vs-np/
[s-barak-otp]: https://www.boazbarak.org/cs127spring16/chap01-introduction
[s-barak-computational]: https://www.boazbarak.org/cs127spring16/chap02-computational-security
[s-wegman]: https://research.ibm.com/publications/new-hash-functions-and-their-use-in-authentication-and-set-equality
