<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: review of the technologies and the premise

- **Date:** 30 November 2026
- **Specification under review:** version 0.2, commit `182a6a3` ([ARCHITECTURE.md](../ARCHITECTURE.md), [CRYPTOGRAPHY.md](../CRYPTOGRAPHY.md))
- **Status:** research notes. This document does not change the specification.

## Scope and method

This review compares the statements of the specification with current primary sources: standards bodies, platform documentation, project repositories, and reports of the organizations that own the data. It has six parts. Each part has a summary, a table of findings, the details, and the list of sources.

Each finding has one verdict:

| Verdict | Meaning | Count |
| --- | --- | ---: |
| Confirmed | The source agrees with the specification | 103 |
| New information | The source adds a fact that the specification does not have | 71 |
| Not verifiable | The source was not reachable, or it does not state the fact | 23 |
| Outdated | The statement was correct, but the source has changed | 2 |
| Challenged | Evidence disagrees with a design assumption | 2 |
| Incorrect | The statement is wrong | 1 |

The six parts were researched separately, each with about 50 to 100 web requests. After that, eleven high-impact findings were fetched again from their sources ([Spot-check](#spot-check-of-key-findings)).

## Main results

1. **The core cryptographic facts are correct.** The standards, the sizes, the `Encaps` output order, the Argon2id parameters, the forward secrecy limit, and the draft revisions agree with their sources (part 1).
2. **The capsule profile has no single governing document.** The X-Wing draft and the PQ HPKE draft define a different `DeriveKeyPair` for the same KEM identifier. The libraries and CryptoKit cite older revisions. A successor of RFC 9180 is in the RFC Editor queue (parts 1 and 4).
3. **The two-signature composition is weaker than a composite scheme.** It gives weak non-separability only. The specification does not prohibit the use of a component key alone, and it does not select hedged ML-DSA signing (part 1).
4. **Most platform statements are confirmed,** for iOS and for Android. Android Protected Confirmation is not deprecated (parts 2 and 3).
5. **The Bluetooth LE background scenario has a platform limit.** A backgrounded iOS peripheral is discoverable only by an iOS device that scans for its service (part 2).
6. **App Attest without a server has documented limits.** Key attestation needs the Apple service, and an attested key does not survive a reinstall or a restore (part 2).
7. **The Rust library candidates had security advisories in 2026.** `hpke-rs` had a nonce reuse advisory, and `libcrux-ml-dsa` had four advisories. The RustCrypto post-quantum crates are not audited. No CBOR crate meets the "limits first" invariant without added code (part 4).
8. **The reason for "no backend" is confirmed, and one premise is too strong.** Shutdowns with a list of approved services are documented. But SMS and voice are not always available, so the channel between two devices that are near each other is the only channel that does not depend on a network operator (part 5).
9. **Distribution is an open risk.** Apple removed 1,213 apps at the request of the Russian regulator in 2025, and Android developer verification limits the distribution of an APK outside Google Play (parts 3 and 5).
10. **No equivalent product was found.** Contact verification is solved prior art. A signed answer to a typed question between two private persons was not found. The strongest objections to the idea are about usability and availability, not about cryptography (part 6).

## Proposed changes to the specification

These are proposals. Each one names the part of this review that has the evidence.

| # | Section | Finding | Proposed change | Part |
| --- | --- | --- | --- | --- |
| 1 | ARCHITECTURE §22.5 | The Hacker News link is the discussion of the Cloudflare page, not of the article | Use item 50687538 for the article. Label item 50693569 as the Cloudflare discussion | 6 |
| 2 | CRYPTOGRAPHY §3.1, §3.2, §8 | Two documents define KEM `0x647a` with a different `DeriveKeyPair` | Name one governing document for key derivation and for the test vectors. Record the revision that each library implements | 1, 4 |
| 3 | CRYPTOGRAPHY §3.1 | `draft-ietf-hpke-hpke-06` obsoletes RFC 9180 when it is published | Add the successor document and state that the Base mode is unchanged | 1 |
| 4 | CRYPTOGRAPHY §8.3 | The HPKE `info` is longer than the 64 bytes that an implementation must support | Make `info` at most 64 bytes, for example the SHA-512 hash of the current structure | 1 |
| 5 | CRYPTOGRAPHY §7.1, §6 | The composition gives weak non-separability; RFC 10073 has no ML-DSA-87 + P-256 pairing | State the limit. Prohibit the use of a component key alone or in a different protocol. Give the reason for P-256 (Secure Enclave support) | 1 |
| 6 | CRYPTOGRAPHY §3.4 | The signing mode is not stated; FIPS 204 and BSI prefer hedged signing | Select hedged signing, and verify it for each native provider | 1, 2 |
| 7 | CRYPTOGRAPHY §5.1 | The rule list does not state the map key order | Add the bytewise lexicographic order of the encoded keys | 1 |
| 8 | CRYPTOGRAPHY §2, §3 | NIST IR 8547 disallows ECDSA after 2035; CNSA 2.0 selects ML-KEM-1024 | Record the two timelines and the fact that `Pact-Seal-1` does not meet CNSA 2.0 | 1 |
| 9 | CRYPTOGRAPHY §14.2 | libcrux moved to a new owner; libcrux and `hpke-rs` had advisories in 2026 | Update the candidate table and add "open advisories" to the selection record | 4 |
| 10 | CRYPTOGRAPHY §5.1, AGENTS invariant 9 | No CBOR crate enforces limits and deterministic decoding together | Plan a strict decoder of its own in `pact-codec`, with fuzzing | 4 |
| 11 | CRYPTOGRAPHY §11.5 | `MLKEM768.OneTimePrivateKey` starts with iOS 27; an X-Wing one-time type exists | Correct the availability and add the X-Wing type | 2 |
| 12 | CRYPTOGRAPHY §13.1, §13.3 | SMS was blocked in a shutdown; NIST gives numbers for short codes | Remove "always available". Add an attempt limit of at most 100 and a validity of at most 10 minutes | 5 |
| 13 | ARCHITECTURE §8.4, §17.4 | A backgrounded iOS peripheral is not discoverable by Android | Define the roles: the iOS device is the central, or the two applications are in the foreground | 2 |
| 14 | ARCHITECTURE §8.3 | iOS 27 deprecates `canOpenURL:` and recommends universal links | Keep the URL scheme and the file type, and record the platform direction as a risk | 2 |
| 15 | ARCHITECTURE §8.3, §19 | Multipart UR is prior art for QR frames; a 7,000-byte capsule needs 3 symbols at version 40-L | Evaluate Multipart UR for the QR image and the animated QR | 5 |
| 16 | ARCHITECTURE §11.9, §19 | An OpenPGP key revocation signature covers the key only, not a chain state | Use this model for the self-revocation event | 5 |
| 17 | ARCHITECTURE §13.5 | `arm64e.x1` needs A20 Pro or later; Rust has no such target | Record that the Rust library cannot enable the slice today | 2, 4 |
| 18 | ARCHITECTURE §13.7, §19 | Key attestation needs the Apple service; the key does not survive a reinstall or a restore | Close the open check with these facts, and add the missing validation fields | 2 |
| 19 | ARCHITECTURE §14.5 | Two attestation roots since 2026-02-01; short-lived certificates under Remote Key Provisioning | Add the two roots and the validity check to the stored-evidence rule | 3 |
| 20 | ARCHITECTURE §14.8, §14.11 | `cross-platform-transfer` starts with API 36.1; NDK r28 aligns to 16 KB; Google Play blocks non-compliant updates from 2027-02-01 | Add the versions and the date | 3 |
| 21 | ARCHITECTURE §14.11, §3.2 | Developer verification limits an APK outside Google Play; store removal is a measured risk | Add a distribution section with the paths for each platform and their limits | 3, 5 |
| 22 | ARCHITECTURE §15.3 | UniFFI 0.33.0 has an experimental JNI generator for Kotlin | Update the sentence about JNA | 4 |
| 23 | ARCHITECTURE §16.2, §3.2 | Under a list of approved services, the carriers that work have no end-to-end encryption and are aligned with the state | State the risk for a user who sends a recognizable capsule through such a carrier | 5 |
| 24 | ARCHITECTURE §16.3 | CloudKit subscriptions give push without a developer server, for Apple devices only | Record the option and the decision about it | 2 |
| 25 | ARCHITECTURE §3.2, §11.1, §11.7, §16.7 | No duress signal; approver habituation, deception of guardians, and QR phishing of device linking are not named | Add these cases to the threat model and to the UX requirements | 6 |
| 26 | README, ARCHITECTURE §1 | The objections to the idea are about usability and availability | State the cases where Pact adds value over "hang up and call back" | 6 |
| 27 | ARCHITECTURE §17 | Apple requires documentation for proprietary encryption | Add export compliance as a release condition | 2 |

## Spot-check of key findings

Eleven findings were fetched again from their sources after the six parts were complete.

| Finding | Result |
| --- | --- |
| Hacker News item 50693569 is the Cloudflare discussion; item 50687538 is the article | Confirmed on the two pages |
| `draft-ietf-hpke-hpke-06` is in the RFC Editor queue and obsoletes RFC 9180 | Confirmed on the Datatracker. Correction: the document does not specify the Auth and AuthPSK modes and states that it does not deprecate them. The text of part 1 uses this wording |
| RFC 10073 exists; no ML-DSA-87 + P-256 pairing | The title and the date (November 2026) are confirmed. The pairing list was read through a summary, not verbatim |
| `hpke-rs` nonce reuse advisory | Confirmed: RUSTSEC-2026-0071, 2026-03-24, critical |
| `libcrux-ml-dsa` has four advisories | Confirmed: RUSTSEC-2026-0076, -0077, -0125, -0126 |
| UniFFI 0.33.0 and its JNI generator | Confirmed. Version 0.33.0 is on crates.io (published 2026-11-25), and the changelog at the tag `v0.33.0` lists the generator under that version |
| NIST IR 8547 and ECDSA | Confirmed in the final document (2026-10-27): ECDSA with at least 112 bits of classical security strength is deprecated after 2030 and disallowed after 2035 |
| Device-linking QR phishing, habituation study, audit of messengers in Iran | Confirmed on the three source pages. These three findings were search summaries in parts 5 and 6 |
| `attestKey` needs the Apple service | Confirmed: the method returns `serverUnavailable` when it cannot reach the App Attest service |
| Android Protected Confirmation is not deprecated | Not fetched again. The finding stays as reported in part 3 |

## Limits of this review

- Twenty-three findings are "Not verifiable". Each part lists them in its summary.
- Some sources returned an error or a verification page: the NSA CNSA 2.0 FAQ, the FTC page, Cloudflare Radar, EUR-Lex, and the Apple developer forums. Statements from these sources come from other documents or from search summaries, and the parts mark each such statement.
- The state of blocking in a country changes fast. The statements in part 5 are valid for the publication dates of their sources, not for the date of this review.
- No code was run. Byte compatibility between X-Wing revisions is a comparison of the published test vectors, not of all fields.
- This review does not replace the independent cryptographic analysis that the specification requires ([ARCHITECTURE.md §17.7](../ARCHITECTURE.md#177-external-review)).

## Contents

1. [Cryptographic standards and drafts](#1-cryptographic-standards-and-drafts)
2. [Apple platform](#2-apple-platform)
3. [Android platform](#3-android-platform)
4. [Rust core, libraries, and tooling](#4-rust-core-libraries-and-tooling)
5. [Carriers, serverless operation, and censorship context](#5-carriers-serverless-operation-and-censorship-context)
6. [Product premise, trust model, and prior art](#6-product-premise-trust-model-and-prior-art)

## 1. Cryptographic standards and drafts

All sources were fetched on 2026-11-30. "The specification" is `docs/CRYPTOGRAPHY.md`. Section numbers with `§` and no document name refer to that file.

### 1.1. Summary

- **Confirmed.** FIPS 203, FIPS 204, and FIPS 205 are final (2024-08-13). All sizes in §3.5 are correct. `ML-KEM.Encaps` returns `(K, c)`. The Argon2id parameters in §10.2 are exactly the SECOND RECOMMENDED option of RFC 9106. The HPKE forward secrecy limit in §11.1 is correct. The Signal document names in §11.3 are correct.
- **Confirmed.** `draft-connolly-cfrg-xwing-kem-11` (2026-09-23) and `draft-ietf-hpke-pq-05` (2026-07-06) are the latest revisions. The two documents are still Internet-Drafts. X-Wing is in the Independent Submission stream. It is not a CFRG document and not an RFC.
- **New, important.** `draft-ietf-hpke-hpke-06` (2026-10-29) is in the RFC Editor queue. It obsoletes RFC 9180 and does not specify the Auth and AuthPSK modes (it reserves their mode values and states that it does not deprecate them). The statement "HPKE is defined by RFC 9180" in §3.1 is true today, but it will be outdated when that RFC is published.
- **New, important.** The X-Wing draft and `draft-ietf-hpke-pq-05` define a different HPKE `DeriveKeyPair` for the same KEM identifier `0x647a`. `draft-ietf-hpke-pq-05` also renames the KEM to `MLKEM768-X25519`. The rule "exact conformance to the selected draft" in §3.2 needs one governing document.
- **New, important.** The HPKE `info` of §8.3 is longer than 64 bytes. RFC 9180 §7.2.1 gives 64 bytes as the RECOMMENDED limit. The new HPKE document requires support for 64 bytes and only recommends support for more.
- **New.** Composite ML-DSA is now RFC 10073 (November 2026). It has no ML-DSA-87 + P-256 pairing. It binds the two signatures with a prefix, a label, and a non-empty ML-DSA context, and it forbids reuse of component keys. The Pact AND-composition has weak non-separability only. The specification does not state this limit, a key reuse prohibition, or the hedged signing mode.
- **New.** FIPS 203 and FIPS 204 have "potential updates" (errata) lists. FIPS 203 has two editorial items. FIPS 204 has several items; one changes the minimum loop limit of internal signing from 814 to 821.
- **New.** NIST IR 8547 is final (October 2026): ECDSA is deprecated after 2030 and disallowed after 2035 under NIST guidelines. CNSA 2.0 selects ML-KEM-1024 and ML-DSA-87. X-Wing contains ML-KEM-768, so `Pact-Seal-1` does not agree with CNSA 2.0. BSI recommends the hedged variant of ML-DSA and hybrid signatures with dedicated keys.
- **New.** `draft-ietf-cbor-cde-13` expired and the working group parked it. `draft-irtf-cfrg-xchacha-03` expired in 2020. AEGIS is RFC 10032 (September 2026). NIST proposes a wide GCM (wGCM) with a 192-bit IV, but no draft text exists.
- **Not verifiable.** The NSA CNSA 2.0 FAQ PDF returned HTTP 403. The CNSA 2.0 facts come from an NSA-authored Internet-Draft. No draft page of FIPS 206 (FN-DSA) or of the HQC standard was found.

### 1.2. Findings

| # | Claim in the specification (file §) | Verdict | Evidence | Proposed action |
| --- | --- | --- | --- | --- |
| 1 | ML-KEM, ML-DSA, SLH-DSA are standardized in FIPS 203, 204, 205 (§2.1, §3.1) | Confirmed | The three pages show "Date Published: August 13, 2024" and no withdrawal. [FIPS 203][fips203], [FIPS 204][fips204], [FIPS 205][fips205] | None. |
| 2 | A release pins the applied errata (§17) | New information | FIPS 203 has a planning note of 2025-11-17: an issue "will be corrected in a future update/revision". The [errata file][fips203-errata] has two items: a sentence about the zeta value for i = 0 in Appendix A, and a wrong comment in Algorithm 15, line 7 ("polynomial v" becomes "polynomial w"). The file says that potential corrections "DO NOT introduce new technical requirements". | Record in §17 that the FIPS 203 errata are editorial as of 2025-11-17. |
| 3 | The same (§17), for FIPS 204 | New information | FIPS 204 has a planning note of 2026-07-31. The [errata file][fips204-errata] (last updated 7/31/2026) has 12 items. Technical items: the order `mu \|\| w1` in Sec. 3.3, the rewrite of Appendix A (Montgomery reduction), the bound in Algorithm 40, and Table 3: the minimum limit of loop iterations for internal signing becomes 821 (was 814). | Record the errata date in §17. Add to §14 or §15: a provider that limits the signing loop uses the corrected limit. |
| 4 | KEM requirements are in NIST SP 800-227 (§3.3) | Confirmed | SP 800-227 is final, "Date Published: September 2025". Section 4.6 covers multi-algorithm KEMs and names X-Wing as an example of a PQ/T hybrid. [SP 800-227][sp800227], [PDF][sp800227-pdf] | None. |
| 5 | No claim. Transition timeline for classical signatures (§2, §3.6) | New information | NIST IR 8547 is final (October 2026). ECDSA is "Deprecated after 2030" and "Disallowed after 2035". NIST accommodates dual signatures "provided that at least one component digital signature algorithm is NIST-approved". NIST recommends ML-KEM-768 as the default parameter set. [IR 8547][ir8547], [PDF][ir8547-pdf] | Add IR 8547 to §17. State in §3.6 that the P-256 component has a planned end date in NIST guidelines. |
| 6 | SLH-DSA is the other signature family (§3.7) | New information | IR 8547 says that NIST "is developing a FIPS" derived from FALCON and that "A FIPS that specifies HQC-KEM is under development". [IR 8547 PDF][ir8547-pdf]. The URLs `csrc.nist.gov/pubs/fips/206/ipd` and `/fips/207/ipd` returned HTTP 404. | None for version 1. §3.7 can name FN-DSA and HQC as not yet standardized. |
| 7 | Sizes: ML-KEM-768 1184 / 1088; X-Wing 1216 / 1120 / 32; ML-DSA-87 2592 / 4627 (§3.5) | Confirmed | FIPS 203 Table 3: ML-KEM-768 encapsulation key 1184, ciphertext 1088. FIPS 204 Table 2: ML-DSA-87 public key 2592, signature 4627. X-Wing draft-11 §5.1: 1216, 1120, 32. [FIPS 203 PDF][fips203-pdf], [FIPS 204 PDF][fips204-pdf], [X-Wing-11][xwing11] | None. |
| 8 | `Encaps` returns the shared secret first (§3.3) | Confirmed | FIPS 203 Algorithm 20 ends with `return (K, c)`. [FIPS 203 PDF][fips203-pdf] | None. |
| 9 | X-Wing is described by `draft-connolly-cfrg-xwing-kem-11`; it is an Internet-Draft (§3.1) | Confirmed | Revision 11 of 2026-09-23 is the latest. It expires on 2027-03-27. Stream: ISE, state "Submission Received". IESG state: "I-D Exists". It is not a CFRG document. [Datatracker][xwing-dt] | Add one sentence to §3.1: the draft is an individual draft in the Independent Submission stream. |
| 10 | The combiner is SHA3-256 with the draft label; key generation uses SHAKE256 (§3.2, §3.3) | Confirmed | Draft-11 §5.3: `SHA3-256(ss_M \|\| ss_X \|\| ct_X \|\| pk_X \|\| XWingLabel)`, label hex `5c2e2f2f5e5c`. Key expansion: `SHAKE256(sk, 96*8)`. The change log shows no change of combiner, label, or sizes after revision 05. Revision 10 to 11 changes only an affiliation and one line break. [X-Wing-11][xwing11], [X-Wing-10][xwing10] | None. |
| 11 | No claim. HPKE KEM identifier of X-Wing | New information | IANA lists `0x647A`, "X-Wing", Nsecret 32, Nenc 1120, Npk 1216, Nsk 32, Auth "no", reference `draft-connolly-cfrg-xwing-kem-06` (registry updated 2026-11-10). `draft-ietf-hpke-pq-05` §8.2 asks IANA to replace this entry with the name `MLKEM768-X25519`. [IANA][iana-kem], [hpke-pq-05][hpkepq05] | Record the identifier `0x647a` and the two names in §3.2 or §8. |
| 12 | PQ algorithms for HPKE are described by `draft-ietf-hpke-pq-05` (§3.1) | Confirmed | Revision 05 of 2026-07-06 is the latest. State: WG Document of the HPKE working group, Standards Track, expires 2027-01-07. [Datatracker][hpkepq-dt] | None. |
| 13 | "Exact conformance to the selected draft" (§3.2) | New information | Two drafts define the same KEM. X-Wing draft-11 §5.6: `DeriveKeyPair(ikm)` uses `sk = SHAKE256(ikm, 32*8)`. hpke-pq-05 §4: `seed = SHAKE256.LabeledDerive(ikm, "DeriveKeyPair", "", 32)`. hpke-pq-05 takes the KEM from `draft-irtf-cfrg-concrete-hybrid-kems` (it cites -03; the latest is -04 of 2026-07-06), which says that `MLKEM768-X25519` "is identical to the X-Wing construction". Encapsulation, decapsulation, and the wire sizes agree. [X-Wing-11][xwing11], [hpke-pq-05][hpkepq05], [concrete-hybrid-kems-04][chk04] | Decide which document governs `DeriveKeyPair` and the HPKE test vectors, or prohibit `DeriveKeyPair` in Pact. State the decision in §3.2 and §15. |
| 14 | "HPKE is defined by the published RFC 9180" (§3.1, §8) | New information | True today. `draft-ietf-hpke-hpke-06` (2026-10-29, Standards Track) is in the RFC Editor queue and says "This document obsoletes RFC 9180". Appendix A: "Removed the Auth and AuthPSK modes", "Added a framework for single-stage KDFs", new rules for exported secrets. It states backward compatibility for the shared functions. The IANA registry already refers to `RFC-ietf-hpke-hpke-06`. [Datatracker][hpkebis-dt], [text][hpke06] | Add the successor to §3.1 and §17. Base mode, HKDF-SHA-256, and AES-256-GCM do not change. Update the citation when the RFC number exists. |
| 15 | `info = C(["Pact/HPKE/1", profile, recipient_bundle_hash, version])` (§8.3) | New information | `recipient_bundle_hash` is 64 bytes, so `info` is longer than 64 bytes. RFC 9180 §7.2.1: "The RECOMMENDED limit for these values is 64 bytes." hpke-hpke-06 requires implementations to support `info` of at least 64 bytes and recommends support for at least 16384 bytes. [RFC 9180][rfc9180], [hpke-hpke-06][hpke06] | Verify that each selected provider accepts the full `info`. If one does not, hash `info` to a fixed length in the profile. Add a test vector. |
| 16 | X-Wing does not give AuthEncap/AuthDecap; Pact uses HPKE Base (§8.1) | Confirmed | X-Wing draft-11 §5.6: "X-Wing is not an authenticated KEM: it does not support AuthEncap() and AuthDecap()". hpke-pq-05 §7.2: its KEMs "do not support AuthEncap/AuthDecap". [X-Wing-11][xwing11], [hpke-pq-05][hpkepq05] | None. |
| 17 | Pure ML-DSA; empty context; HashML-DSA is a different scheme (§3.4, §7.1) | Confirmed | FIPS 204 §5.2: "By default, the context is the empty string"; the context is "a byte string of 255 or fewer bytes". HashML-DSA is "a closely related but domain-separated signature scheme". [FIPS 204 PDF][fips204-pdf] | None for correctness. See row 19 for the context decision. |
| 18 | No claim. Hedged or deterministic ML-DSA signing (§3.4, §7) | New information | FIPS 204 §3.4: the default is the "hedged" variant. The deterministic variant "should not be used on platforms where side-channel attacks are a concern". BSI TR-02102-1 recommends ML-DSA-65 and ML-DSA-87 "in the hedged-variant" and prefers the pure version. [FIPS 204 PDF][fips204-pdf], [BSI TR-02102-1][bsi] | State in §3.4 that `Pact-Sign-1` uses hedged signing. Vectors for signing then check verification only, or use a test-only fixed `rnd`. |
| 19 | Two independent signatures over one domain-separated object; the verifier requires both (§7.1) | New information | RFC 9955 defines weak non-separability (WNS), strong non-separability (SNS), and stripping attacks. RFC 10073 signs `M' = Prefix \|\| Label \|\| len(ctx) \|\| ctx \|\| PH(M)` and gives the Label to ML-DSA as its context. It states WNS for the two components and a limited SNS for ML-DSA only, and it says that composite ML-DSA is not SUF-CMA. BSI and ANSSI call the concatenation with an all-valid rule "natural and robust". [RFC 9955][rfc9955], [RFC 10073][rfc10073], [BSI][bsi], [ANSSI][anssi] | State the achieved property in §7.1 with the RFC 9955 terms: EUF-CMA if one component holds; WNS through the signed `signature_profile_id` and `signing_bundle_hash`; no SNS; no SUF-CMA. Decide if the ML-DSA context becomes non-empty (details in §1.3.6). |
| 20 | ECDSA P-256 with ML-DSA-87 (§3.2) | New information | RFC 10073 pairs ML-DSA-87 only with ECDSA P-384, ECDSA P-521, brainpoolP384r1, Ed448, RSA-3072-PSS, and RSA-4096-PSS. P-256 is paired with ML-DSA-44 and ML-DSA-65. CNSA 2.0 selects ML-DSA-87 and ML-KEM-1024. [RFC 10073][rfc10073], [CNSA 2.0 PKIX profile][cnsa-pkix] | Keep §2.2 (it already rejects a "256 bits" slogan). Add: the pairing is a Pact construction and matches no RFC 10073 identifier; `Pact-Seal-1` (ML-KEM-768) does not meet CNSA 2.0. |
| 21 | The two parts of a composite bundle are pinned together (§6); proofs of possession use the two signatures (§4.5) | New information | RFC 10073 §9.3: "key reuse MUST be avoided" between composite and single-algorithm use. BSI: generate key material for hybrid signatures "specifically for this purpose" and do not use it "for non-hybrid signatures as well". [RFC 10073][rfc10073], [BSI][bsi] | Add a MUST to §6 or §7: a component key of a composite bundle signs only `ToBeSigned` of `Pact-Sign-1`, never a single-algorithm message. Check that platform attestation flows obey this rule. |
| 22 | CBOR with the Core Deterministic Encoding Requirements of RFC 8949 §4.2.1; not the length-first variant (§5.1) | Confirmed | RFC 8949 §4.2.1 requires preferred serialization, no indefinite-length items, and map keys "sorted in the bytewise lexicographic order of their deterministic encodings". §4.2.3 is "Length-First Map Key Ordering". [RFC 8949][rfc8949] | The rule list in §5.1 does not name the key order. Add one bullet for it. With integer keys the order is: non-negative keys ascending, then negative keys. |
| 23 | No claim. Newer deterministic CBOR work (§5.1) | New information | `draft-ietf-cbor-cde-13` (2025-10-14) expired on 2026-04-17; WG state "Parked WG Document". It says that it makes no technical change to RFC 8949. `draft-mcnally-deterministic-cbor-18` (2026-08-10) is an active individual draft. dCBOR adds: text strings MUST be in NFC, numeric reduction of floats, and only `false`, `true`, `null` as simple values. [CDE][cde-dt], [dCBOR-18][dcbor18] | The Pact rules agree with §4.2.1 and are stricter (no floats, no tags). Add an explicit rule for simple values and name the Unicode normalization form in §5.2. Do not cite CDE as a standard. |
| 24 | XChaCha20-Poly1305 with a 192-bit nonce; no claim of an RFC or FIPS status (§3.2, §9.2) | Confirmed | `draft-irtf-cfrg-xchacha-03` (2020-01-10) defines a 192-bit nonce through HChaCha20. The draft expired on 2020-07-13 and is not an RFC. The libsodium page says "192-bit" nonces permit random nonces. [Datatracker][xchacha-dt], [libsodium][libsodium-xchacha] | Add to §3.2 that the only IETF text is an expired CFRG draft. |
| 25 | No claim. Other large-nonce AEADs (§9.2) | New information | AEGIS is RFC 10032 (IRTF, Informational, September 2026); AEGIS-256 has a 256-bit nonce. AES-GCM-SIV (RFC 8452) has a 96-bit nonce. XAES-256-GCM (C2SP v1.0.1, 2026-05-22) has a 192-bit nonce and is built from SP 800-108r1 and AES-256-GCM; C2SP is not a standards body. NIST proposes wGCM with a 192-bit default IV; "there is no actual draft document available". [RFC 10032][rfc10032], [RFC 8452][rfc8452], [XAES-256-GCM][xaes], [SP 800-38D Rev. 1 pre-draft][gcm-2prd] | No change is necessary. §9.2 can list the alternatives and the reason for the selection. |
| 26 | Second recommended option of RFC 9106: 64 MiB, three passes, four lanes, 128-bit salt, 256-bit output (§10.2) | Confirmed | RFC 9106 §4: "Argon2id with t=3 iterations, p=4 lanes, m=2^(16) (64 MiB of RAM), 128-bit salt, and 256-bit tag size. This is the SECOND RECOMMENDED option." [RFC 9106][rfc9106] | None. The OWASP minimum configurations are lower (for example m = 19 MiB, t = 2, p = 1). [OWASP][owasp] |
| 27 | P-256 signature as `r \|\| s`; low-S is proposed (§7.2); classical signatures in FIPS 186-5 (§3.8) | Confirmed | FIPS 186-5 is final (2023-02-03). A text search of FIPS 186-5 finds no low-S rule, so low-S is a Pact rule, as §7.2 says. RFC 10073 §9.2.2 confirms that an ECDSA signature "can be trivially modified". [FIPS 186-5][fips1865], [RFC 10073][rfc10073] | None for low-S. |
| 28 | No claim. ECDSA nonce generation (§7) | New information | FIPS 186-5 §6.3.2 approves deterministic ECDSA and refers to RFC 6979 (Informational, 2013). A planning note of 2025-05-12 announces errata; they concern the octet string lengths in Appendix A.3.3 (deterministic ECDSA) and a reference in Appendix B.10. [FIPS 186-5][fips1865], [errata][fips1865-errata], [RFC 6979][rfc6979] | State in §7.2 that the provider generates the ECDSA per-message secret and that Pact does not require RFC 6979. Hardware providers do not offer a choice. |
| 29 | SHA-512 in FIPS 180-4; HKDF in RFC 5869; AES-GCM in SP 800-38D (§3.2, §3.8) | Confirmed | FIPS 180-4 (August 2015) is current; planning note 2023-03-07: NIST "has decided to revise FIPS 180-4". RFC 5869 defines `HKDF-Extract(salt, IKM)` and `HKDF-Expand(PRK, info, L)`. SP 800-38D (November 2007) is current; planning note 2024-03-06: NIST "has decided to revise this publication"; the second pre-draft call (2026-06-01) says that the revision "will remove support for authentication tags whose lengths are less than 96 bits". [FIPS 180-4][fips1804], [RFC 5869][rfc5869], [SP 800-38D][sp80038d], [pre-draft][gcm-2prd] | None. The 128-bit tag of §3.2 is not affected. |
| 30 | Signal specifications describe PQXDH, Double Ratchet, Sparse Post-Quantum Ratchet, and Triple Ratchet (§11.3) | Confirmed | PQXDH: Revision 3, 2023-05-24, last updated 2024-01-23. The Double Ratchet Algorithm: Revision 4, 2025-11-04; its Section 5 is "The Sparse Post-Quantum Ratchet" and its Section 6 is "The Triple Ratchet". A separate document, ML-KEM Braid (Revision 1, 2025-02-21, last updated 2025-09-26), defines the sparse continuous key agreement. [PQXDH][signal-pqxdh], [Double Ratchet][signal-dr], [ML-KEM Braid][signal-braid] | Add ML-KEM Braid to §11.3 and §17. Nothing in §11.3 is wrong. |
| 31 | OCRA is an example of a challenge-response code over transaction data (§13.1) | Confirmed | RFC 6287 (Informational) defines challenge-response and "Plain Signature" modes; the signature-challenge "is either the data to be signed or derived from" it. Truncation is 4 to 10 digits; HMAC-SHA-512 with 8 digits is a defined suite. IC4: challenges "SHOULD be 20-byte values and MUST be at least t-byte values". RFC 4226 gives the brute-force bound `Sec = sv/10^Digit` and recommends throttling. [RFC 6287][rfc6287], [RFC 4226][rfc4226] | Add to §13.3: the challenge is at least as long as the code (RFC 6287 IC4), and the attempt limit follows the RFC 4226 bound. |
| 32 | HPKE does not give forward secrecy against a later compromise of the recipient key (§11.1) | Confirmed | RFC 9180 §9.7.4: "HPKE ciphertexts are not forward secret with respect to recipient compromise in any mode." hpke-hpke-06 keeps this text. [RFC 9180][rfc9180], [hpke-hpke-06][hpke06] | None. |
| 33 | P versus NP is open; OTP perfect secrecy; Wegman–Carter (§2.3, §2.4, §12) | Confirmed | The Clay page shows "Unsolved". The two lecture pages of Boaz Barak exist and cover perfect secrecy and computational security. The IBM Research page lists "New hash functions and their use in authentication and set equality", Journal of Computer and System Sciences, 1981. [Clay][clay], [Barak ch. 1][barak1], [Barak ch. 2][barak2], [IBM][wegman] | None. |
| 34 | No claim. CNSA 2.0 parameter sets | Not verifiable | The NSA FAQ PDF on `media.defense.gov` returned HTTP 403 to the fetch. An NSA-authored draft states: "NSA has selected two: ML-DSA-87 [FIPS204] for signing and ML-KEM-1024 [FIPS203] for key establishment" and "HashML-DSA is not permitted." [CNSA 2.0 PKIX profile][cnsa-pkix] | Use the Internet-Draft as the citation until the FAQ is read directly. |

### 1.3. Details

#### 1.3.1. FIPS 203, 204, 205 and later NIST guidance

- FIPS 203, FIPS 204, and FIPS 205 were published on 2024-08-13. The CSRC pages show them as final. [FIPS 203][fips203], [FIPS 204][fips204], [FIPS 205][fips205].
- **FIPS 203 planning note (11/17/2025):** "We've identified an issue that will be corrected in a future update/revision of this publication." The [errata file][fips203-errata] has two rows:
  - Appendix A (identified 2025-03-31): the table of zeta values includes the value 1 for i = 0, which Algorithms 9 and 10 do not use. NIST will add one sentence.
  - Section 5.3, Algorithm 15, line 7 (identified 2025-10-17): the comment says "polynomial v"; it will say "polynomial w".
  - These are editorial. They do not change ML-KEM-768 outputs.
- **FIPS 204 planning note (07/31/2026):** "several minor issues that will be corrected in a future update/revision". The [errata file][fips204-errata] has 12 rows. The rows that an implementer must know:
  - Sec. 3.3: the commitment hash input is `mu || w1`, as in Algorithm 7 (the text had `w1 || mu`).
  - Algorithm 3 (verify), step 2 returns "false", not an error symbol.
  - Algorithm 40 `UseHint`: the upper bound of `r1` is one smaller.
  - Appendix A: the Montgomery reduction text will be rewritten to agree with the reference implementation.
  - Table 1 and Table 3 (identified 2026-07-31): the expected repetitions are 4.36, 5.14, and 3.91, and the minimum permitted limit of loop iterations for internal signing is 821 (was 814).
- FIPS 205 has no planning note.
- **SP 800-227** ("Recommendations for Key-Encapsulation Mechanisms") is final, September 2025. Section 4.6 defines composite KEMs and approved key combiners, and it names X-Wing as an example. This research did not check whether the X-Wing SHA3-256 combiner is an approved combiner of Section 4.6.2. [SP 800-227][sp800227], [PDF][sp800227-pdf].
- **IR 8547** ("Transition to Post-Quantum Cryptography Standards") is final, October 2026. The 2024 draft is withdrawn. [IR 8547][ir8547], [PDF][ir8547-pdf].
  - Table 2: ECDSA, EdDSA, and RSA signatures are "Deprecated after 2030" and "Disallowed after 2035".
  - Federal systems of highest sensitivity must adopt PQC for key establishment by 2030-12-31 and for digital signatures by 2031-12-31 (the report cites Executive Order 14412 and OMB M-26-15).
  - Section 3.2.2: a dual signature "requires all of the component signatures to be successfully verified". NIST guidelines accommodate it if at least one component is NIST-approved. "The security properties of hybrid signatures are complex and need to be carefully analyzed."
  - Section 4.1.2: "NIST recommends using ML-KEM-768 as the default parameter set".
  - ML-DSA-87 is security category 5. ML-KEM-768 is category 3.
- **FN-DSA and HQC.** IR 8547 says that a FIPS derived from FALCON is in development and that an HQC-KEM FIPS is "under development". No draft page was found. This has no effect on the selected profile.

#### 1.3.2. Sizes

| Object | Specification | Source value | Source |
| --- | ---: | ---: | --- |
| ML-KEM-768 encapsulation key | 1184 | 1184 | [FIPS 203 PDF][fips203-pdf], Table 3 |
| ML-KEM-768 ciphertext | 1088 | 1088 | FIPS 203, Table 3 |
| X-Wing encapsulation key | 1216 | 1216 | [X-Wing-11][xwing11] §5.1; [IANA][iana-kem] Npk |
| X-Wing ciphertext | 1120 | 1120 | X-Wing-11 §5.1; IANA Nenc |
| X-Wing shared secret | 32 | 32 | X-Wing-11 §5.1; IANA Nsecret |
| ML-DSA-87 public key | 2592 | 2592 | [FIPS 204 PDF][fips204-pdf], Table 2 |
| ML-DSA-87 signature | 4627 | 4627 | FIPS 204, Table 2 |

The X-Wing decapsulation key is a 32-byte seed (X-Wing-11 §5.1). The ML-DSA-87 private key is 4896 bytes (FIPS 204, Table 2). The sum 4627 + 64 = 4691 is correct.

#### 1.3.3. X-Wing

- Latest revision: `draft-connolly-cfrg-xwing-kem-11`, 2026-09-23, expires 2027-03-27, intended status Informational. [Datatracker][xwing-dt], [text][xwing11].
- Revision dates: -07 2025-05-03, -08 2025-07-07, -09 2025-09-01, -10 2026-03-02, -11 2026-09-23.
- Status: stream ISE (Independent Submission), ISE state "Submission Received", IESG state "I-D Exists". The header of the text says "Crypto Forum", but the datatracker shows no research group. It is not an RFC.
- Combiner (unchanged): `SHA3-256(ss_M || ss_X || ct_X || pk_X || XWingLabel)`, where `XWingLabel` is the 6 bytes `5c2e2f2f5e5c`.
- Key expansion: `SHAKE256(sk, 96*8)` from a 32-byte seed.
- Change log of the draft:
  - since -04: the label moved to the end of the hash input; SHAKE-256 replaced SHAKE-128 for the seed expansion; the HPKE code point was added. These changes changed outputs.
  - since -05: the HPKE and TLS code point requests changed to `25519 + 203 = 0x647a`.
  - since -06: an ASN.1 module; the SHAKE-256 length is written in bits; a PEM header correction.
  - since -07: text about randomized and derandomized functions; implementation list.
  - -10 to -11 (compared directly): one author affiliation and one line break. No technical change.
- HPKE KEM identifier: `0x647a`. IANA registered it with a reference to revision -06 (the [registry][iana-kem] was last updated on 2026-11-10). `Auth: no`.
- The draft states its target: "We aim for '128 bits' security (NIST PQC level 1)". This agrees with the caution in §2.2.
- The draft says that X-Wing "does not support AuthEncap() and AuthDecap()".

#### 1.3.4. PQ HPKE and HPKE

- `draft-ietf-hpke-pq-05`, 2026-07-06, expires 2027-01-07, Standards Track, WG Document of the HPKE working group. [Datatracker][hpkepq-dt], [text][hpkepq05]. Revision dates: -02 2025-11-04, -03 2025-11-06, -04 2026-03-02, -05 2026-07-06.
- It defines the KEMs ML-KEM-512/768/1024 (`0x0040`–`0x0042`), `MLKEM768-P256` (`0x0050`), `MLKEM1024-P384` (`0x0051`), and `MLKEM768-X25519` (`0x647a`), and the one-stage KDFs SHAKE128, SHAKE256, TurboSHAKE128, and TurboSHAKE256.
- It asks IANA "to replace the entry for the value 0x647a" with the name `MLKEM768-X25519`. The sizes do not change.
- The hybrid KEMs come from `draft-irtf-cfrg-concrete-hybrid-kems` (latest -04, 2026-07-06; hpke-pq-05 cites -03) and `draft-irtf-cfrg-hybrid-kems-12` (2026-07-06). The concrete draft says that `MLKEM768-X25519` "is identical to the X-Wing construction" and lists the same label. [concrete-hybrid-kems][chk-dt], [text][chk04], [hybrid-kems][hk-dt].
- **Difference:** the HPKE `DeriveKeyPair` function.
  - X-Wing-11 §5.6: `sk = SHAKE256(ikm, 32*8)`.
  - hpke-pq-05 §4: `seed = SHAKE256.LabeledDerive(ikm, "DeriveKeyPair", "", 32)`.
  - The two functions give different key pairs for the same `ikm`. A profile that never calls `DeriveKeyPair` is not affected. Test vectors that start from `ikm` are affected.
- The specification selects HKDF-SHA-256 (§3.2). This stays a valid two-stage KDF. hpke-pq-05 adds SHA-3 KDFs but does not require them.
- **HPKE itself.** RFC 9180 (IRTF, Informational, 2022) is the published document today. [RFC 9180][rfc9180].
- `draft-ietf-hpke-hpke-06`, 2026-10-29, Standards Track, IESG state "RFC Ed Queue". Header: "Obsoletes: 9180 (if approved)". [Datatracker][hpkebis-dt], [text][hpke06].
  - Appendix A lists the changes: errata of RFC 9180 are applied; a framework for single-stage KDFs; "Removed the Auth and AuthPSK modes"; more text on replay and exported secrets; a requirement not to derive AEAD (key, nonce) pairs from exported secrets without fresh input; new guidance on `info` lengths.
  - The mode values `0x02` and `0x03` stay reserved. The document "does not deprecate those modes".
  - It is "intended to be backwards-compatible with RFC 9180" for the functions that the two documents specify.
- **`info` length.** RFC 9180 §7.2.1: "The RECOMMENDED limit for these values is 64 bytes." hpke-hpke-06 requires support for `info` values of at least 64 bytes and recommends support for at least 16384 bytes. The `info` of §8.3 contains a 64-byte hash, a label, and two more fields, so it is longer than 64 bytes. A provider that follows only the old recommendation can reject it.

#### 1.3.5. ML-DSA and ML-KEM details

- FIPS 204 Algorithm 2 is `ML-DSA.Sign(sk, M, ctx)`. The context is at most 255 bytes. "By default, the context is the empty string." [FIPS 204 PDF][fips204-pdf].
- HashML-DSA (Algorithms 4 and 5) is domain-separated from pure ML-DSA. A HashML-DSA signature does not verify as a pure signature. The prohibition of a silent switch in §3.4 is correct.
- Hedged signing is the default: `rnd` is 32 fresh random bytes. The deterministic variant sets `rnd` to 32 zero bytes. FIPS 204 §3.4 says that the deterministic variant "should not be used on platforms where side-channel attacks are a concern and where they cannot be otherwise mitigated". The two variants verify with the same algorithm.
- The specification does not say which variant `Pact-Sign-1` uses. §7.1 says that "a second receipt of a different correct signature of the same request does not create a new action". That text is compatible with hedged signing.
- BSI TR-02102-1 (version 2026-01) recommends ML-DSA-65 and ML-DSA-87 in the hedged variant; "The pure-version of ML-DSA is preferred". [BSI][bsi].
- The CNSA 2.0 PKIX profile permits pure ML-DSA-87 and the external-mu mechanism and says "HashML-DSA is not permitted". [CNSA 2.0 PKIX profile][cnsa-pkix].
- FIPS 203 Algorithm 20, `ML-KEM.Encaps(ek)`: outputs "shared secret key K" then "ciphertext c"; line 6 is `return (K, c)`. [FIPS 203 PDF][fips203-pdf].
- Related RFCs that now exist: RFC 9881 (ML-DSA in X.509, 2025-10-30) and RFC 9964 (ML-DSA for JOSE and COSE, 2026-05-20). [RFC 9881][rfc9881-dt], [RFC 9964][rfc9964-dt].

#### 1.3.6. Hybrid and composite signatures

**IETF documents.**

- `draft-ietf-lamps-pq-composite-sigs` is now **RFC 10073**, "Composite Module-Lattice-Based Digital Signature Algorithm (ML-DSA) for Use in X.509 Public Key Infrastructure", Standards Track, November 2026 (datatracker: 2026-11-07). [Datatracker][composite-dt], [RFC 10073][rfc10073].
- Pairings in RFC 10073:
  - ML-DSA-44 with RSA-2048 (PSS, PKCS#1 v1.5), Ed25519, ECDSA P-256.
  - ML-DSA-65 with RSA-3072, RSA-4096, ECDSA P-256, ECDSA P-384, brainpoolP256r1, Ed25519.
  - ML-DSA-87 with ECDSA P-384, ECDSA P-521, brainpoolP384r1, Ed448, RSA-3072-PSS, RSA-4096-PSS.
  - **ML-DSA-87 with ECDSA P-256 does not exist.**
- Construction of RFC 10073: the two components sign `M' = Prefix || Label || len(ctx) || ctx || PH(M)`. `Prefix` is the ASCII string `CompositeAlgorithmSignatures2025`. `Label` identifies the algorithm pair. ML-DSA receives `Label` as its context string. The message is pre-hashed once.
- Security text of RFC 10073 §9.2–§9.4:
  - EUF-CMA holds "if at least one of the component algorithms is EUF-CMA secure and PH is collision resistant".
  - It is not SUF-CMA: an attacker can combine `mldsaSig1` of one signature with `tradSig2` of a second signature on the same message. "Applications where SUF-CMA security is critical SHOULD NOT use Composite ML-DSA."
  - Non-separability: weak for the two components; a limited strong form for ML-DSA, because a stripped ML-DSA signature fails under `ctx = ""`.
  - Key reuse: "key reuse MUST be avoided to prevent the introduction of EUF-CMA vulnerabilities."
- `draft-ietf-pquip-hybrid-signature-spectrums` is now **RFC 9955**, "Hybrid Signature Spectrums", Informational, July 2026. [Datatracker][spectrums-dt], [RFC 9955][rfc9955].
  - A stripping attack removes one component signature and presents the other as a valid single-algorithm signature.
  - WNS: the stripped signature still verifies, but an artifact shows the separation, for example a label in the message that says the message must be hybrid-signed. The receiver must check the content.
  - SNS: a stripped component signature fails the component verification.
  - Simultaneous verification is the strongest notion.

**Agencies.**

- BSI TR-02102-1, version 2026-01 (2026-01-23), §5.3.4: BSI "recommends the use of a quantum-safe signature scheme only in combination with a classic signature scheme". "A natural and robust hybridisation is the concatenation of a quantum-safe signature with a classic signature so that the concatenated signature is accepted as valid if all individual signatures are valid." Keys for hybrid signatures are generated for that purpose only. Recommended sets: ML-DSA-65, ML-DSA-87; ML-KEM-768, ML-KEM-1024 in hybrid use. [BSI][bsi].
- ANSSI, follow-up position paper (published 2023-10-11): ML-DSA is in the group with mandatory hybridation. ANSSI recommends the highest level, "preferably level-5 ... or level-3". For signatures: concatenation and acceptance "if and only if all of them are valid"; "This combiner is proved secure in the more common security model for signatures (EUF-CMA)." [ANSSI page][anssi-page], [PDF][anssi].
- NSA CNSA 2.0: ML-DSA-87 for signatures and ML-KEM-1024 for key establishment, with SHA-384 or SHA-512 and AES-256. Source: `draft-jenkins-cnsa2-pkix-profile-07` (2026-11-03, NSA author). The NSA FAQ was not readable (HTTP 403). [CNSA 2.0 PKIX profile][cnsa-pkix].
- NIST IR 8547 §3.2.2 accepts dual signatures with an all-valid rule (see §1.3.1).

**Comparison with the specification.**

The Pact construction is a concatenation ("AND") hybrid: `sig_classic` and `sig_pq` are each a normal single-algorithm signature over the same `ToBeSigned` bytes, and the verifier requires the two.

- This is the form that BSI and ANSSI name as robust. It is EUF-CMA secure if one component is.
- The signed bytes contain `signature_profile_id` and `signing_bundle_hash`. `signing_bundle_hash` covers the two public keys. This gives:
  - **Stripping inside Pact: addressed.** The profile is pinned by policy (§3.6), and a Pact verifier rejects one signature alone.
  - **WNS: addressed.** A stripped signature still covers a message that names the hybrid profile and the composite bundle. This is the RFC 9955 "label in the message" case.
  - **Key substitution and mix of keys: addressed.** Each signature binds the pair of keys, so a signature cannot move to a different composite bundle.
- **Not addressed:**
  - **SNS.** Each component is a valid standalone signature. `sig_classic` is a normal ECDSA P-256 signature over `ToBeSigned`. `sig_pq` is a normal pure ML-DSA-87 signature with the default empty context. A verifier outside Pact that trusts one component key accepts it. The protection is only the content of the message. RFC 10073 gets a limited SNS for ML-DSA through a non-empty context; Pact proposes an empty context (§3.4).
  - **Cross-protocol reuse.** The protection depends on a rule that the specification does not state: a component key never signs data outside `Pact-Sign-1`. §4.1 separates keys by purpose and §6 pins the pair, but there is no MUST against single-algorithm use of a component key. Platform flows (key attestation, Android Protected Confirmation, App Attest) need a check against this rule.
  - **SUF-CMA.** An attacker who sees two valid signature pairs on one request can mix them. Hedged ML-DSA and ECDSA malleability make more than one valid pair possible. §7.1 handles the effect: `request_hash` excludes the signatures, and low-S removes one ECDSA variant. The specification must not use a signature or a signature pair as an identifier anywhere.
  - **Level mismatch.** ML-DSA-87 is category 5. P-256 gives about 128 bits against classical attacks. No RFC 10073 identifier has this pair. §2.2 already says this in general words.

**Options for the user decision** (the hybrid signature and pure ML-DSA are open decisions in §16):

1. Keep the empty context and add the key reuse MUST. This keeps full compatibility with each native ML-DSA API.
2. Set the ML-DSA context to a fixed profile label, for example the bytes of `Pact/SignedObject/1` or the profile identifier. This gives SNS for the ML-DSA component at the primitive level. It needs a context parameter in each native provider. ECDSA has no context, so the classical component stays WNS.
3. Adopt an RFC 10073 identifier. This is not possible with P-256 and ML-DSA-87.

#### 1.3.7. Deterministic CBOR

- RFC 8949 §4.2.1 has three requirements: preferred serialization (shortest arguments for integers, lengths, and tags; shortest floats), no indefinite-length items, and map keys sorted in the bytewise lexicographic order of their deterministic encodings. [RFC 8949][rfc8949].
- RFC 8949 §4.2.3 describes the older "Length-First Map Key Ordering" of RFC 7049. The warning in §5.1 is correct.
- RFC 8949 §4.2.2 leaves some choices to the application, for example the use of tags and the number representation. The Pact rules close them: no floats and no tags.
- The rule list in §5.1 names minimal integers, no indefinite lengths, no duplicate keys, no floats, and no tags. It does not name the map key order. The reference to §4.2.1 implies it. An explicit bullet prevents an error.
- `draft-ietf-cbor-cde-13` ("CBOR Common Deterministic Encoding (CDE)", 2025-10-14, intended BCP) expired on 2026-04-17. The datatracker shows "Expired & archived" and WG state "Parked WG Document". The abstract says that it "does not make technical changes to RFC 8949". It separates encoding rules from application-level deterministic representation (ALDR) rules. [Datatracker][cde-dt], [text][cde13].
- `draft-mcnally-deterministic-cbor-18` ("dCBOR", 2026-08-10) is an active individual draft, not a working group document. Its rules: definite lengths, preferred serialization, sorted keys, no duplicate keys (as RFC 8949), and three additions: numeric reduction of floats to integers, only `false`, `true`, `null` as major type 7 values, and text strings in NFC, with rejection of other input. [Datatracker][dcbor-dt], [text][dcbor18].
- The Pact rule set agrees with RFC 8949 §4.2.1 and with CDE. In comparison with dCBOR, two rules are not explicit: the permitted simple values, and NFC (§5.2 says "normalized by the selected rule").

#### 1.3.8. XChaCha20-Poly1305 and large-nonce AEADs

- `draft-irtf-cfrg-xchacha-03` (2020-01-10) defines XChaCha20 and `AEAD_XChaCha20_Poly1305` with a 192-bit (24-byte) nonce, through HChaCha20 and RFC 8439. It expired on 2020-07-13. It is not an RFC. [Datatracker][xchacha-dt], [text][xchacha03].
- The libsodium page that the specification cites exists. It says that the 192-bit nonce "allows random nonces to be safely used". [libsodium][libsodium-xchacha].
- The claim in §3.2 is correct and careful: no RFC and no FIPS status.
- Alternatives:
  - **AEGIS:** RFC 10032 (IRTF, Informational, September 2026). AEGIS-128L has a 128-bit nonce. AEGIS-256 has a 256-bit key and a 256-bit nonce. It needs AES hardware instructions for its speed. [RFC 10032][rfc10032].
  - **AES-GCM-SIV:** RFC 8452 (IRTF, Informational). 96-bit nonce. It resists nonce misuse. It is not a large-nonce design. [RFC 8452][rfc8452].
  - **XAES-256-GCM:** C2SP specification v1.0.1 (2026-05-22). 256-bit key, 192-bit nonce; it derives an AES-256-GCM key with an SP 800-108r1 KDF. C2SP is a community specification project, not a standards body. [XAES-256-GCM][xaes].
  - **NIST wGCM:** the second pre-draft call for comments on SP 800-38D Rev. 1 (2026-06-01, comments closed 2026-07-31) proposes a wide GCM on a 256-bit block cipher with a 192-bit default IV. "There is no actual draft document available." [pre-draft][gcm-2prd].

#### 1.3.9. Argon2id

- RFC 9106 §4, parameter choice: "If much less memory is available, a uniformly safe option is Argon2id with t=3 iterations, p=4 lanes, m=2^(16) (64 MiB of RAM), 128-bit salt, and 256-bit tag size. This is the SECOND RECOMMENDED option." [RFC 9106][rfc9106].
- The FIRST RECOMMENDED option is t = 1, p = 4, m = 2^21 (2 GiB).
- §10.2 is exact.
- OWASP Password Storage Cheat Sheet (not a primary standard): minimum configurations are m = 46 MiB, t = 1, p = 1; m = 19 MiB, t = 2, p = 1; and lower-memory rows. The RFC 9106 option is stronger than these minimums. The OWASP page is for server password storage, not for a key derivation on a phone. [OWASP][owasp].

#### 1.3.10. ECDSA, SHA-512, HKDF, AES-GCM

- **FIPS 186-5** is final (2023-02-03). It approves ECDSA and deterministic ECDSA (§6.3.2, Appendix A.3.3, with a reference to RFC 6979). [FIPS 186-5][fips1865], [PDF][fips1865-pdf].
- A text search of FIPS 186-5 finds no low-S requirement and no malleability text. Low-S is a Pact rule. §7.2 presents it as a proposal, which is correct.
- FIPS 186-5 planning note (05/12/2025): issues "will be corrected in a future update/revision". The [errata file][fips1865-errata] concerns the length parameter `L` in Appendix A.3.3 (deterministic ECDSA) and a wrong reference in Appendix B.10. They do not affect verification or randomized signing.
- **RFC 6979** is an Independent Submission, Informational, August 2013. [RFC 6979][rfc6979].
- The specification does not say how the ECDSA per-message secret is generated. A hardware key store decides this internally.
- **FIPS 180-4** (August 2015) is current. Planning note (03/07/2023): "NIST has decided to revise FIPS 180-4". SHA-512 is not in question. [FIPS 180-4][fips1804].
- **RFC 5869** (Informational, May 2010) defines `HKDF-Extract(salt, IKM) -> PRK` and `HKDF-Expand(PRK, info, L) -> OKM`. The pseudocode in §3.8 agrees. [RFC 5869][rfc5869].
- **SP 800-38D** (November 2007) is current. Planning note (03/06/2024): "NIST has decided to revise this publication." The second pre-draft call (2026-06-01) says that the revision "will remove support for authentication tags whose lengths are less than 96 bits" and asks about variable-length IVs. HPKE AES-256-GCM uses a 96-bit nonce and a 128-bit tag, so the profile is not affected. [SP 800-38D][sp80038d], [pre-draft][gcm-2prd].

#### 1.3.11. Signal specifications

- The Signal documentation page lists: XEdDSA and VXEdDSA, X3DH, PQXDH, Double Ratchet, Sesame, and ML-KEM Braid. [Signal docs][signal-docs].
- **PQXDH:** "The PQXDH Key Agreement Protocol", Revision 3, 2023-05-24, last updated 2024-01-23. The page says that PQXDH "still relies on the hardness of the discrete log problem for mutual authentication in this revision". [PQXDH][signal-pqxdh].
- **Double Ratchet:** "The Double Ratchet Algorithm", Revision 4, 2025-11-04. Section 5 is "The Sparse Post-Quantum Ratchet". Section 6 is "The Triple Ratchet: combining Secure Messaging protocols for hybrid security". The link `[s-signal-ratchet]` of the specification points to this document, so the label "Double Ratchet / PQ ratchets" in §17 is correct. [Double Ratchet][signal-dr].
- **ML-KEM Braid:** "The ML-KEM Braid Protocol", Revision 1, 2025-02-21, last updated 2025-09-26. It is the sparse continuous key agreement that the Sparse Post-Quantum Ratchet uses. The specification does not cite it. [ML-KEM Braid][signal-braid].
- §11.3 states nothing wrong.

#### 1.3.12. OCRA

- RFC 6287, "OCRA: OATH Challenge-Response Algorithm", Informational. It builds on HOTP (RFC 4226). [RFC 6287][rfc6287].
- It defines one-way and mutual challenge-response and two signature modes. In "Plain Signature" mode the signature-challenge "is either the data to be signed or derived from" that data. The description in §13.1 is correct.
- Suites: HMAC-SHA1, HMAC-SHA256, HMAC-SHA512; truncation to 4–10 digits or none. `OCRA-1:HOTP-SHA512-8:C-QN08-PSHA1` is an example in the RFC. The Pact candidate (HMAC-SHA-512, 8 digits) is of the same form, but it is not an OCRA suite, because it uses a different data input.
- IC4: "Challenge questions SHOULD be 20-byte values and MUST be at least t-byte values where t stands for the digit-length of the OCRA truncation output." §13.2 says only "a short random challenge".
- IC7 permits two keys, one for each direction. Pact uses one key and a `direction` field.
- Weakness of truncated codes: RFC 6287 §8.1 refers to RFC 4226, where the best attack is brute force with success probability `Sec = sv/10^Digit` (s = look-ahead window, v = number of attempts). For 8 digits and one accepted value, each attempt succeeds with probability 10^-8. RFC 4226 RP2 and §7.3 recommend throttling or lockout at the verifier. [RFC 4226][rfc4226].
- §13.3 already requires an attempt limit, a one-time challenge, and a short validity period.

#### 1.3.13. Forward secrecy of HPKE

- RFC 9180 §9.7.4: "HPKE ciphertexts are not forward secret with respect to recipient compromise in any mode. This means that compromise of long-term recipient secrets allows an attacker to decrypt past ciphertexts encrypted under said secrets." [RFC 9180][rfc9180].
- RFC 9180 §9.1 also says: "HPKE does not provide forward secrecy with respect to recipient compromise."
- "HPKE ciphertexts are forward secret with respect to sender compromise in all modes", because the sender uses ephemeral randomness.
- `draft-ietf-hpke-hpke-06` §9.7.4 has the same text. [hpke-hpke-06][hpke06].
- §11.1 is correct.

#### 1.3.14. One-time pad, Wegman–Carter, P versus NP

- Clay Mathematics Institute, "P vs NP": the page exists and shows the status "Unsolved". [Clay][clay].
- Boaz Barak, CS 127 (spring 2016), chapter 1: the page exists and defines perfect secrecy. Chapter 2: the page exists and defines computational security. [Barak ch. 1][barak1], [Barak ch. 2][barak2].
- IBM Research publication page: "New hash functions and their use in authentication and set equality", Journal of Computer and System Sciences, 1981. The page exists. It is a catalog entry, not the paper text. [IBM][wegman].
- The statements in §2.3, §2.4, and §12 do not go beyond what these sources support. This research did not read the full paper of Wegman and Carter.

### 1.4. Sources

NIST

- <https://csrc.nist.gov/pubs/fips/203/final> — FIPS 203, 2024-08-13; planning note 2025-11-17.
- <https://csrc.nist.gov/files/pubs/fips/203/final/docs/fips-203-potential-updates.xlsx> — FIPS 203 potential updates; rows of 2025-03-31 and 2025-10-17.
- <https://nvlpubs.nist.gov/nistpubs/FIPS/NIST.FIPS.203.pdf> — FIPS 203 text.
- <https://csrc.nist.gov/pubs/fips/204/final> — FIPS 204, 2024-08-13; planning note 2026-07-31.
- <https://csrc.nist.gov/files/pubs/fips/204/final/docs/fips-204-potential-updates.xlsx> — FIPS 204 potential updates, last updated 2026-07-31.
- <https://nvlpubs.nist.gov/nistpubs/FIPS/NIST.FIPS.204.pdf> — FIPS 204 text.
- <https://csrc.nist.gov/pubs/fips/205/final> — FIPS 205, 2024-08-13.
- <https://csrc.nist.gov/pubs/fips/186-5/final> — FIPS 186-5, 2023-02-03; planning note 2025-05-12.
- <https://csrc.nist.gov/files/pubs/fips/186-5/final/docs/fips186-5-potential-updates.xlsx> — FIPS 186-5 potential updates.
- <https://nvlpubs.nist.gov/nistpubs/FIPS/NIST.FIPS.186-5.pdf> — FIPS 186-5 text.
- <https://csrc.nist.gov/pubs/fips/180-4/upd1/final> — FIPS 180-4, August 2015; planning note 2023-03-07.
- <https://csrc.nist.gov/pubs/sp/800/227/final> — SP 800-227, September 2025.
- <https://nvlpubs.nist.gov/nistpubs/SpecialPublications/NIST.SP.800-227.pdf> — SP 800-227 text.
- <https://csrc.nist.gov/pubs/sp/800/38/d/final> — SP 800-38D, November 2007; planning note 2024-03-06.
- <https://csrc.nist.gov/pubs/sp/800/38/d/r1/2prd> — SP 800-38D Rev. 1, second pre-draft call for comments, 2026-06-01.
- <https://csrc.nist.gov/pubs/ir/8547/final> — IR 8547, October 2026.
- <https://nvlpubs.nist.gov/nistpubs/ir/2026/NIST.IR.8547.pdf> — IR 8547 text.
- `https://csrc.nist.gov/pubs/fips/206/ipd` and `https://csrc.nist.gov/pubs/fips/207/ipd` — HTTP 404 on 2026-11-30.

IETF, IRTF, IANA

- <https://datatracker.ietf.org/doc/draft-connolly-cfrg-xwing-kem/> — status page; revision 11, 2026-09-23.
- <https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-11.txt> — 2026-09-23.
- <https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-10.txt> — 2026-03-02.
- <https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-06.txt> — datatracker date 2024-10-21.
- <https://datatracker.ietf.org/doc/draft-ietf-hpke-pq/> — status page; revision 05, 2026-07-06.
- <https://www.ietf.org/archive/id/draft-ietf-hpke-pq-05.txt> — 2026-07-06.
- <https://datatracker.ietf.org/doc/draft-ietf-hpke-hpke/> — status data; revision 06, RFC Editor queue.
- <https://www.ietf.org/archive/id/draft-ietf-hpke-hpke-06.txt> — 2026-10-29.
- <https://datatracker.ietf.org/doc/draft-irtf-cfrg-concrete-hybrid-kems/> — revision 04, 2026-07-06.
- <https://www.ietf.org/archive/id/draft-irtf-cfrg-concrete-hybrid-kems-04.txt> — 2026-07-06.
- <https://datatracker.ietf.org/doc/draft-irtf-cfrg-hybrid-kems/> — revision 12, 2026-07-06.
- <https://www.iana.org/assignments/hpke/hpke-kem-ids.csv> — HPKE KEM Identifiers; registry updated 2026-11-10 (<https://www.iana.org/assignments/hpke/hpke.xml>).
- <https://www.rfc-editor.org/rfc/rfc9180.txt> — RFC 9180, February 2022.
- <https://datatracker.ietf.org/doc/draft-ietf-lamps-pq-composite-sigs/> — published as RFC 10073, 2026-11-07.
- <https://www.rfc-editor.org/rfc/rfc10073.txt> — RFC 10073, November 2026.
- <https://datatracker.ietf.org/doc/draft-ietf-pquip-hybrid-signature-spectrums/> — published as RFC 9955, 2026-07-17.
- <https://www.rfc-editor.org/rfc/rfc9955.txt> — RFC 9955, July 2026.
- <https://datatracker.ietf.org/doc/draft-ietf-lamps-dilithium-certificates/> — published as RFC 9881, 2025-10-30.
- <https://datatracker.ietf.org/doc/draft-ietf-cose-dilithium/> — published as RFC 9964, 2026-05-20.
- <https://datatracker.ietf.org/doc/draft-ietf-lamps-pq-composite-kem/> — revision 23, 2026-10-14, RFC Editor queue.
- <https://www.ietf.org/archive/id/draft-jenkins-cnsa2-pkix-profile-07.txt> — 2026-11-03.
- <https://www.rfc-editor.org/rfc/rfc8949.txt> — RFC 8949, December 2020.
- <https://datatracker.ietf.org/doc/draft-ietf-cbor-cde/> — revision 13, expired 2026-04-17.
- <https://www.ietf.org/archive/id/draft-ietf-cbor-cde-13.txt> — 2025-10-14.
- <https://datatracker.ietf.org/doc/draft-mcnally-deterministic-cbor/> — revision 18, 2026-08-10.
- <https://www.ietf.org/archive/id/draft-mcnally-deterministic-cbor-18.txt> — 2026-08-10.
- <https://datatracker.ietf.org/doc/draft-irtf-cfrg-xchacha/> — revision 03, expired 2020-07-13.
- <https://www.ietf.org/archive/id/draft-irtf-cfrg-xchacha-03.txt> — 2020-01-10.
- <https://datatracker.ietf.org/doc/draft-irtf-cfrg-aegis-aead/> — published as RFC 10032, 2026-09-19.
- <https://www.rfc-editor.org/rfc/rfc10032.txt> — RFC 10032, September 2026.
- <https://www.rfc-editor.org/rfc/rfc8452.txt> — RFC 8452, April 2019.
- <https://www.rfc-editor.org/rfc/rfc9106.txt> — RFC 9106, September 2021.
- <https://www.rfc-editor.org/rfc/rfc6979.txt> — RFC 6979, August 2013.
- <https://www.rfc-editor.org/rfc/rfc5869.txt> — RFC 5869, May 2010.
- <https://www.rfc-editor.org/rfc/rfc6287.txt> — RFC 6287, June 2011.
- <https://www.rfc-editor.org/rfc/rfc4226.txt> — RFC 4226, December 2005.

Agencies

- <https://www.bsi.bund.de/SharedDocs/Downloads/EN/BSI/Publications/TechGuidelines/TG02102/BSI-TR-02102-1.pdf?__blob=publicationFile&v=10> — BSI TR-02102-1, version 2026-01, 2026-01-23.
- <https://messervices.cyber.gouv.fr/guides/en-follow-position-paper-post-quantum-cryptography> — ANSSI page, published 2023-10-11.
- <https://messervices.cyber.gouv.fr/documents-guides/follow_up_position_paper_on_post_quantum_cryptography.pdf> — ANSSI follow-up position paper, 2023.
- `https://media.defense.gov/2022/Sep/07/2003071836/-1/-1/0/CSI_CNSA_2.0_FAQ_.PDF` — NSA CNSA 2.0 FAQ; HTTP 403, not read.

Signal

- <https://signal.org/docs/> — list of specifications.
- <https://signal.org/docs/specifications/pqxdh/> — Revision 3, 2023-05-24, last updated 2024-01-23.
- <https://signal.org/docs/specifications/doubleratchet/> — Revision 4, 2025-11-04.
- <https://signal.org/docs/specifications/mlkembraid/> — Revision 1, 2025-02-21, last updated 2025-09-26.

Other

- <https://doc.libsodium.org/secret-key_cryptography/aead/chacha20-poly1305/xchacha20-poly1305_construction> — libsodium documentation, no date shown.
- <https://c2sp.org/XAES-256-GCM> — v1.0.1, 2026-05-22.
- <https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html> — OWASP, no date shown.
- <https://www.claymath.org/millennium/p-vs-np/> — no date shown.
- <https://www.boazbarak.org/cs127spring16/chap01-introduction> — course of spring 2016.
- <https://www.boazbarak.org/cs127spring16/chap02-computational-security> — course of spring 2016.
- <https://research.ibm.com/publications/new-hash-functions-and-their-use-in-authentication-and-set-equality> — paper of 1981.

[fips203]: https://csrc.nist.gov/pubs/fips/203/final
[fips203-errata]: https://csrc.nist.gov/files/pubs/fips/203/final/docs/fips-203-potential-updates.xlsx
[fips203-pdf]: https://nvlpubs.nist.gov/nistpubs/FIPS/NIST.FIPS.203.pdf
[fips204]: https://csrc.nist.gov/pubs/fips/204/final
[fips204-errata]: https://csrc.nist.gov/files/pubs/fips/204/final/docs/fips-204-potential-updates.xlsx
[fips204-pdf]: https://nvlpubs.nist.gov/nistpubs/FIPS/NIST.FIPS.204.pdf
[fips205]: https://csrc.nist.gov/pubs/fips/205/final
[fips1865]: https://csrc.nist.gov/pubs/fips/186-5/final
[fips1865-errata]: https://csrc.nist.gov/files/pubs/fips/186-5/final/docs/fips186-5-potential-updates.xlsx
[fips1865-pdf]: https://nvlpubs.nist.gov/nistpubs/FIPS/NIST.FIPS.186-5.pdf
[fips1804]: https://csrc.nist.gov/pubs/fips/180-4/upd1/final
[sp800227]: https://csrc.nist.gov/pubs/sp/800/227/final
[sp800227-pdf]: https://nvlpubs.nist.gov/nistpubs/SpecialPublications/NIST.SP.800-227.pdf
[sp80038d]: https://csrc.nist.gov/pubs/sp/800/38/d/final
[gcm-2prd]: https://csrc.nist.gov/pubs/sp/800/38/d/r1/2prd
[ir8547]: https://csrc.nist.gov/pubs/ir/8547/final
[ir8547-pdf]: https://nvlpubs.nist.gov/nistpubs/ir/2026/NIST.IR.8547.pdf
[xwing-dt]: https://datatracker.ietf.org/doc/draft-connolly-cfrg-xwing-kem/
[xwing11]: https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-11.txt
[xwing10]: https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-10.txt
[hpkepq-dt]: https://datatracker.ietf.org/doc/draft-ietf-hpke-pq/
[hpkepq05]: https://www.ietf.org/archive/id/draft-ietf-hpke-pq-05.txt
[hpkebis-dt]: https://datatracker.ietf.org/doc/draft-ietf-hpke-hpke/
[hpke06]: https://www.ietf.org/archive/id/draft-ietf-hpke-hpke-06.txt
[chk-dt]: https://datatracker.ietf.org/doc/draft-irtf-cfrg-concrete-hybrid-kems/
[chk04]: https://www.ietf.org/archive/id/draft-irtf-cfrg-concrete-hybrid-kems-04.txt
[hk-dt]: https://datatracker.ietf.org/doc/draft-irtf-cfrg-hybrid-kems/
[iana-kem]: https://www.iana.org/assignments/hpke/hpke-kem-ids.csv
[rfc9180]: https://www.rfc-editor.org/rfc/rfc9180.txt
[composite-dt]: https://datatracker.ietf.org/doc/draft-ietf-lamps-pq-composite-sigs/
[rfc10073]: https://www.rfc-editor.org/rfc/rfc10073.txt
[spectrums-dt]: https://datatracker.ietf.org/doc/draft-ietf-pquip-hybrid-signature-spectrums/
[rfc9955]: https://www.rfc-editor.org/rfc/rfc9955.txt
[rfc9881-dt]: https://datatracker.ietf.org/doc/draft-ietf-lamps-dilithium-certificates/
[rfc9964-dt]: https://datatracker.ietf.org/doc/draft-ietf-cose-dilithium/
[cnsa-pkix]: https://www.ietf.org/archive/id/draft-jenkins-cnsa2-pkix-profile-07.txt
[rfc8949]: https://www.rfc-editor.org/rfc/rfc8949.txt
[cde-dt]: https://datatracker.ietf.org/doc/draft-ietf-cbor-cde/
[cde13]: https://www.ietf.org/archive/id/draft-ietf-cbor-cde-13.txt
[dcbor-dt]: https://datatracker.ietf.org/doc/draft-mcnally-deterministic-cbor/
[dcbor18]: https://www.ietf.org/archive/id/draft-mcnally-deterministic-cbor-18.txt
[xchacha-dt]: https://datatracker.ietf.org/doc/draft-irtf-cfrg-xchacha/
[xchacha03]: https://www.ietf.org/archive/id/draft-irtf-cfrg-xchacha-03.txt
[rfc10032]: https://www.rfc-editor.org/rfc/rfc10032.txt
[rfc8452]: https://www.rfc-editor.org/rfc/rfc8452.txt
[rfc9106]: https://www.rfc-editor.org/rfc/rfc9106.txt
[rfc6979]: https://www.rfc-editor.org/rfc/rfc6979.txt
[rfc5869]: https://www.rfc-editor.org/rfc/rfc5869.txt
[rfc6287]: https://www.rfc-editor.org/rfc/rfc6287.txt
[rfc4226]: https://www.rfc-editor.org/rfc/rfc4226.txt
[bsi]: https://www.bsi.bund.de/SharedDocs/Downloads/EN/BSI/Publications/TechGuidelines/TG02102/BSI-TR-02102-1.pdf?__blob=publicationFile&v=10
[anssi-page]: https://messervices.cyber.gouv.fr/guides/en-follow-position-paper-post-quantum-cryptography
[anssi]: https://messervices.cyber.gouv.fr/documents-guides/follow_up_position_paper_on_post_quantum_cryptography.pdf
[signal-docs]: https://signal.org/docs/
[signal-pqxdh]: https://signal.org/docs/specifications/pqxdh/
[signal-dr]: https://signal.org/docs/specifications/doubleratchet/
[signal-braid]: https://signal.org/docs/specifications/mlkembraid/
[libsodium-xchacha]: https://doc.libsodium.org/secret-key_cryptography/aead/chacha20-poly1305/xchacha20-poly1305_construction
[xaes]: https://c2sp.org/XAES-256-GCM
[owasp]: https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html
[clay]: https://www.claymath.org/millennium/p-vs-np/
[barak1]: https://www.boazbarak.org/cs127spring16/chap01-introduction
[barak2]: https://www.boazbarak.org/cs127spring16/chap02-computational-security
[wegman]: https://research.ibm.com/publications/new-hash-functions-and-their-use-in-authentication-and-set-equality

## 2. Apple platform

Research date: 2026-11-30. Each fact has a link to the source that owns it. Apple documentation pages were read in their Markdown form (`.md` suffix). Items that could not be opened are marked "Not verifiable".

### 2.1. Summary

- **Confirmed.** `SecureEnclave.MLKEM768`, `MLKEM1024`, `MLDSA65`, and `MLDSA87` exist and start with iOS 26.0. `SecureEnclave.MLKEM768.PrivateKey.decapsulate` returns a `SymmetricKey`. `SecureEnclave.MLDSA87.PrivateKey` has `signature(for:)` and `signature(for:context:)`.
- **Confirmed.** The keychain, biometry, Data Protection, backup, screen capture, Enhanced Security, MIE (A19+/M5+), soft mode, and helper extension statements in ARCHITECTURE §13.3-§13.8 agree with the current Apple documentation.
- **New detail.** `MLKEM768.OneTimePrivateKey` (CRYPTOGRAPHY §11.5) exists, but it is an iOS 27.0 API, not an iOS 26 API. iOS 27 also adds `XWingMLKEM768X25519.OneTimePrivateKey` and the protocol `KEMOneTimePrivateKey`. The specification does not mention the X-Wing one-time type.
- **Discrepancy to resolve.** Apple documents `XWingMLKEM768X25519` against `draft-connolly-cfrg-xwing-kem-06`. CRYPTOGRAPHY §3 pins `draft-connolly-cfrg-xwing-kem-11`. The byte compatibility of the two revisions was not checked in this research. It needs test vectors.
- **Confirmed with a limit.** No Secure Enclave X-Wing type exists. `XWingMLKEM768X25519.PrivateKey` is a software key with a `seedRepresentation`. CryptoKit has one predefined post-quantum HPKE suite: `XWingMLKEM768X25519_SHA256_AES_GCM_256`. It matches the KDF and AEAD of `Pact-Seal-1`.
- **New information (hardware).** The iOS 27 release notes give the devices for `arm64e.x1`: iPhone with A20 Pro or later, Mac with M6 or later, Apple Watch with S11 or later. `arm64e.x1` adds CPA2 and a checked pointer arithmetic entitlement. MIE is a prerequisite.
- **Outdated open check (App Attest).** ARCHITECTURE §13.7 calls the offline behavior an open check, but Apple documents it. `attestKey` "accesses a remote Apple server" and returns `serverUnavailable` when the service is not reachable. An App Attest key does not survive a reinstall, a device migration, or a restore. The validation steps now include a check of `apple_validation_category_01`. These facts limit the candidate in ARCHITECTURE §13.7.
- **New information (Bluetooth LE).** A backgrounded iOS peripheral puts its service UUIDs in an "overflow" area that only an iOS device that scans for them explicitly can discover. This has a direct effect on the iOS-to-Android background scenario in ARCHITECTURE §8.4 and §17.4.
- **New information (links and files).** iOS 27 deprecates `canOpenURL:` and recommends universal links in place of custom URL schemes. SwiftUI `FileDocument` is deprecated in iOS 27. The custom URL scheme itself is not deprecated in the release notes.
- **Not verifiable.** Apple does not document the minimum SoC for Secure Enclave PQ keys, the hedged or deterministic mode of ML-DSA signing, or the reuse of one `LAContext` evaluation for two Secure Enclave key operations. The Apple developer forum thread on Wi-Fi Aware could not be opened (the site returned a bot verification page).

### 2.2. Findings

| # | Claim in the specification (file §) | Verdict | Evidence | Proposed action |
| --- | --- | --- | --- | --- |
| 1 | CryptoKit contains `SecureEnclave.MLKEM768`, `MLKEM1024`, `MLDSA65`, `MLDSA87`, available from iOS 26 (ARCHITECTURE §13.1) | Confirmed | The `SecureEnclave` page lists the four enumerations. The private key pages state `iOS: 26.0.0`. [SecureEnclave](https://developer.apple.com/documentation/cryptokit/secureenclave.md), [SecureEnclave.MLDSA87.PrivateKey](https://developer.apple.com/documentation/cryptokit/secureenclave/mldsa87/privatekey.md) | None |
| 2 | "This document does not set an unconfirmed minimum SoC for PQC" (ARCHITECTURE §13.1) | Not verifiable | No Apple page that was opened states which SoC supports Secure Enclave ML-KEM or ML-DSA keys. `SecureEnclave.isAvailable` only reports "if the device supports Secure Enclave access". [SecureEnclave](https://developer.apple.com/documentation/cryptokit/secureenclave.md) | Keep the runtime check. Keep the statement |
| 3 | `SecureEnclave.MLKEM768.PrivateKey.decapsulate` returns a `SymmetricKey` (ARCHITECTURE §13.2) | Confirmed | `func decapsulate<D>(D) throws -> SymmetricKey`. [SecureEnclave.MLKEM768.PrivateKey](https://developer.apple.com/documentation/cryptokit/secureenclave/mlkem768/privatekey.md) | None |
| 4 | `SecureEnclave.MLDSA87.PrivateKey` gives a message signature and a variant with a context (ARCHITECTURE §13.2) | Confirmed | `func signature<D>(for: D) throws -> Data` and `func signature<D, C>(for data: D, context: C) throws -> Data where D : DataProtocol, C : DataProtocol`. [PrivateKey](https://developer.apple.com/documentation/cryptokit/secureenclave/mldsa87/privatekey.md), [signature(for:context:)](https://developer.apple.com/documentation/cryptokit/secureenclave/mldsa87/privatekey/signature(for:context:).md) | None |
| 5 | Pure or prehash behavior of ML-DSA is verified by vectors (ARCHITECTURE §13.2) | Not verifiable | The documentation does not state pure or prehash mode, and it does not state hedged or deterministic signing. The API takes the message, not a digest. No prehash API is listed. Same sources as row 4 | Keep the vector test. Add an explicit test that two signatures of one message differ or are equal, and record the result |
| 6 | The `dataRepresentation` of an enclave key is a protected representation bound to the enclave (ARCHITECTURE §13.2) | Confirmed | "the Secure Enclave exports an encrypted block that only the same Secure Enclave can later use to restore the key". [Storing CryptoKit Keys in the Keychain](https://developer.apple.com/documentation/cryptokit/storing-cryptokit-keys-in-the-keychain.md) | None |
| 7 | CryptoKit contains X-Wing/HPKE; this does not confirm that all of X-Wing uses the Secure Enclave (ARCHITECTURE §13.1; CRYPTOGRAPHY §4.3) | Confirmed | `SecureEnclave` has no X-Wing type. `XWingMLKEM768X25519.PrivateKey` (iOS 26.0) has `seedRepresentation` and `integrityCheckedRepresentation` and conforms to `HPKEKEMPrivateKey`. [XWingMLKEM768X25519.PrivateKey](https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519/privatekey.md), [SecureEnclave](https://developer.apple.com/documentation/cryptokit/secureenclave.md) | None |
| 8 | X-Wing is described by `draft-connolly-cfrg-xwing-kem-11` (CRYPTOGRAPHY §3) and the profile "MUST match Rust and Android byte for byte" (ARCHITECTURE §13.1) | New information | Apple documents its type against "draft-connolly-cfrg-xwing-kem-06". [XWingMLKEM768X25519](https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519.md) | Record the revision difference in ARCHITECTURE §19 (HPKE/X-Wing wire profile). Use CryptoKit only as a cross-check implementation until vectors of revision 11 pass |
| 9 | HPKE with X-Wing in CryptoKit (ARCHITECTURE §13.1) | Confirmed | One post-quantum suite: `XWingMLKEM768X25519_SHA256_AES_GCM_256`. Apple calls the HPKE API "formally verified". [HPKE.Ciphersuite](https://developer.apple.com/documentation/cryptokit/hpke/ciphersuite.md), [WWDC25 session 314](https://developer.apple.com/videos/play/wwdc2025/314/) | Optional: name the CryptoKit suite in §13.1 as the cross-check for `Pact-Seal-1` |
| 10 | CryptoKit has a software `MLKEM768.OneTimePrivateKey` with consuming semantics; the Secure Enclave does not support it (CRYPTOGRAPHY §11.5) | Confirmed | The type exists, but only from `iOS: 27.0.0` (the specification gives no version). "Swift consumes the key, so you can't copy or use it again". "The Secure Enclave doesn't support `OneTimePrivateKey`". [MLKEM768.OneTimePrivateKey](https://developer.apple.com/documentation/cryptokit/mlkem768/onetimeprivatekey.md), [Quantum-secure workflows](https://developer.apple.com/documentation/cryptokit/enhancing-your-app-s-privacy-and-security-with-quantum-secure-workflows.md) | State the availability (iOS 27.0) in §11.5 |
| 11 | (not in the specification) X-Wing one-time key | New information | `XWingMLKEM768X25519.OneTimePrivateKey` exists with `iOS: 27.0.0` and conforms to `KEMOneTimePrivateKey`. [XWingMLKEM768X25519.OneTimePrivateKey](https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519/onetimeprivatekey.md) | Mention it in CRYPTOGRAPHY §11.5 as the closer match to the selected KEM |
| 12 | `kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly` needs a passcode and an unlocked device; items do not migrate; passcode removal deletes them (ARCHITECTURE §13.3) | Confirmed | "Items with this attribute never migrate to a new device… Disabling the device passcode causes all items in this class to be deleted." [kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly](https://developer.apple.com/documentation/security/ksecattraccessiblewhenpasscodesetthisdeviceonly.md) | None |
| 13 | `biometryCurrentSet`: a change of the set invalidates the item. `userPresence`: biometrics or passcode (ARCHITECTURE §13.3) | Confirmed | "The item is invalidated if fingers are added or removed for Touch ID, or if the user re-enrolls for Face ID." "Constraint to access an item with either biometry or passcode." [biometryCurrentSet](https://developer.apple.com/documentation/security/secaccesscontrolcreateflags/biometrycurrentset.md), [userPresence](https://developer.apple.com/documentation/security/secaccesscontrolcreateflags/userpresence.md) | None |
| 14 | One biometric prompt for two auth-per-use keys cannot be promised without a test (ARCHITECTURE §13.3) | Not verifiable | The caution in the specification is correct. Apple does not document that one `LAContext` evaluation authorizes two Secure Enclave key operations. `touchIDAuthenticationAllowableReuseDuration` is about device unlock only: "this grace period applies specifically to device unlock with Touch ID, not keychain retrieval authentications". The initializers accept `authenticationContext: LAContext?`. [Accessing keychain items with Face ID or Touch ID](https://developer.apple.com/documentation/localauthentication/accessing-keychain-items-with-face-id-or-touch-id.md), [touchIDAuthenticationAllowableReuseDuration](https://developer.apple.com/documentation/localauthentication/lacontext/touchidauthenticationallowablereuseduration.md) | Keep the device test. State in §13.3 that `touchIDAuthenticationAllowableReuseDuration` is not the mechanism for this |
| 15 | `FileProtectionType.complete`: files are not available during lock and boot (ARCHITECTURE §13.4) | Confirmed | "cannot be read from or written to while the device is locked or booting". [FileProtectionType.complete](https://developer.apple.com/documentation/foundation/fileprotectiontype/complete.md) | None |
| 16 | The system backs up `Application Support`; it does not back up the temporary or caches directory (ARCHITECTURE §13.4) | Confirmed | "The system doesn't back up either the temporary directory or the caches directory." The page tells the developer to set `isExcludedFromBackup` to exclude an item in `Documents` or `ApplicationSupport`. [Using the file system effectively](https://developer.apple.com/documentation/foundation/using-the-file-system-effectively.md) | None |
| 17 | Some file operations reset `isExcludedFromBackup` (ARCHITECTURE §13.4) | Confirmed | "Some operations commonly made to user documents will cause this property to be reset to false". [isExcludedFromBackup](https://developer.apple.com/documentation/foundation/urlresourcevalues/isexcludedfrombackup.md) | None |
| 18 | Protected data notification (ARCHITECTURE §13.4) | Confirmed | "posts shortly before protected files are locked down… clients should release any references to protected files". [protectedDataWillBecomeUnavailableNotification](https://developer.apple.com/documentation/uikit/uiapplication/protecteddatawillbecomeunavailablenotification.md) | None |
| 19 | Apple states memory tagging hardware support on A19+/M5+; soft mode gives diagnostics (ARCHITECTURE §13.5) | Confirmed | "Supported devices include iPhone and iPad with an A19 chip or later, and Mac and Apple Vision Pro with an M5 chip or later." Soft mode: "the system produces a simulated crash instead of terminating the app". Xcode adds the soft-mode entitlement when memory tagging is enabled. [Enabling enhanced security for your app](https://developer.apple.com/documentation/xcode/enabling-enhanced-security-for-your-app.md) | Add: Xcode enables soft mode by default, so the release configuration must clear "Enable Soft Mode for Memory Tagging" |
| 20 | iOS 27 describes `arm64e.x1` and additional hardware checks (ARCHITECTURE §13.5) | Confirmed | New detail: "arm64e.x1 introduces additional hardware security and performance instructions, including CPA2 for stronger MIE protection. Devices… include iPhone models with A20 Pro or later chips, Mac computers with M6 or later chips, and Apple Watch models with S11 or later chips." [iOS & iPadOS 27 Release Notes](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes.md). The entitlement `…checked-allocations.enforce-checked-pointer-arithmetic-overflow` needs the `arm64e.x1` slice, MIE as a prerequisite, and `HARDWARE_CHECKED_POINTER_ARITHMETIC_SLICE` in each target dependency. [Enhanced security](https://developer.apple.com/documentation/xcode/enabling-enhanced-security-for-your-app.md) | Add the chip list and the dependency rule to §13.5. The Rust static library is a target dependency, so the rule applies to it |
| 21 | An Enhanced Security helper extension operates in a separate process and shows no UI (ARCHITECTURE §13.6) | Confirmed | "The system runs your extension in a sandbox that restricts access to most system services and frameworks. In particular, your extension can't present UI." Communication uses `XPCSession`. [Creating enhanced security helper extensions](https://developer.apple.com/documentation/xcode/creating-enhanced-security-helper-extensions.md) | None |
| 22 | The validation of an attestation is a local procedure: certificate chain, nonce, key identifier, application identifier (ARCHITECTURE §13.7) | Confirmed | The list in the specification is incomplete. The documented steps are local computations: `x5c` chain to the App Attest root certificate, the nonce in OID `1.2.840.113635.100.8.2`, the key identifier, the App ID hash (`RP ID`), `counter == 0`, `aaguid`, `credentialId`, and `apple_validation_category_01`. [Validating apps that connect to your server](https://developer.apple.com/documentation/devicecheck/validating-apps-that-connect-to-your-server.md) | Add the missing checks (`counter`, `aaguid`, `credentialId`, `apple_validation_category_01`) to §13.7 |
| 23 | "The behavior of key attestation when the Apple service is not reachable is an open check" (ARCHITECTURE §13.7, §19) | Outdated | Apple documents the behavior. `attestKey` "accesses a remote Apple server". On `serverUnavailable` ("typically due to network connectivity issues") the app must "retry attestation again using the same key and client data hash later". [attestKey](https://developer.apple.com/documentation/devicecheck/dcappattestservice/attestkey(_:clientdatahash:completionhandler:).md), [Establishing your app's integrity](https://developer.apple.com/documentation/devicecheck/establishing-your-app-s-integrity.md) | Replace the open check with the fact: attestation needs the network and cannot be done offline. Keep a device test |
| 24 | The device of a contact verifies the attestation (ARCHITECTURE §13.7, §16.1) | Not verifiable | Apple does not address a verifier that is not a server. Apple describes only a server verifier and warns: "A compromised version of your app could falsify the verification result". The challenge must be "a unique, single-use data block that embeds a challenge from your server". The fraud metric needs "a server-to-server call". [attestKey](https://developer.apple.com/documentation/devicecheck/dcappattestservice/attestkey(_:clientdatahash:completionhandler:).md), [Validating apps](https://developer.apple.com/documentation/devicecheck/validating-apps-that-connect-to-your-server.md) | State in §13.7: the contact device must supply the one-time challenge before the attestation, the prover needs the network at that time, and the receipt/fraud metric is not available without a server |
| 25 | (not in the specification) Lifetime of an App Attest key | New information | Keys "don't survive app reinstallation, device migration, or restoration of a device from a backup". Only action, extensible SSO, and watchOS extensions are supported. [Establishing your app's integrity](https://developer.apple.com/documentation/devicecheck/establishing-your-app-s-integrity.md) | Add to §13.7. An Enhanced Security helper cannot use App Attest |
| 26 | Is `generateAssertion` local? (ARCHITECTURE §13.7, "fresh online evidence") | Not verifiable | The page does not mention a network call. `serverUnavailable` is defined as "a failed attempt to contact the App Attest service during an attestation". [generateAssertion](https://developer.apple.com/documentation/devicecheck/dcappattestservice/generateassertion(_:clientdatahash:completionhandler:).md), [DCError.Code](https://developer.apple.com/documentation/devicecheck/dcerror-swift.struct/code.md) | Device test in airplane mode |
| 27 | `sceneCaptureState` detects mirroring/recording; the screenshot notification arrives after the screenshot (ARCHITECTURE §13.8) | Confirmed | "whether a scene is currently being mirrored or recorded" (iOS 17.0). "This notification posts after the screenshot is taken." [sceneCaptureState](https://developer.apple.com/documentation/uikit/uitraitcollection/scenecapturestate.md), [userDidTakeScreenshotNotification](https://developer.apple.com/documentation/uikit/uiapplication/userdidtakescreenshotnotification.md) | None. The iOS 27 release notes contain no new API that blocks capture |
| 28 | Pact sends no push notifications because it has no server that can call APNs (ARCHITECTURE §13.8, §16.3) | Confirmed | The specification does not discuss one alternative. CloudKit subscriptions make Apple's server send pushes: "the server sends push notifications to all devices with that subscription". No APNs setup by the developer is necessary. [CKSubscription](https://developer.apple.com/documentation/cloudkit/cksubscription.md) | If the user wants it, record CloudKit in §2.2/§19 as a rejected or later option. It is an Apple-only service and a network endpoint, so invariant 13 applies |
| 29 | Background execution on iOS does not give timely delivery (ARCHITECTURE §13.8) | Confirmed | `BGAppRefreshTask` is "a short task typically used to refresh content" and needs the `fetch` background mode. A Bluetooth wake gives "around 10 seconds". [BGAppRefreshTask](https://developer.apple.com/documentation/backgroundtasks/bgapprefreshtask.md), [Core Bluetooth Background Processing](https://developer.apple.com/library/archive/documentation/NetworkingInternetWeb/Conceptual/CoreBluetooth_concepts/CoreBluetoothBackgroundProcessingForIOSApps/PerformingTasksWhileYourAppIsInTheBackground.html) | None |
| 30 | Bluetooth LE transfer between iOS and Android, also in the background (ARCHITECTURE §8.4, §17.4) | New information | In the background, the local name is not advertised and service UUIDs go to an "overflow" area: "they can be discovered only by an iOS device that is explicitly scanning for them". Background scans coalesce duplicates and use longer intervals. Same Core Bluetooth source as row 29 | Add to §8.4: an Android central cannot discover a backgrounded iOS peripheral by service UUID. Design the profile so that the iOS side is in the foreground or is the central |
| 31 | Wi-Fi Aware: "iOS 26 supports it" (ARCHITECTURE §8.4) | Confirmed | `iOS: 26.0.0`. Supported: iPhone 12 and later and the listed iPad models. Pairing uses AccessorySetupKit or DeviceDiscoveryUI. Connections to paired devices can run in the foreground and the background. [Wi-Fi Aware](https://developer.apple.com/documentation/wifiaware.md) | Add the device list and the pairing requirement |
| 32 | A forum thread reports that the iOS-Android Wi-Fi Aware data path does not work reliably (ARCHITECTURE §8.4) | Not verifiable | The thread page returned a bot verification page and was not read. Search-result summaries of the same forum say that pairing is mandatory and that developers still report pairing failures with Android devices. No official Apple statement of interoperability later than mid-2026 was found. [Thread 790195](https://developer.apple.com/forums/thread/790195), [Thread 800453](https://developer.apple.com/forums/thread/800453), [Thread 801280](https://developer.apple.com/forums/thread/801280) | Keep the claim with its date. Check the thread manually |
| 33 | Pact opens a capsule through its own URL scheme; Universal Links need a domain (ARCHITECTURE §8.3) | Confirmed | The association file must be hosted at `https://<fully qualified domain>/.well-known/apple-app-site-association` "with a valid certificate and with no redirects", and devices get it through an Apple-managed CDN. [Supporting associated domains](https://developer.apple.com/documentation/xcode/supporting-associated-domains.md). iOS 27: "`canOpenURL:` is deprecated… Using universal links instead of custom URL schemes removes the need for this validation entirely." [iOS 27 release notes](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes.md) | Add a note in §8.3: do not use `canOpenURL:`; Apple's direction is universal links, and the custom scheme is a deliberate exception |
| 34 | `.pact` file type association (ARCHITECTURE §8.3) | New information | A proprietary format is an exported type. It must conform to `public.data` (or `com.apple.package`). Conformance to `public.content` "allows users to share your type over AirDrop". [Defining file and data types for your app](https://developer.apple.com/documentation/uniformtypeidentifiers/defining-file-and-data-types-for-your-app.md). SwiftUI `FileDocument` is deprecated in iOS 27 in favor of `ReadableDocument` and `Document`. [iOS 27 release notes](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes.md) | Add the UTType conformance rule to §8.3 or §13 |
| 35 | Pact reads QR codes from the camera or from the photo library (ARCHITECTURE §8.3) | Confirmed | `DataScannerViewController` (iOS 16.0) scans "the camera live video". `VNDetectBarcodesRequest` (iOS 11.0) "detects barcodes in an image". [DataScannerViewController](https://developer.apple.com/documentation/visionkit/datascannerviewcontroller.md), [VNDetectBarcodesRequest](https://developer.apple.com/documentation/vision/vndetectbarcodesrequest.md) | Name the two APIs: live camera and still image use different frameworks |
| 36 | (not in the specification) Encryption export compliance | New information | "the use of proprietary encryption is not" exempt from the documentation upload. The keys are `ITSAppUsesNonExemptEncryption` and `ITSEncryptionExportComplianceCode`. [Complying with Encryption Export Regulations](https://developer.apple.com/documentation/security/complying-with-encryption-export-regulations.md) | Add a release condition in §17: export compliance documentation for the non-system cryptography in the Rust core |
| 37 | (not in the specification) App Store removal on a government request | New information | Apple reports app removal requests from government agencies for legal violations and for platform violations, and it publishes a separate App Store Transparency Report. [Apple Transparency Report](https://www.apple.com/legal/transparency/) | Add a distribution risk to §1.4 or §16.1: the App Store is a single distribution dependency |
| 38 | (not in the specification) Alternative distribution outside the EU | New information | Partly from secondary sources. Apple announced alternative app marketplaces in Japan from iOS 26.2. [Changes to iOS in Japan](https://developer.apple.com/news/?id=074b3wzz) (found by search, not opened). Press reports say that Japan has no web distribution. No other region was found | Record as a constraint. Verify on the Apple page before use |
| 39 | iOS 27 as the target (ARCHITECTURE §13 title) | Confirmed | The date comes from secondary sources. The iOS & iPadOS 27 release notes exist, and the SDK comes with Xcode 27. [Release notes](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes.md). Press reports give the release date 2026-09-14. [MacRumors](https://macrumors.com/2026/09/09/apple-announces-ios-27-release-date/), [9to5Mac](https://9to5mac.com/2026/09/09/apple-confirms-ios-27-release-date-september-14/) | None |
| 40 | (not in the specification) TrustInsights framework | New information | iOS 27: "You can now use the TrustInsights framework in your apps… The framework requires an entitlement and internet connectivity to return results." [Release notes](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes.md) | Evaluate it against §13.7. Its function was not researched |

### 2.3. Details

#### 2.3.1. CryptoKit post-quantum APIs and the ML-DSA signing API

- `SecureEnclave` lists `P256`, `MLKEM768`, `MLKEM1024`, `MLDSA65`, `MLDSA87`, and `static var isAvailable: Bool`. [Source](https://developer.apple.com/documentation/cryptokit/secureenclave.md).
- `SecureEnclave.MLDSA87.PrivateKey`, iOS 26.0+. Initializers: `init(accessControl: SecAccessControl) throws`, `init(accessControl:authenticationContext: LAContext?) throws`, `init<D>(dataRepresentation: D) throws`, `init<D>(dataRepresentation:authenticationContext:) throws`. Properties: `dataRepresentation: Data`, `publicKey: MLDSA87.PublicKey`. Methods: `signature<D>(for: D) throws -> Data`, `signature<D, C>(for: D, context: C) throws -> Data`. [Source](https://developer.apple.com/documentation/cryptokit/secureenclave/mldsa87/privatekey.md).
- The context variant: "Generates a MLDSA87 signature, with context". Parameter `context`: "Context for the signature". [Source](https://developer.apple.com/documentation/cryptokit/secureenclave/mldsa87/privatekey/signature(for:context:).md).
- The documentation does not say pure or prehash, and it does not say hedged or deterministic. The Secure Enclave key has no seed or integrity-checked representation. The software `MLDSA87.PrivateKey` has `seedRepresentation` and `integrityCheckedRepresentation`. [Source](https://developer.apple.com/documentation/cryptokit/mldsa87/privatekey.md).
- Apple's sample for hybrid signatures concatenates an ML-DSA signature and an ECDSA signature. The Secure Enclave sample pair is `SecureEnclave.MLDSA65` with `SecureEnclave.P256.Signing`. The `MLDSA87xP384` sample uses software keys only. [Source](https://developer.apple.com/documentation/cryptokit/enhancing-your-app-s-privacy-and-security-with-quantum-secure-workflows.md).

#### 2.3.2. ML-KEM decapsulation, X-Wing, HPKE, one-time keys

- `SecureEnclave.MLKEM768.PrivateKey`, iOS 26.0+: `static func generate() throws`, `init(accessControl:authenticationContext:)`, `init(dataRepresentation:authenticationContext:)`, `decapsulate<D>(D) throws -> SymmetricKey`, conforms to `KEMPrivateKey`. It does not conform to `HPKEKEMPrivateKey` on that page. [Source](https://developer.apple.com/documentation/cryptokit/secureenclave/mlkem768/privatekey.md).
- `XWingMLKEM768X25519`, iOS 26.0+: "The X-Wing (ML-KEM768 with X25519) Key Encapsulation Mechanism, defined in https://datatracker.ietf.org/doc/html/draft-connolly-cfrg-xwing-kem-06". Nested types: `PrivateKey`, `PublicKey`, `OneTimePrivateKey`. [Source](https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519.md).
- `XWingMLKEM768X25519.PrivateKey`: `init(seedRepresentation:publicKey:)`, `init(integrityCheckedRepresentation:)`, conforms to `KEMPrivateKey`, `HPKEKEMPrivateKey`, `HPKEKEMPrivateKeyGeneration`. No Secure Enclave variant exists. [Source](https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519/privatekey.md).
- HPKE suites: `XWingMLKEM768X25519_SHA256_AES_GCM_256` (post-quantum), `Curve25519_SHA256_ChachaPoly`, `P256_SHA256_AES_GCM_256`, `P384_SHA384_AES_GCM_256`, `P521_SHA512_AES_GCM_256`, and `init(kem:kdf:aead:)`. [Source](https://developer.apple.com/documentation/cryptokit/hpke/ciphersuite.md).
- An opaque Secure Enclave ML-KEM key inside X-Wing: no Apple API or statement was found. The X-Wing private key is seed-based, and the enclave key has no seed. The statement in CRYPTOGRAPHY §4.3 stays correct.
- `MLKEM768.OneTimePrivateKey`, iOS 27.0+: `init() throws`, `static func generate()`, `publicKey`, `decapsulate<D>(D) throws -> SymmetricKey`, conforms to `KEMOneTimePrivateKey`. [Source](https://developer.apple.com/documentation/cryptokit/mlkem768/onetimeprivatekey.md).
- `XWingMLKEM768X25519.OneTimePrivateKey`, iOS 27.0+. [Source](https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519/onetimeprivatekey.md).
- Apple: "One-time-use private keys are faster because they skip the extra hardening that long-lived keys require." "you can't save or load them". [Source](https://developer.apple.com/documentation/cryptokit/enhancing-your-app-s-privacy-and-security-with-quantum-secure-workflows.md).

#### 2.3.3. Devices and SoCs for Secure Enclave PQ keys

- Not verifiable. No opened Apple page gives a chip list. The WWDC25 session says only that ML-KEM and ML-DSA "also have Secure Enclave support". [Source](https://developer.apple.com/videos/play/wwdc2025/314/).
- The Apple Platform Security guide was not opened.

#### 2.3.4. Keychain and LocalAuthentication

- `kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly`: "recommended for items that only need to be accessible while the application is in the foreground… After a backup is restored to a new device, these items are missing." [Source](https://developer.apple.com/documentation/security/ksecattraccessiblewhenpasscodesetthisdeviceonly.md).
- `biometryCurrentSet` (iOS 11.3+). [Source](https://developer.apple.com/documentation/security/secaccesscontrolcreateflags/biometrycurrentset.md).
- `userPresence`: "equivalent to specifying `biometryAny`, `or`, and `devicePasscode`". "Biometry doesn't have to be available or enrolled." [Source](https://developer.apple.com/documentation/security/secaccesscontrolcreateflags/userpresence.md).
- `touchIDAuthenticationAllowableReuseDuration`: default `0`; the maximum is `LATouchIDAuthenticationMaximumAllowableReuseDuration`; it reuses a device unlock. [Source](https://developer.apple.com/documentation/localauthentication/lacontext/touchidauthenticationallowablereuseduration.md).
- A custom `LAContext` goes into a keychain query through `kSecUseAuthenticationContext`. The reuse of one evaluation for two enclave operations is not documented. [Source](https://developer.apple.com/documentation/localauthentication/accessing-keychain-items-with-face-id-or-touch-id.md).

#### 2.3.5. Data Protection and backup

- See rows 15 to 18. `Documents` is backed up and can be exposed for file sharing. `ApplicationSupport` is the place for support files. [Source](https://developer.apple.com/documentation/foundation/using-the-file-system-effectively.md).
- Apple scopes `isExcludedFromBackup`: "only useful for excluding cache and other application support files which are not needed in a backup". [Source](https://developer.apple.com/documentation/foundation/urlresourcevalues/isexcludedfrombackup.md).

#### 2.3.6. Enhanced Security, MIE, `arm64e`, `arm64e.x1`

- "Enable Enhanced Security for All Targets" sets `ENABLE_POINTER_AUTHENTICATION` and builds for `arm64e`.
- Hardware memory tagging is enabled under Memory Safety. Xcode then adds the entitlement `com.apple.security.hardened-process.checked-allocations.soft-mode`. Soft mode is disabled with "Enable Soft Mode for Memory Tagging". Other entitlements: `…enable-pure-data`, `…no-tagged-receive`.
- "On devices without hardware memory tagging support, this setting has no effect."
- `arm64e.x1`: entitlement `…enforce-checked-pointer-arithmetic-overflow`; "simulators cannot test this behavior"; the build warns when a target dependency does not enable `HARDWARE_CHECKED_POINTER_ARITHMETIC_SLICE`.
- All four items: [Enabling enhanced security for your app](https://developer.apple.com/documentation/xcode/enabling-enhanced-security-for-your-app.md). Chip list for `arm64e.x1`: [iOS 27 release notes](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes.md).
- Helper extensions: an `AppExtensionPoint` with `EnhancedSecurity()`, the Generic Extension template, the build setting `EX_ENABLE_EXTENSION_POINT_GENERATION`, and `XPCSession` with `Codable` messages. [Source](https://developer.apple.com/documentation/xcode/creating-enhanced-security-helper-extensions.md).
- The Rust target tier (ARCHITECTURE §13.5) is not an Apple claim and was not checked here.

#### 2.3.7. App Attest

- (a) Validation is a list of local checks. See row 22. The root is "Apple's App Attest root certificate". On macOS, an additional `aclBlob` check exists. [Source](https://developer.apple.com/documentation/devicecheck/validating-apps-that-connect-to-your-server.md).
- (b) `attestKey`: "Asks Apple to attest to the validity of a generated cryptographic key." It "accesses a remote Apple server". Offline, it fails with `serverUnavailable`, and the app retries later "using the same key and client data hash". [Source 1](https://developer.apple.com/documentation/devicecheck/dcappattestservice/attestkey(_:clientdatahash:completionhandler:).md), [Source 2](https://developer.apple.com/documentation/devicecheck/establishing-your-app-s-integrity.md).
- (c) `generateAssertion`: the page does not say local or remote. The only server error is defined for attestation. Not verifiable. [Source](https://developer.apple.com/documentation/devicecheck/dcappattestservice/generateassertion(_:clientdatahash:completionhandler:).md).
- (d) A verifier that is not a server: Apple neither permits nor prohibits it in the documentation. The verification inputs are public (root certificate, App ID). The limits are the one-time challenge from the verifier, the network need of the prover, and the missing fraud metric. An assertion `counter` needs state at each verifier.
- The private key is in the Secure Enclave. Apple recommends one key "for each user account on each device". Apps with millions of users must ramp `attestKey` calls. [Source](https://developer.apple.com/documentation/devicecheck/establishing-your-app-s-integrity.md).

#### 2.3.8. Screen capture

- See row 27. `sceneCaptureState` is iOS 17.0+. `userDidTakeScreenshotNotification` is iOS 7.0+.
- A newer API that hides content from capture: none appears in the iOS 27 release notes. Other sources were not searched.

#### 2.3.9. Background and notifications

- Without a provider server, an app cannot send APNs pushes. CloudKit is the exception: Apple's CloudKit server sends the push for a saved `CKSubscription`. Xcode adds the APNs entitlement when CloudKit is enabled. Subscriptions must be created in the development environment and promoted. [Source](https://developer.apple.com/documentation/cloudkit/cksubscription.md).
- The need for an iCloud account on each device and the Apple-only scope of CloudKit were not verified on an Apple page in this research.
- `BGAppRefreshTask` (iOS 13.0+) needs the `fetch` value in `UIBackgroundModes`. Apple gives no schedule guarantee on that page. [Source](https://developer.apple.com/documentation/backgroundtasks/bgapprefreshtask.md).
- Local notifications (`UNUserNotificationCenter`) were not checked.

#### 2.3.10. Core Bluetooth

- Background modes: `bluetooth-central` and `bluetooth-peripheral` in `UIBackgroundModes`. The system wakes a suspended app for Bluetooth events. "Upon being woken up, an app has around 10 seconds to complete a task."
- Background advertising: `CBAdvertisementDataLocalNameKey` is ignored; service UUIDs go to the overflow area; the advertising frequency can decrease.
- Background scanning: `CBCentralManagerScanOptionAllowDuplicatesKey` is ignored; the scan interval increases.
- State preservation and restoration: the system can relaunch the app into the background to handle a Bluetooth event.
- All four items: [Core Bluetooth Background Processing for iOS Apps](https://developer.apple.com/library/archive/documentation/NetworkingInternetWeb/Conceptual/CoreBluetooth_concepts/CoreBluetoothBackgroundProcessingForIOSApps/PerformingTasksWhileYourAppIsInTheBackground.html) (archive document, dated 2013-09-18; no newer Apple text was found).
- `CBL2CAPChannel` (iOS 11.0+): "A live L2CAP connection to a remote device." Apple does not document interoperability with Android. [Source](https://developer.apple.com/documentation/corebluetooth/cbl2capchannel.md).
- iOS 27 release notes, Core Bluetooth: one fix for the Channel Sounding API. No change to background rules. [Source](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes.md).

#### 2.3.11. Wi-Fi Aware

- Framework `WiFiAware`, iOS 26.0+. "Your app can use the Wi-Fi Aware framework to connect with Wi-Fi Aware certified accessories." Pairing: AccessorySetupKit or DeviceDiscoveryUI. Connections use the Network framework. [Source](https://developer.apple.com/documentation/wifiaware.md).
- Supported: iPhone 12 and later; iPad (10th generation), iPad Air (4th generation), iPad Pro 11-inch (3rd generation), iPad Pro 12.9-inch (5th generation), iPad mini (6th generation), and later. Same source.
- Interoperability with Android: no official statement was found. The forum threads [790195](https://developer.apple.com/forums/thread/790195), [800453](https://developer.apple.com/forums/thread/800453), and [801280](https://developer.apple.com/forums/thread/801280) could not be opened. Their content here comes only from search-result summaries.
- The iOS 27 release notes do not mention Wi-Fi Aware.

#### 2.3.12. URL schemes, Universal Links, file types, QR import, share sheet

- See rows 33 to 35.
- iOS 27 UIKit: "Apps built with the latest SDK must adopt the scene-based life cycle or they fail to launch." [Source](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes.md).
- `UIActivityViewController` and `ShareLink` were not checked.

#### 2.3.13. Distribution

- App removal: "App removal requests ask Apple to remove an app from the App Store. These requests can be based on alleged/suspected violations of local law and/or of App Store platform policies." [Source](https://www.apple.com/legal/transparency/).
- Export compliance: an upload to TestFlight or the App Store is an export from the United States. Apple may require a year-end self-classification report for exempt encryption. [Source](https://developer.apple.com/documentation/security/complying-with-encryption-export-regulations.md).
- Alternative distribution: EU and Japan only, from search results. TestFlight and enterprise program limits were not checked.

#### 2.3.14. iOS 27

- The release notes have no CryptoKit, Secure Enclave, Wi-Fi Aware, or local network privacy entry. The new CryptoKit one-time key types appear only in the API reference.
- Relevant entries: Hardware Security (`arm64e.x1`), UIKit deprecations (`canOpenURL:`, scene life cycle), SwiftUI deprecation (`FileDocument`), Trust Insights, Network Security (stricter TLS for system processes such as MDM and software update, not for apps). [Source](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes.md).
- Release date: 2026-09-14, from press reports only. The Apple newsroom page was not opened.

### 2.4. Sources

Opened and read:

- https://developer.apple.com/documentation/cryptokit/secureenclave.md
- https://developer.apple.com/documentation/cryptokit/secureenclave/mldsa87/privatekey.md
- https://developer.apple.com/documentation/cryptokit/secureenclave/mldsa87/privatekey/signature(for:context:).md
- https://developer.apple.com/documentation/cryptokit/secureenclave/mlkem768/privatekey.md
- https://developer.apple.com/documentation/cryptokit/mldsa87/privatekey.md
- https://developer.apple.com/documentation/cryptokit/mlkem768/onetimeprivatekey.md
- https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519.md
- https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519/privatekey.md
- https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519/onetimeprivatekey.md
- https://developer.apple.com/documentation/cryptokit/hpke/ciphersuite.md
- https://developer.apple.com/documentation/cryptokit/enhancing-your-app-s-privacy-and-security-with-quantum-secure-workflows.md
- https://developer.apple.com/documentation/cryptokit/storing-cryptokit-keys-in-the-keychain.md
- https://developer.apple.com/videos/play/wwdc2025/314/
- https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes.md
- https://developer.apple.com/documentation/xcode/enabling-enhanced-security-for-your-app.md
- https://developer.apple.com/documentation/xcode/creating-enhanced-security-helper-extensions.md
- https://developer.apple.com/documentation/devicecheck/establishing-your-app-s-integrity.md
- https://developer.apple.com/documentation/devicecheck/validating-apps-that-connect-to-your-server.md
- https://developer.apple.com/documentation/devicecheck/dcappattestservice/attestkey(_:clientdatahash:completionhandler:).md
- https://developer.apple.com/documentation/devicecheck/dcappattestservice/generateassertion(_:clientdatahash:completionhandler:).md
- https://developer.apple.com/documentation/devicecheck/dcerror-swift.struct/code.md
- https://developer.apple.com/documentation/security/ksecattraccessiblewhenpasscodesetthisdeviceonly.md
- https://developer.apple.com/documentation/security/secaccesscontrolcreateflags/biometrycurrentset.md
- https://developer.apple.com/documentation/security/secaccesscontrolcreateflags/userpresence.md
- https://developer.apple.com/documentation/localauthentication/lacontext/touchidauthenticationallowablereuseduration.md
- https://developer.apple.com/documentation/localauthentication/accessing-keychain-items-with-face-id-or-touch-id.md
- https://developer.apple.com/documentation/foundation/fileprotectiontype/complete.md
- https://developer.apple.com/documentation/uikit/uiapplication/protecteddatawillbecomeunavailablenotification.md
- https://developer.apple.com/documentation/foundation/urlresourcevalues/isexcludedfrombackup.md
- https://developer.apple.com/documentation/foundation/using-the-file-system-effectively.md
- https://developer.apple.com/documentation/uikit/uitraitcollection/scenecapturestate.md
- https://developer.apple.com/documentation/uikit/uiapplication/userdidtakescreenshotnotification.md
- https://developer.apple.com/documentation/wifiaware.md
- https://developer.apple.com/documentation/cloudkit/cksubscription.md
- https://developer.apple.com/documentation/backgroundtasks/bgapprefreshtask.md
- https://developer.apple.com/library/archive/documentation/NetworkingInternetWeb/Conceptual/CoreBluetooth_concepts/CoreBluetoothBackgroundProcessingForIOSApps/PerformingTasksWhileYourAppIsInTheBackground.html
- https://developer.apple.com/documentation/corebluetooth/cbl2capchannel.md
- https://developer.apple.com/documentation/xcode/supporting-associated-domains.md
- https://developer.apple.com/documentation/uniformtypeidentifiers/defining-file-and-data-types-for-your-app.md
- https://developer.apple.com/documentation/visionkit/datascannerviewcontroller.md
- https://developer.apple.com/documentation/vision/vndetectbarcodesrequest.md
- https://developer.apple.com/documentation/security/complying-with-encryption-export-regulations.md
- https://www.apple.com/legal/transparency/

Not opened; known only from search-result titles and summaries:

- https://developer.apple.com/forums/thread/790195 (a direct request returned a bot verification page)
- https://developer.apple.com/forums/thread/800453
- https://developer.apple.com/forums/thread/801280
- https://developer.apple.com/news/?id=074b3wzz
- https://macrumors.com/2026/09/09/apple-announces-ios-27-release-date/
- https://9to5mac.com/2026/09/09/apple-confirms-ios-27-release-date-september-14/
- https://www.macrumors.com/2025/12/17/japan-app-store-feature-updates
- https://heise.de/-10446649

Failed:

- https://developer.apple.com/documentation/cloudkit/ckquerysubscription.md (no response)

## 3. Android platform

Research date: 2026-11-30. Each fact below comes from a page that was fetched on this date, unless the text says "search result only". A "search result only" fact comes from a search summary of a primary page that was not opened separately.

### 3.1. Summary

- **Confirmed:** Android Keystore ML-DSA is as the specification says. ML-DSA-65 and ML-DSA-87 need a TEE with KeyMint version >= 5, `FEATURE_HARDWARE_KEYSTORE >= 500`, and the family name `ML-DSA` selects ML-DSA-65. Google states that this support arrived in Android 17.
- **Confirmed:** `android.crypto.hpke.KemParameterSpec` (API 37) implements only `DHKEM_X25519_HKDF_SHA256`. Google lists post-quantum key encapsulation in KeyMint as a roadmap item, not as a shipped function.
- **Confirmed, with a caveat:** Android Protected Confirmation is **not deprecated** in the API reference (last updated 2026-08-03), in the developer guide (2026-10-28), in the AOSP page (2026-09-30), or in the `ConfirmationPrompt.java` source on AOSP `main`. A search result reports an AOSP change "Deprecate uses of Android Protected Confirmation" that cites a lack of supporting devices, and a later revert. No source gives a list of supported devices.
- **Confirmed:** the Protected Confirmation procedure, the Play Integrity server dependency, the Direct Boot CE/DE semantics, the three backup directions, `FLAG_SECURE`, `HIDE_OVERLAY_WINDOWS`, `isolatedProcess`, and APK Signature Scheme v3.2 agree with the specification.
- **Outdated:** the 16 KB section does not state the current Google Play rule or the tool versions. NDK r28+ aligns to 16 KB by default. Google Play refuses non-compliant updates from 2027-02-01.
- **New:** Android developer verification started on 2026-09-30 in four countries and becomes global in 2027. An APK outside Google Play needs a registered package name, a limited distribution account, or the user "advanced flow". The specification does not mention this.
- **New:** key attestation has two trust anchors since 2026-02-01 (the old RSA root and a new ECDSA P-384 root). Devices that launch with Android 16 support only Remote Key Provisioning, with short-lived certificates whose validity MUST be checked. This has an effect on the stored-evidence check in §14.5.
- **New:** upstream Conscrypt (`master`) contains HPKE KEM identifiers for ML-KEM-768, ML-KEM-1024, and X-Wing, and `ML-KEM` / `XWING` key factories. The platform HPKE API does not document them.
- **New:** Android 15+ has `View.setContentSensitivity`, and Android 14 (API level 34) has `accessibilityDataSensitive` (the first is a search result only; the API level of the second was corrected on 2026-12-04). The APK v3.2 hybrid needs a new classical key. Android 17 adds the `ACCESS_LOCAL_NETWORK` runtime permission.
- **Not verifiable in this run:** ML-DSA in StrongBox, ML-DSA for a confirmation key, the Protected Confirmation device list, Rust-specific MTE and 16 KB guidance, BLE interoperability with iOS Core Bluetooth, background advertising limits, Nearby Connections on iOS, and intent filters for a custom file extension.

### 3.2. Findings

| # | Claim in the specification (file §) | Verdict | Evidence | Proposed action |
| --- | --- | --- | --- | --- |
| 1 | `AndroidKeyStore` supports ML-DSA-65 and ML-DSA-87 on devices with TEE KeyMint version 5 or higher; indicator `FEATURE_HARDWARE_KEYSTORE >= 500` (ARCHITECTURE §14.1) | Confirmed | "ML-DSA support is only available on devices with a Trusted Execution Environment running KeyMint version >= 5. Support can be determined by checking that `PackageManager.FEATURE_HARDWARE_KEYSTORE` has a value `>= 500`." [KeyGenParameterSpec](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec) | None. |
| 2 | The family name `ML-DSA` selects 65; the profile MUST request 87 (ARCHITECTURE §14.1) | Confirmed | The algorithm name must be `"ML-DSA"` or `"ML-DSA-65"` for `NamedParameterSpec.ML_DSA_65`, and `"ML-DSA-87"` for `ML_DSA_87`. The example for 87 uses `KeyProperties.KEY_ALGORITHM_ML_DSA_87`. [KeyGenParameterSpec](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec) | Name the constant `KEY_ALGORITHM_ML_DSA_87` and `NamedParameterSpec.ML_DSA_87` in §14.1. |
| 3 | StrongBox does not mean PQC support; ML-DSA can be in the TEE only (ARCHITECTURE §14.1; CRYPTOGRAPHY §4.3) | Confirmed (StrongBox ML-DSA: Not verifiable) | The reference names only the TEE. The KeyMint HAL text on AOSP `main` lists StrongBox requirements for RSA, P-256, AES, and HMAC, and no ML-DSA. [KeyGenParameterSpec](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec), [IKeyMintDevice.aidl](https://android.googlesource.com/platform/hardware/interfaces/+/refs/heads/main/security/keymint/aidl/android/hardware/security/keymint/IKeyMintDevice.aidl) | Keep. The device test in §17.4 stays necessary. |
| 4 | ML-DSA in Keystore is a property of Android 17 (ARCHITECTURE §14 title) | Confirmed | "Android 17 updates Android Keystore to natively support ML-DSA ... The SDK exposes both ML-DSA-65, and ML-DSA-87". [Google security blog](https://blog.google/security/security-for-the-quantum-era-implementing-post-quantum-cryptography-in-android/) | None. |
| 5 | The reviewed APIs do not confirm hardware ML-KEM in Android 17 (ARCHITECTURE §14.2) | Confirmed | "Our roadmap further integrates post-quantum key encapsulation into KeyMint, Key Attestation and Remote Key Provisioning." This is a roadmap statement. [Google security blog](https://blog.google/security/security-for-the-quantum-era-implementing-post-quantum-cryptography-in-android/) | Add the blog as the source of the roadmap statement. |
| 6 | `KemParameterSpec` states only `DHKEM_X25519_HKDF_SHA256` (ARCHITECTURE §14.2) | Confirmed | "Note that currently only `DHKEM_X25519_HKDF_SHA256` is implemented." The class is API 37. It also declares `DHKEM_P256_HKDF_SHA256`, `DHKEM_P384_HKDF_SHA384`, and `DHKEM_P521_HKDF_SHA256`. No ML-KEM or X-Wing field exists. [KemParameterSpec](https://developer.android.com/reference/android/crypto/hpke/KemParameterSpec) | None. |
| 7 | A portable X-Wing provider in Rust is necessary until a native API is confirmed (ARCHITECTURE §14.2) | New information | Upstream Conscrypt `master` defines `KEM_MLKEM_768 = 0x0041`, `KEM_MLKEM_1024 = 0x0042`, and `KEM_XWING = 0x647a` in [HpkeSuite.java](https://github.com/google/conscrypt/blob/master/common/src/main/java/org/conscrypt/HpkeSuite.java), and lists `ML-KEM`, `ML-KEM-768`, `ML-KEM-1024`, and `XWING` for `KeyFactory` and `KeyPairGenerator` in [CAPABILITIES.md](https://github.com/google/conscrypt/blob/master/CAPABILITIES.md). It was not verified that the Android 17 platform module exposes them. | Keep the Rust provider. Add a note that a software X-Wing exists upstream in Conscrypt, and that it is not a hardware key. Check the X-Wing draft version before any use. |
| 8 | `setUserAuthenticationRequired(true)` and `setUserAuthenticationParameters(0, ...)` give auth-per-use (ARCHITECTURE §14.3) | Confirmed | `timeout`: "duration in seconds or 0 if user authentication must take place for every use of the key". Types: `AUTH_BIOMETRIC_STRONG`, `AUTH_DEVICE_CREDENTIAL`. API 30. [KeyGenParameterSpec.Builder](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder) | None. |
| 9 | One `CryptoObject` is not a permission for two keys (ARCHITECTURE §14.3) | Confirmed | Each constructor takes one operation object: `Signature`, `Cipher`, `Mac`, `KeyAgreement`, `PresentationSession`, or one `long operationHandle` (API 35). [BiometricPrompt.CryptoObject](https://developer.android.com/reference/android/hardware/biometrics/BiometricPrompt.CryptoObject) | Keep the device test. No document states that an ML-DSA `Signature` works in a `CryptoObject`; the test MUST cover it. |
| 10 | `setUnlockedDeviceRequired(true)` is an additional condition (ARCHITECTURE §14.3) | Confirmed | It is "related to but distinct from `setUserAuthenticationRequired(true)`". Public key operations are not restricted. The reference warns of bugs in Android 12 to 14. [KeyGenParameterSpec.Builder](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder) | None. API 37+ is above the versions with the bugs. |
| 11 | Explicit behavior on a biometric change and on lock removal (ARCHITECTURE §14.3) | Confirmed | A key is "irreversibly invalidated once the secure lock screen is disabled". An auth-per-use key is also invalidated when a new biometric is enrolled, unless `setInvalidatedByBiometricEnrollment(false)` is used or `AUTH_DEVICE_CREDENTIAL` is allowed. [KeyGenParameterSpec.Builder](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder) | Name `setInvalidatedByBiometricEnrollment` in §14.3. |
| 12 | `setMaxUsageCount()` has hardware enforcement only with the related capabilities (ARCHITECTURE §14.3) | Confirmed | "Some secure hardware may not support this feature at all, in which case it will be enforced in software". The flags are `FEATURE_KEYSTORE_SINGLE_USE_KEY` and `FEATURE_KEYSTORE_LIMITED_USE_KEY`. API 31. [KeyGenParameterSpec.Builder](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder) | Name the two feature flags. |
| 13 | Protected Confirmation is available on a supported device (ARCHITECTURE §14.4) | Confirmed (device list: Not verifiable) | No deprecation note is on [ConfirmationPrompt](https://developer.android.com/reference/android/security/ConfirmationPrompt) (updated 2026-08-03), on the [developer guide](https://developer.android.com/privacy-and-security/security-android-protected-confirmation) (2026-10-28), or on the [AOSP page](https://source.android.com/docs/security/features/protected-confirmation) (2026-09-30). [ConfirmationPrompt.java on `main`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/security/ConfirmationPrompt.java) has no `@deprecated` text. The documents say "supported devices running Android 9 (API level 28) or higher" and give no list. | Keep as optional. Add the risk in finding 14. |
| 14 | (not in the specification) Deprecation risk of Protected Confirmation | New information | Search result only: an AOSP change marked the `ConfirmationPrompt` APIs as deprecated ("Given the lack of devices supporting the feature, it is deprecated"), and a later change "Revert 'Deprecate uses of Android Protected Confirmation'" was merged into `main`. The search found these in a [mirror of frameworks/base](https://gitlab.e.foundation/e/os/android_frameworks_base/-/commit/9d8db140d472526a6a2b2bebd510441592f824c8). The commit pages were not opened. The AOSP history page returned HTTP 403. | Record in §19 that the feature has low device coverage and that a deprecation was tried. `ConfirmationPrompt.isSupported()` MUST gate the feature. Do not make a policy depend on it. |
| 15 | The key signs the system CBOR `dataThatWasConfirmed`; `extraData` is not shown; the verifier matches `promptText` (ARCHITECTURE §14.4) | Confirmed | "The `dataThatWasConfirmed` BLOB is a CBOR data structure". The key "can only be used to sign data that's returned in the `dataThatWasConfirmed` parameter". "Android Protected Confirmation doesn't render the extra data". [Developer guide](https://developer.android.com/privacy-and-security/security-android-protected-confirmation) | None. |
| 16 | The key and its attestation certificate are enrolled with the relying party; the challenge is set at key generation; the relying party can be the contact device (ARCHITECTURE §14.4; CRYPTOGRAPHY §4.5, §6) | Confirmed | Step 1 calls `setAttestationChallenge()` with "a suitable challenge value provided by the relying party". Step 2 enrolls the key and the attestation certificate. [Developer guide](https://developer.android.com/privacy-and-security/security-android-protected-confirmation). "The Relying Party is typically an external device (for example connected via Bluetooth) or application server." [ConfirmationPrompt](https://developer.android.com/reference/android/security/ConfirmationPrompt) | The documents expect a challenge from the relying party. The open decision in §19 stays. |
| 17 | The verifier checks the attestation, `TRUSTED_CONFIRMATION_REQUIRED`, the signature, and freshness (ARCHITECTURE §14.4) | Confirmed | The four relying party steps are in the [developer guide](https://developer.android.com/privacy-and-security/security-android-protected-confirmation). The reference recommends the same string generator on the two sides and "a simple string comparison". [ConfirmationPrompt](https://developer.android.com/reference/android/security/ConfirmationPrompt) | Add the string comparison rule to check 4. |
| 18 | ML-DSA support for the confirmation key cannot be assumed (ARCHITECTURE §14.4) | Not verifiable | No fetched page states which algorithms a confirmation key can use. The guide mentions RSA keys in its purpose check. [Developer guide](https://developer.android.com/privacy-and-security/security-android-protected-confirmation) | Keep the conservative text. |
| 19 | The verifier checks the challenge, the chain to a permitted root, revocation, key parameters, security level, boot state, and application binding (ARCHITECTURE §14.5) | Confirmed | The fields `attestationChallenge`, `attestationSecurityLevel`, `RootOfTrust.verifiedBootState`, `deviceLocked`, and `attestationApplicationId` are in the [AOSP schema](https://source.android.com/docs/security/features/keystore/attestation). The chain and revocation checks are in the [developer guide](https://developer.android.com/privacy-and-security/security-key-attestation). | None. |
| 20 | "Permitted root" (ARCHITECTURE §14.5) | Outdated (not specific) | Two root certificates are trust anchors. The new ECDSA P-384 root "will begin signing attestation certificate chains on February 1, 2026". The set is available as JSON at `https://android.googleapis.com/attestation/root`. [Developer guide](https://developer.android.com/privacy-and-security/security-key-attestation) | State that the Rust verifier pins the two Google roots. Define how a root set update reaches the application without a server (application update). |
| 21 | The extension is not searched only in the leaf; first trusted occurrence from the root (ARCHITECTURE §14.5) | Confirmed | "Find the nearest certificate to the root that contains the key attestation certificate extension. If the provisioning information certificate extension was present, the key attestation certificate extension must be in the immediately subsequent certificate." [Developer guide](https://developer.android.com/privacy-and-security/security-key-attestation) | Add the rule about the provisioning information extension (OID `1.3.6.1.4.1.11129.2.1.30`, CBOR). |
| 22 | The device stores revocation data with its date (ARCHITECTURE §14.5) | Confirmed, with new information | The list is at `https://android.googleapis.com/attestation/status`. It is JSON. "The `Cache-Control` header in the HTTP response determines how often to check for updates". [Developer guide](https://developer.android.com/privacy-and-security/security-key-attestation) | Name the URL and the `Cache-Control` rule. |
| 23 | A check of evidence that was stored earlier is possible (ARCHITECTURE §14.5) | New information | "For devices that launch with Android 16, the system supports only RKP." It is "critical ... to ensure that Remote Key Provisioning (RKP) certificates continue to have their validity period checked." Factory-key certificates of devices before 2021 are expired and stay trusted unless revoked. [Developer guide](https://developer.android.com/privacy-and-security/security-key-attestation) | Define the reference time of the validity check. A stored RKP chain expires soon. The verifier MUST check validity at the time of receipt and MUST show the age of the evidence. |
| 24 | An ML-DSA application key does not make a classical chain post-quantum (ARCHITECTURE §14.5) | Confirmed, with new information | "The attestation key might use a different algorithm than the key being attested." `mlDsaVariant` (tag 11) is in attestation version >= 500. [AOSP attestation](https://source.android.com/docs/security/features/keystore/attestation). The new root is ECDSA P-384. Android 17 "begins the transition of Remote Attestation to a fully PQC-compliant architecture". [Google security blog](https://blog.google/security/security-for-the-quantum-era-implementing-post-quantum-cryptography-in-android/) | Keep. Add that the verifier reads `mlDsaVariant` and accepts attestation version 500. Record the PQC chain migration as a future change. |
| 25 | The contact device does the verification in the Rust core (ARCHITECTURE §14.5) | New information | The guide says: "Send the certificates to a separate server that you trust for validation." It recommends the [Kotlin verification library](https://github.com/android/keyattestation), which "covers edge cases that are often missed by custom verifiers". [Developer guide](https://developer.android.com/privacy-and-security/security-key-attestation) | Record that a custom Rust verifier is against the recommendation. Use the test cases of the Kotlin library as vectors. |
| 26 | Play Integrity needs a backend and a Google server (ARCHITECTURE §14.6) | Confirmed | Standard: "you must decrypt the integrity token on Google's servers". The comparison table says "Decrypt and verify token client-side": not possible for the two request types. A local decryption exists only for classic requests "within your own secure server environment". [Standard request](https://developer.android.com/google/play/integrity/standard), [Classic request](https://developer.android.com/google/play/integrity/classic) | None. |
| 27 | CE storage is available after the first unlock until a restart; a relock does not close it (ARCHITECTURE §14.7) | Confirmed | "Credential encrypted storage is available after the user has successfully unlocked the device and until the user restarts the device. If the user enables the lock screen after unlocking the device, credential encrypted storage remains available." [Direct Boot](https://developer.android.com/privacy-and-security/direct-boot) | None. |
| 28 | Separate directions `cloud-backup`, `device-transfer`, `cross-platform-transfer platform="ios"`; `noBackupFilesDir` (ARCHITECTURE §14.8) | Confirmed | The three elements are in `<data-extraction-rules>`. `<cross-platform-transfer>` exists "Starting from Android 16 QPR2 (API level 36.1)"; "The only supported value is `ios`." Files in `getNoBackupFilesDir()` "are always excluded even if you try to include them". [Auto Backup](https://developer.android.com/identity/data/autobackup) | Add the API level 36.1, the child element `<platform-specific-params bundleId teamId contentVersion>`, and the flag `FLAG_CROSS_PLATFORM_TRANSFER_IOS`. |
| 29 | A missing section can enable data transfer by default (ARCHITECTURE §14.8) | Not verifiable | The fetched page says "By default, the system backs up almost all app data". It does not state the default of a missing `<cross-platform-transfer>` section. It states that `allowBackup="false"` does not disable device-to-device transfers on some devices. [Auto Backup](https://developer.android.com/identity/data/autobackup) | Verify on a device. Keep explicit exclusion in each section. |
| 30 | `FLAG_SECURE` and `HIDE_OVERLAY_WINDOWS` are different mechanisms (ARCHITECTURE §14.9) | Confirmed | `FLAG_SECURE` blocks screenshots and non-secure displays. `HIDE_OVERLAY_WINDOWS` is an Android 12 permission that removes application overlays. [Secure activities](https://developer.android.com/security/fraud-prevention/activities) | None. |
| 31 | (not in the specification) Newer screen and accessibility protection | New information | `View.setContentSensitivity` hides a view during screen sharing (search result only; Android 15, [View](https://developer.android.com/reference/android/view/View)). `accessibilityDataSensitive` denies a view to a service that is not declared with `isAccessibilityTool=true` (API level 34, [View](https://developer.android.com/reference/android/view/View#setAccessibilityDataSensitive(int)), corrected on 2026-12-04 from Android 16; [Android Developers Blog](https://android-developers.googleblog.com/2025/12/enhancing-android-security-stop-malware.html)). Android 17 lists Advanced Protection Mode. [Android 17 features](https://developer.android.com/about/versions/17/features) | Add the two APIs to §14.9 as candidates. `accessibilityDataSensitive` agrees with the rule that assistive tools stay usable. |
| 32 | A service with `isolatedProcess="true"` has no vault access (ARCHITECTURE §14.10) | Confirmed | The service "runs under a special process that is isolated from the rest of the system and has no permissions of its own. The only communication with it is through the Service API". [Service element](https://developer.android.com/guide/topics/manifest/service-element) | None. |
| 33 | MTE: a manifest setting does not instrument the full Rust stack; `sync` is for diagnostics (ARCHITECTURE §14.10) | Confirmed (Rust: Not verifiable) | `android:memtagMode=(off|default|sync|async)`. "MTE is disabled by default." SYNC is "more suited for development", ASYNC for released apps. Stack tagging needs compiler flags (`-fsanitize=memtag`). The known devices are Pixel 8 to Pixel 10a. The page does not mention Rust. [Arm MTE](https://developer.android.com/ndk/guides/arm-mte) | Add the device list as the test scope. Rust stack tagging needs a separate source. |
| 34 | Android 17 / API 37 introduces APK Signature Scheme v3.2 with a hybrid signature (ARCHITECTURE §14.11) | Confirmed, with new information | "Android 17 (API level 37) introduces APK Signature Scheme v3.2". PQC algorithms: ML-DSA-65, ML-DSA-87. The block (ID `0x70e1c89f`) has exactly two signers, one classical and one PQC. A v3.0 or v3.1 block with one classical key stays mandatory. [APK v3.2](https://source.android.com/docs/security/features/apksigning/v3-2). "You cannot reuse your pre-hybrid classical signing key." [Android 17 features](https://developer.android.com/about/versions/17/features) | Add: the hybrid needs a new classical key, the old key keeps `ROLLBACK` at first, and the v3.0/v3.1 block stays. |
| 35 | All `.so` files are verified for the 16 KB page size (ARCHITECTURE §14.11) | Outdated (incomplete) | Apps that target Android 15+ must support 16 KB pages on Google Play. "Starting February 1, 2027, if your app updates don't support 16 KB memory page sizes, you won't be able to release these updates." "NDK version r28 and higher compile 16 KB-aligned by default." AGP 8.5.1+ packages correctly. A 16 KB device runs a 4 KB library in a backcompat mode with a warning. [16 KB pages](https://developer.android.com/guide/practices/page-sizes) | State NDK r28+ as the minimum, the Play date, and `check_elf_alignment.sh` as the release check. The page has no Rust text; the Rust linker flags need a test. |
| 36 | (not in the specification) Android developer verification | New information | 2026-09-30: protections begin in Brazil, Indonesia, Singapore, and Thailand on certified devices with Android 8+. 2027: global. Apps outside Google Play are registered in the Android Developer Console. A limited distribution account permits up to 20 devices without an ID. An "advanced flow" with a 24-hour waiting period lets a user install an unregistered app. ADB installs do not change. [Developer verification](https://developer.android.com/developer-verification), [FAQ](https://developer.android.com/developer-verification/guides/faq) | Add a paragraph to §14.11. A distribution outside Google Play needs a verified developer identity and a registered package name. This is a publisher identity, not a user account, but it is a dependency on a Google service. |
| 37 | Bluetooth LE is the primary radio channel, also between iOS and Android (ARCHITECTURE §8.2, §8.4) | Confirmed for the Android API (interoperability: Not verifiable) | `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, and `BLUETOOTH_CONNECT` are runtime permissions. `neverForLocation` removes the location requirement and filters some beacons. [Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions). `createL2capChannel(int psm)` and `createInsecureL2capChannel(int psm)` open an LE connection-oriented channel. [BluetoothDevice](https://developer.android.com/reference/android/bluetooth/BluetoothDevice) | Name the permissions and the L2CAP CoC API in the profile decision. No Android source for iOS interoperability was found; the device test in §17.4 stays the evidence. |
| 38 | Bluetooth LE transfer also in the background (ARCHITECTURE §17.4) | Confirmed, with new information | A background connection needs a foreground service of type `connectedDevice`, or `startScan()` with a `PendingIntent`, which wakes the process when a matching device advertises, or the companion device presence API. Foreground service start restrictions apply from Android 12. [BLE background](https://developer.android.com/develop/connectivity/bluetooth/ble/background) | Use these three mechanisms in the open decision in §19. Background advertising limits were not found. |
| 39 | Wi-Fi Aware is not in the first version; the iOS to Android data path is not reliable (ARCHITECTURE §8.4) | Not verifiable | Android: Wi-Fi Aware is in Android 8.0+, needs `FEATURE_WIFI_AWARE` and `NEARBY_WIFI_DEVICES`, and can be unavailable. [Wi-Fi Aware](https://developer.android.com/develop/connectivity/wifi/wifi-aware). Search result only: Apple developer forum threads still report pairing and discovery failures between Android and iOS. [Apple forum thread](https://developer.apple.com/forums/thread/790195). No Google or Wi-Fi Alliance statement was found. | Keep the exclusion. |
| 40 | Quick Share interoperability with AirDrop covers a limited list of Android models (ARCHITECTURE §8.4) | Confirmed, list updated | The list is: Samsung Galaxy S24, S25, and S26 series, Z Flip6/7, Z Fold6/7, Z TriFold; Pixel 8a, Pixel 9 series, Pixel 10 series; Xiaomi 17T Pro; OnePlus 15; OPPO Find X9 series and Find N6; HONOR Magic V6; vivo X300 Ultra. More models are "Coming Soon". [Quick Share with iPhone](https://www.android.com/intl/en_ie/quick-share/with-iphone/) | Keep the text. The list is longer than at the date of the document. |
| 41 | (not in the specification) Nearby Connections as a channel | Not verifiable | Nearby Connections is offline peer-to-peer over Bluetooth, BLE, and Wi-Fi. The page refers to the "Google Play services Nearby SDK". The fetched page does not state iOS support. [Nearby Connections](https://developers.google.com/nearby/connections/overview) | Do not add. It depends on Google Play services. |
| 42 | Pact sends no push notifications (ARCHITECTURE §16.1, §16.3) | Confirmed | FCM needs "Your app server or other trusted server environment" that stores "server authorization credentials". [FCM server environment](https://firebase.google.com/docs/cloud-messaging/server-environment) | None. A local wake-up path exists: BLE `startScan()` with a `PendingIntent` (finding 38). |
| 43 | App Links are not required, because they need a domain (ARCHITECTURE §8.3) | Confirmed | App Links use an `assetlinks.json` file "that you host on your website or domain". They work "on devices with Google services installed". User-managed deep links work on all devices. [About App Links](https://developer.android.com/training/app-links/about) | None. |
| 44 | Pact opens a capsule through the file type association (ARCHITECTURE §8.3) | Not verifiable | No page about intent filters for a custom file extension was fetched. | Verify `pathSuffix` or MIME type matching for `content://` URIs on a device. |
| 45 | Pact reads QR codes from the photo library (ARCHITECTURE §8.3) | Confirmed for ML Kit | `InputImage.fromFilePath(context, uri)` reads an image from a URI. The bundled library `com.google.mlkit:barcode-scanning:17.3.0` adds about 2.4 MB and does not download a model. The unbundled library downloads the model through Google Play services. [ML Kit barcode scanning](https://developers.google.com/ml-kit/vision/barcode-scanning/android) | The bundled variant has no runtime service dependency. A new dependency needs the approval of the user. ZXing and multi-code images were not verified. |
| 46 | Target: Android 17 / API 37+ (ARCHITECTURE §14; CRYPTOGRAPHY header) | Confirmed | API level 37 is in the [APK v3.2 page](https://source.android.com/docs/security/features/apksigning/v3-2). Platform Stability came with Beta 3 (March 2026). [Release notes](https://developer.android.com/about/versions/17/release-notes). Search result only: the post "Android 17 is here" has the date 2026-06-16. [Android Developers Blog](https://android-developers.googleblog.com/2026/06/Android-17.html) | None. |
| 47 | Same local network as a possible later channel (ARCHITECTURE §8.4) | New information | "Android 17 introduces the `ACCESS_LOCAL_NETWORK` runtime permission" for apps that target API 37. It is in the `NEARBY_DEVICES` group. [Behavior changes](https://developer.android.com/about/versions/17/behavior-changes-17) | Record the permission for the later channel. |

### 3.3. Details

#### 3.3.1. Android Keystore ML-DSA

- Algorithm names: `ML-DSA` (equal to `ML-DSA-65`), `ML-DSA-65`, `ML-DSA-87`. Constants: `KeyProperties.KEY_ALGORITHM_ML_DSA`, `KEY_ALGORITHM_ML_DSA_65`, `KEY_ALGORITHM_ML_DSA_87`. Parameter specs: `NamedParameterSpec.ML_DSA_65`, `NamedParameterSpec.ML_DSA_87`. [KeyGenParameterSpec](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec)
- The digest and the `AlgorithmParameterSpec` are optional. `KeyProperties.DIGEST_NONE` can be set. The `Signature` name is `"ML-DSA"` or the exact variant name. [KeyGenParameterSpec](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec)
- Requirement: a TEE with KeyMint version >= 5, and `PackageManager.FEATURE_HARDWARE_KEYSTORE >= 500`. [KeyGenParameterSpec](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec)
- Attestation version 500 is KeyMint version 5.0. The authorization list has `mlDsaVariant` (`Tag::ML_DSA_VARIANT`, tag ID 11) from attestation version 500. [AOSP attestation](https://source.android.com/docs/security/features/keystore/attestation)
- Release: Google states that Android 17 added ML-DSA to Android Keystore. [Google security blog](https://blog.google/security/security-for-the-quantum-era-implementing-post-quantum-cryptography-in-android/)
- StrongBox: no fetched page states ML-DSA support in StrongBox. The StrongBox requirements in the HAL text on AOSP `main` cover RSA 2048, P-256, AES, and HMAC. `Algorithm.aidl` on `main` lists only RSA, EC, AES, TRIPLE_DES, and HMAC, so `main` did not show the KeyMint 5 ML-DSA definitions on the fetch date. [IKeyMintDevice.aidl](https://android.googlesource.com/platform/hardware/interfaces/+/refs/heads/main/security/keymint/aidl/android/hardware/security/keymint/IKeyMintDevice.aidl), [Algorithm.aidl](https://android.googlesource.com/platform/hardware/interfaces/+/refs/heads/main/security/keymint/aidl/android/hardware/security/keymint/Algorithm.aidl)
- ML-KEM in Keystore: not shipped. It is a roadmap item. [Google security blog](https://blog.google/security/security-for-the-quantum-era-implementing-post-quantum-cryptography-in-android/)
- The [Keystore guide](https://developer.android.com/privacy-and-security/keystore) was fetched. A search of its text found no ML-DSA or ML-KEM section.

#### 3.3.2. HPKE and X-Wing

- `android.crypto.hpke.KemParameterSpec` is API 37. Fields: `DHKEM_P256_HKDF_SHA256`, `DHKEM_P384_HKDF_SHA384`, `DHKEM_P521_HKDF_SHA256` (the name as the page shows it), `DHKEM_X25519_HKDF_SHA256`. Only the X25519 KEM is implemented. [KemParameterSpec](https://developer.android.com/reference/android/crypto/hpke/KemParameterSpec)
- Upstream Conscrypt `master`: `HpkeSuite` has `KEM_MLKEM_768` (0x0041), `KEM_MLKEM_1024` (0x0042), and `KEM_XWING` (0x647a, `nEnc` 1120, `nPk` 1216). [HpkeSuite.java](https://github.com/google/conscrypt/blob/master/common/src/main/java/org/conscrypt/HpkeSuite.java)
- Upstream Conscrypt `master`: `KeyFactory` and `KeyPairGenerator` list `ML-KEM`, `ML-KEM-768`, `ML-KEM-1024`, and `XWING`. The TLS named groups include `X25519MLKEM768` and `MLKEM1024`. [CAPABILITIES.md](https://github.com/google/conscrypt/blob/master/CAPABILITIES.md)
- Not verified: which Conscrypt version is in the Android 17 platform module, and which X-Wing draft the code implements. A Conscrypt key is a software key in the application process.

#### 3.3.3. Biometric authorization

- `setUserAuthenticationParameters(int timeout, int type)`: API 30. `timeout` 0 means authentication for each use. [KeyGenParameterSpec.Builder](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder)
- Auth-per-use needs a `CryptoObject`: the application initializes the operation, wraps it, and calls `BiometricPrompt.authenticate`. [KeyGenParameterSpec.Builder](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder)
- `BiometricPrompt.CryptoObject` supports `Signature`, `Cipher`, `Mac`, `IdentityCredential` (deprecated in API 33), `PresentationSession`, and `KeyAgreement`. `CryptoObject(long operationHandle)` and `getOperationHandle()` are API 35. One object holds one operation. [BiometricPrompt.CryptoObject](https://developer.android.com/reference/android/hardware/biometrics/BiometricPrompt.CryptoObject)
- No fetched page states that an ML-DSA `Signature` is accepted. The constructor takes a `java.security.Signature`, so the API shape permits it. A device test is necessary.
- `setUnlockedDeviceRequired`: API 28. It follows `KeyguardManager.isDeviceLocked()`. [KeyGenParameterSpec.Builder](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder)
- `setMaxUsageCount`: API 31. An exhausted key throws `KeyPermanentlyInvalidatedException` and is deleted. Hardware enforcement depends on `FEATURE_KEYSTORE_SINGLE_USE_KEY` and `FEATURE_KEYSTORE_LIMITED_USE_KEY`. [KeyGenParameterSpec.Builder](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder)

#### 3.3.4. Android Protected Confirmation

- Status: `ConfirmationPrompt` is "Added in API level 28". The reference page has no deprecation note. Page date: 2026-08-03. [ConfirmationPrompt](https://developer.android.com/reference/android/security/ConfirmationPrompt)
- `setUserConfirmationRequired(boolean)` is "Added in API level 28" and has no deprecation note. [KeyGenParameterSpec.Builder](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder)
- The developer guide has no deprecation note. Page date: 2026-10-28. [Developer guide](https://developer.android.com/privacy-and-security/security-android-protected-confirmation)
- The AOSP page has no deprecation note. Page date: 2026-09-30. [AOSP Protected Confirmation](https://source.android.com/docs/security/features/protected-confirmation)
- The source file on AOSP `main` has no `deprecat` text. [ConfirmationPrompt.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/security/ConfirmationPrompt.java)
- Search result only: a change deprecated the APIs with the reason "Given the lack of devices supporting the feature", and a later change reverted it. The commit pages in the [mirror](https://gitlab.e.foundation/e/os/android_frameworks_base/-/commit/9d8db140d472526a6a2b2bebd510441592f824c8) were not opened. The log page of `android.googlesource.com` returned HTTP 403, so the history was not verified in AOSP.
- Device support: the feature needs "dedicated hardware-support and may not always be available". `ConfirmationPrompt.isSupported(Context)` gives the answer. No fetched page lists devices. [ConfirmationPrompt](https://developer.android.com/reference/android/security/ConfirmationPrompt)
- Procedure: generate the key with `setUserConfirmationRequired(true)` and `setAttestationChallenge()`; enroll the key and the attestation certificate; get `extraData` with a nonce from the relying party; show `promptText`; sign `dataThatWasConfirmed`; the relying party checks the signature, the chain, `TRUSTED_CONFIRMATION_REQUIRED`, `extraData`, and `promptText`. [Developer guide](https://developer.android.com/privacy-and-security/security-android-protected-confirmation)
- "It is vital to check the `promptText` because this is the only part that the user has approved." [ConfirmationPrompt](https://developer.android.com/reference/android/security/ConfirmationPrompt)
- The trusted side is in the TEE: a KeyMint extension (`Tag::TRUSTED_CONFIRMATION_REQUIRED`) and the ConfirmationUI application. [AOSP Protected Confirmation](https://source.android.com/docs/security/features/protected-confirmation)

#### 3.3.5. Key attestation

- Steps: get the chain with `KeyStore.getCertificateChain()`; verify each signature; verify that the root is a Google root; check each certificate against the revocation list; find the extension in the certificate nearest to the root; compare the extension data with the expected values. [Developer guide](https://developer.android.com/privacy-and-security/security-key-attestation)
- Roots: two trust anchors. The new ECDSA P-384 root (subject "Key Attestation CA1") signs chains from 2026-02-01. The older root has the subject `SERIALNUMBER=f92009e853b6b045`. The JSON set is at `https://android.googleapis.com/attestation/root`. [Developer guide](https://developer.android.com/privacy-and-security/security-key-attestation)
- Remote Key Provisioning: optional in Android 15, the only mechanism for devices that launch with Android 16. RKP certificates are short-lived, and the verifier MUST check their validity period. Expired certificates of factory keys (devices before 2021) stay trusted unless revoked. [Developer guide](https://developer.android.com/privacy-and-security/security-key-attestation)
- Revocation: `https://android.googleapis.com/attestation/status`, JSON (JSON Schema draft 07), refresh by the `Cache-Control` header. [Developer guide](https://developer.android.com/privacy-and-security/security-key-attestation)
- Extension OIDs: key attestation `1.3.6.1.4.1.11129.2.1.17` (ASN.1), provisioning information `1.3.6.1.4.1.11129.2.1.30` (CBOR map with `certs_issued`, `validated_attested_entity`, and optional `is_lost_device`). [AOSP attestation](https://source.android.com/docs/security/features/keystore/attestation)
- The challenge "should be at least 16 bytes and should also be a nonce". [AOSP attestation](https://source.android.com/docs/security/features/keystore/attestation)
- Chain algorithm: the certificate signature is "ECDSA for EC keys, RSA for RSA keys", and the attestation key can use a different algorithm than the attested key. [AOSP attestation](https://source.android.com/docs/security/features/keystore/attestation)
- PQC migration: Android 17 begins the update of the KeyMint certificate chains to quantum-resistant algorithms. No date for a PQC root was found. [Google security blog](https://blog.google/security/security-for-the-quantum-era-implementing-post-quantum-cryptography-in-android/)
- Google recommends its [Kotlin verification library](https://github.com/android/keyattestation). [Developer guide](https://developer.android.com/privacy-and-security/security-key-attestation)

#### 3.3.6. Play Integrity

- Standard request: the application sends the token to its backend, and the backend calls `playintegrity.googleapis.com/v1/PACKAGE_NAME:decodeIntegrityToken` with a service account. [Standard request](https://developer.android.com/google/play/integrity/standard)
- Classic request: decryption on a Google server is recommended. A local decryption with keys from the Play Console is possible only in a "secure server environment". Client-side decryption is not supported for the two request types. [Classic request](https://developer.android.com/google/play/integrity/classic)
- No documented on-device verification exists in the fetched pages.

#### 3.3.7. Storage and backup

- Direct Boot: DE storage is available after a verified boot. CE storage is available after the first unlock and stays available after a relock. [Direct Boot](https://developer.android.com/privacy-and-security/direct-boot)
- Auto Backup: up to 25 MB for each application; end-to-end encrypted with the lock screen secret on Android 9+. [Auto Backup](https://developer.android.com/identity/data/autobackup)
- `<data-extraction-rules>` has `<cloud-backup [disableIfNoEncryptionCapabilities]>`, `<device-transfer>`, and `<cross-platform-transfer platform="ios">` with `<platform-specific-params bundleId teamId contentVersion>`. Cross-platform transfer starts with Android 16 QPR2 (API level 36.1). [Auto Backup](https://developer.android.com/identity/data/autobackup)
- `BackupAgent` gets `FLAG_CROSS_PLATFORM_TRANSFER_IOS` in `transportFlags` and a new `onRestoreFile(FullRestoreDataInput)` overload. [Auto Backup](https://developer.android.com/identity/data/autobackup)
- `getCacheDir()`, `getCodeCacheDir()`, and `getNoBackupFilesDir()` are always excluded. [Auto Backup](https://developer.android.com/identity/data/autobackup)
- On some devices, `android:allowBackup="false"` does not disable device-to-device transfer for apps that target API 31+. [Auto Backup](https://developer.android.com/identity/data/autobackup)

#### 3.3.8. Screen protection

- `FLAG_SECURE`: no screenshots, no display on a non-secure display. On Android 11 and lower it is reliable on about 70% of devices. [Secure activities](https://developer.android.com/security/fraud-prevention/activities)
- `HIDE_OVERLAY_WINDOWS`: permission from Android 12. The application opts out of application overlays. [Secure activities](https://developer.android.com/security/fraud-prevention/activities)
- Search result only: `View.setContentSensitivity` marks a view as sensitive, and the window is treated as secure during a media projection session (Android 15). [View](https://developer.android.com/reference/android/view/View), [Android 15 behavior changes](https://developer.android.com/about/versions/15/behavior-changes-all)
- `accessibilityDataSensitive` (API level 34, [View](https://developer.android.com/reference/android/view/View#setAccessibilityDataSensitive(int)), corrected on 2026-12-04 from Android 16) denies a marked view to an accessibility service that is not declared as an accessibility tool. [Android Developers Blog](https://android-developers.googleblog.com/2025/12/enhancing-android-security-stop-malware.html)

#### 3.3.9. Isolated services, MTE, and 16 KB pages

- `android:isolatedProcess="true"`: a special process with no permissions; communication only through the Service API. [Service element](https://developer.android.com/guide/topics/manifest/service-element)
- MTE: `android:memtagMode` on `<application>` or `<process>`, values `off`, `default`, `sync`, `async`. MTE is off by default. Devices from Android 13 can support it. The known devices are Pixel 8, 8 Pro, 8a, the Pixel 9 series, and the Pixel 10 series. Some devices enable MTE only through Developer Options. [Arm MTE](https://developer.android.com/ndk/guides/arm-mte)
- Stack tagging is a compiler function (`-fsanitize=memtag -march=armv8-a+memtag`). The page has no Rust text. [Arm MTE](https://developer.android.com/ndk/guides/arm-mte)
- 16 KB: required on Google Play for apps that target Android 15+ on 64-bit devices; updates without support are blocked from 2027-02-01. [16 KB pages](https://developer.android.com/guide/practices/page-sizes)
- NDK r28+ aligns to 16 KB by default. NDK r27 and lower need `-Wl,-z,max-page-size=16384` and `-Wl,-z,common-page-size=16384`. AGP 8.5.1+ is necessary for packaging. Checks: APK Analyzer, `check_elf_alignment.sh`, and a 16 KB emulator image. [16 KB pages](https://developer.android.com/guide/practices/page-sizes)
- Inference, not a quoted fact: a Rust `.so` gets the alignment from the linker, so the NDK version of the Rust build is the relevant setting. Verify each `.so` with the script.

#### 3.3.10. APK signing and developer verification

- APK Signature Scheme v3.2: Android 17 (API 37). Block ID `0x70e1c89f`. Two signers with the same SDK range, one classical (RSA or ECDSA), one PQC (ML-DSA-65 or ML-DSA-87). Lower Android versions skip the block. Stripping protection attributes are in the v3.0 and v3.1 blocks. [APK v3.2](https://source.android.com/docs/security/features/apksigning/v3-2)
- The hybrid is an implicit key rotation. The old key `K0` should keep the `ROLLBACK` capability during the first deployment. [APK v3.2](https://source.android.com/docs/security/features/apksigning/v3-2)
- A new classical key is necessary; the pre-hybrid key cannot be reused. Self-managed keys use the updated `apksigner`. [Android 17 features](https://developer.android.com/about/versions/17/features)
- Google Play generates ML-DSA keys for Play App Signing during the Android 17 cycle. [Google security blog](https://blog.google/security/security-for-the-quantum-era-implementing-post-quantum-cryptography-in-android/)
- Developer verification timeline: August 2026 (APIs, limited distribution accounts, advanced flow); 2026-09-30 (Brazil, Indonesia, Singapore, Thailand; certified devices; Android 8+); 2027 (global). [Developer verification](https://developer.android.com/developer-verification)
- Without verification and registration, "your apps cannot be installed from participating stores in select regions on certified Android devices". Alternatives: a limited distribution account (up to 20 devices, no ID, no fee) or users who activated the advanced flow (24-hour waiting period). ADB installs do not change. [FAQ](https://developer.android.com/developer-verification/guides/faq), [Developer verification](https://developer.android.com/developer-verification)

#### 3.3.11. Bluetooth LE

- Permissions for a target of Android 12+: `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, all runtime permissions in the "Nearby devices" group. `android:usesPermissionFlags="neverForLocation"` on `BLUETOOTH_SCAN` removes the need for `ACCESS_FINE_LOCATION`. [Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions)
- L2CAP connection-oriented channels: `BluetoothDevice.createL2capChannel(int psm)` and `createInsecureL2capChannel(int psm)`. GATT uses `TRANSPORT_LE`. [BluetoothDevice](https://developer.android.com/reference/android/bluetooth/BluetoothDevice)
- Background: a `PendingIntent` scan wakes the process; a foreground service of type `connectedDevice` keeps a connection; the companion device presence API is an alternative. [BLE background](https://developer.android.com/develop/connectivity/bluetooth/ble/background)
- Not verified: background advertising limits, scan throttling numbers, and interoperability with iOS Core Bluetooth. No Android primary source for these was fetched.

#### 3.3.12. Wi-Fi Aware, Quick Share, and Nearby Connections

- Wi-Fi Aware: Android 8.0 (API 26)+. Check `PackageManager.FEATURE_WIFI_AWARE` and `WifiAwareManager.isAvailable()`. A target of API 33+ needs `NEARBY_WIFI_DEVICES`. [Wi-Fi Aware](https://developer.android.com/develop/connectivity/wifi/wifi-aware)
- Interoperability with iOS 26+: search result only. Apple forum threads report failures in discovery and pairing with Android devices, and that only some devices report pairing support. [Apple forum thread](https://developer.apple.com/forums/thread/790195)
- Quick Share with AirDrop: the supported list is in finding 40. [Quick Share with iPhone](https://www.android.com/intl/en_ie/quick-share/with-iphone/)
- Nearby Connections: offline peer-to-peer; the SDK is part of Google Play services and collects usage analytics. iOS support was not verified. [Nearby Connections](https://developers.google.com/nearby/connections/overview)

#### 3.3.13. Push without a server

- FCM has two parts: the FCM backend and "Your app server or other trusted server environment". The server environment stores the credentials and the registration tokens. [FCM server environment](https://firebase.google.com/docs/cloud-messaging/server-environment)
- No serverless push path is in the fetched pages. The only documented wake-up without a server is local: a BLE scan with a `PendingIntent`. [BLE background](https://developer.android.com/develop/connectivity/bluetooth/ble/background)

#### 3.3.14. Links, files, and QR images

- App Links: Android 6+, "on devices with Google services installed", with a hosted `assetlinks.json` and `android:autoVerify="true"`. User-managed deep links work on all versions and devices. [About App Links](https://developer.android.com/training/app-links/about)
- ML Kit barcode scanning: minimum API 23. Bundled: `com.google.mlkit:barcode-scanning:17.3.0`. Unbundled: `com.google.android.gms:play-services-mlkit-barcode-scanning:18.3.1`. Image input: `InputImage.fromFilePath(context, uri)` or `InputImage.fromBitmap(bitmap, rotation)`. [ML Kit barcode scanning](https://developers.google.com/ml-kit/vision/barcode-scanning/android)
- Not verified: the share sheet behavior, intent filters for a custom file extension, ZXing, and the number of QR codes that ML Kit returns from one image.

#### 3.3.15. Android 17

- API level 37. [APK v3.2](https://source.android.com/docs/security/features/apksigning/v3-2)
- Betas: Beta 1 and Beta 2 in February 2026, Beta 3 on 2026-03-26 (Platform Stability), Beta 4 on 2026-04-16, Beta 4.1 on 2026-06-01. [Release notes](https://developer.android.com/about/versions/17/release-notes)
- Stable release: search result only. The post "Android 17 is here" has the date 2026-06-16, and QPR1 is released. [Android Developers Blog](https://android-developers.googleblog.com/2026/06/Android-17.html)
- AOSP source is published in Q2 and Q4 from 2026. [AOSP Protected Confirmation page banner](https://source.android.com/docs/security/features/protected-confirmation)
- Relevant changes: PQC APK signing; Advanced Protection Mode; ECH; the `ACCESS_LOCAL_NETWORK` runtime permission; RFCOMM `read()` returns `-1` on a closed socket, as LE CoC sockets already do. [Android 17 features](https://developer.android.com/about/versions/17/features), [Behavior changes](https://developer.android.com/about/versions/17/behavior-changes-17)

### 3.4. Sources

Fetched:

- https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec
- https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder
- https://developer.android.com/privacy-and-security/keystore
- https://developer.android.com/reference/android/crypto/hpke/KemParameterSpec
- https://developer.android.com/reference/android/hardware/biometrics/BiometricPrompt.CryptoObject
- https://developer.android.com/privacy-and-security/security-android-protected-confirmation
- https://developer.android.com/reference/android/security/ConfirmationPrompt
- https://source.android.com/docs/security/features/protected-confirmation
- https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/security/ConfirmationPrompt.java
- https://developer.android.com/privacy-and-security/security-key-attestation
- https://source.android.com/docs/security/features/keystore/attestation
- https://android.googlesource.com/platform/hardware/interfaces/+/refs/heads/main/security/keymint/aidl/android/hardware/security/keymint/IKeyMintDevice.aidl
- https://android.googlesource.com/platform/hardware/interfaces/+/refs/heads/main/security/keymint/aidl/android/hardware/security/keymint/Algorithm.aidl
- https://developer.android.com/google/play/integrity/classic
- https://developer.android.com/google/play/integrity/standard
- https://developer.android.com/privacy-and-security/direct-boot
- https://developer.android.com/identity/data/autobackup
- https://developer.android.com/security/fraud-prevention/activities
- https://developer.android.com/guide/topics/manifest/service-element
- https://developer.android.com/ndk/guides/arm-mte
- https://developer.android.com/guide/practices/page-sizes
- https://source.android.com/docs/security/features/apksigning/v3-2
- https://developer.android.com/developer-verification
- https://developer.android.com/developer-verification/guides/faq
- https://developer.android.com/develop/connectivity/bluetooth/bt-permissions
- https://developer.android.com/develop/connectivity/bluetooth/ble/background
- https://developer.android.com/reference/android/bluetooth/BluetoothDevice
- https://developer.android.com/develop/connectivity/wifi/wifi-aware
- https://www.android.com/intl/en_ie/quick-share/with-iphone/
- https://developers.google.com/nearby/connections/overview
- https://firebase.google.com/docs/cloud-messaging/server-environment
- https://developer.android.com/training/app-links/about
- https://developers.google.com/ml-kit/vision/barcode-scanning/android
- https://developer.android.com/about/versions/17/features
- https://developer.android.com/about/versions/17/behavior-changes-17
- https://developer.android.com/about/versions/17/release-notes
- https://blog.google/security/security-for-the-quantum-era-implementing-post-quantum-cryptography-in-android/
- https://github.com/google/conscrypt/blob/master/CAPABILITIES.md (fetched as raw text)
- https://github.com/google/conscrypt/blob/master/common/src/main/java/org/conscrypt/HpkeSuite.java (fetched as raw text)

Search result only (page not opened):

- https://android-developers.googleblog.com/2026/06/Android-17.html
- https://android-developers.googleblog.com/2025/12/enhancing-android-security-stop-malware.html
- https://developer.android.com/reference/android/view/View
- https://developer.android.com/about/versions/15/behavior-changes-all
- https://gitlab.e.foundation/e/os/android_frameworks_base/-/commit/9d8db140d472526a6a2b2bebd510441592f824c8
- https://developer.apple.com/forums/thread/790195

Could not open:

- The file history of `ConfirmationPrompt.java` on `android.googlesource.com` (HTTP 403, sign-in required).

## 4. Rust core, libraries, and tooling

All facts were fetched on 2026-11-30 from the linked sources (crates.io API, GitHub raw files and API, rustsec.org, IETF datatracker, vendor documentation). Version numbers and dates come from crates.io unless a different source is linked. A statement marked "inference" is a conclusion of this report, not a statement of the source.

### 4.1. Summary

- **Confirmed.** UniFFI has no automatic cancellation, its default Kotlin bindings use JNA, its Swift 6 support is partial, and it has no ready XCFramework or AAR pipeline. `arm64e-apple-ios` is Tier 3 without precompiled artifacts. libcrux is pre-release and gives no side-channel or zeroization guarantee for compiled binaries. `aws-lc-rs` needs a C/C++ compiler. The `zeroize` limits are as the specification states.
- **Outdated.** UniFFI 0.33.0 (2026-11-20) adds `uniffi-bindgen-kotlin-jni`, an experimental JNI-based Kotlin generator. The sentence in ARCHITECTURE §15.3 that excludes a ready JNI bridge needs an update.
- **New: the libcrux project moved.** `github.com/cryspen/libcrux` redirects to `celabshq/libcrux`, `cryspen/hax` redirects to `pereq-dev/hax`, and `hpke-rs` now lives in the libcrux repository. The maintainer contact is a `celabs.eu` address.
- **New: libcrux and hpke-rs had security advisories in 2026.** RustSec lists four advisories for `libcrux-ml-dsa` (two in signature verification), one for `libcrux-chacha20poly1305`, and four for `hpke-rs` and its RustCrypto provider (one is a nonce reuse with CVSS 9.3). A 2026 paper reports thirteen bugs, four of them in verified specification and proof code. The maintainers state that no bug was found in verified code. The two statements conflict.
- **New: the X-Wing revision gap is editorial.** Revision 11 (2026-09-23) is the latest. Apple CryptoKit, RustCrypto `x-wing`, libcrux, and `hpke-rs` cite revision 06. The change log of revision 11 lists no change of key, ciphertext, or combiner after revision 06, and the first test vector has the same seed, encapsulation seed, and shared secret in both revisions.
- **New: no Rust HPKE library states `draft-ietf-hpke-pq-05`.** The specification pins revision 05, which is the latest. `hpke-rs` 0.8.x and `hpke` 0.15.x both state revision 04.
- **New: RustCrypto PQ crates left the release-candidate stage but stay pre-1.0 and unaudited.** `ml-kem` 0.3.4, `ml-dsa` 0.1.2, and `x-wing` 0.1.1 each say that they were never independently audited. `ml-dsa` had a timing advisory (RUSTSEC-2025-0144).
- **New: `aws-lc-rs` 1.19.0 has ML-DSA in the stable `signature` module.** The `unstable::signature` module is deprecated since 1.18.0. Non-FIPS builds need only a C/C++ compiler. FIPS is not offered for the iOS targets.
- **New: Rust has no `arm64e.x1` target.** Xcode warns when a target dependency does not enable the hardware-checked pointer arithmetic slice. The Rust platform list has only `arm64e-apple-darwin`, `arm64e-apple-ios`, and `arm64e-apple-tvos`, all Tier 3.
- **New: only `dcbor` validates deterministic encoding on decode,** but it implements the stricter dCBOR profile and its decoder has no depth limit that I found. No candidate crate meets "limits first" and RFC 8949 §4.2.1 validation together without added code.

### 4.2. Findings

| # | Claim in the specification (file §) | Verdict | Evidence | Proposed action |
| --- | --- | --- | --- | --- |
| 1 | UniFFI "does not give automatic cancellation: the library needs a separate mechanism" (ARCHITECTURE §15.3) | Confirmed | The guide says: "We don't directly support cancellation in UniFFI even when the underlying platforms do." It recommends a library-specific channel such as a `cancel()` method. [UniFFI futures](https://mozilla.github.io/uniffi-rs/latest/futures.html) | Keep. Keep the `OperationToken` design of §15.4. |
| 2 | "The binding generator is fixed together with its version" (ARCHITECTURE §15.3, §17.6) | New information | The latest UniFFI is 0.33.0. The changelog date is 2026-11-20 and the crates.io date is 2026-11-25. 0.33.0 has breaking changes (default module name, removed library-mode API). [crates.io](https://crates.io/crates/uniffi), [CHANGELOG at v0.33.0](https://github.com/mozilla/uniffi-rs/blob/v0.33.0/CHANGELOG.md) | Pin an exact UniFFI version when the build system is added. UniFFI is pre-1.0 and each minor release can break. |
| 3 | "The current Kotlin integration uses JNA… 'UniFFI' does not mean a ready own JNI bridge" (ARCHITECTURE §15.3) | Outdated | The default Kotlin bindings still need JNA 5.12.0 or greater. UniFFI 0.33.0 adds `uniffi-bindgen-kotlin-jni`, "an experimental JNI-based Kotlin bindgen… the code is very fresh so use at your own risk". [UniFFI Gradle](https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html), [CHANGELOG at v0.33.0](https://github.com/mozilla/uniffi-rs/blob/v0.33.0/CHANGELOG.md) | Change the text: the default path is JNA, and an experimental JNI generator exists since 0.33.0. Do not select the JNI generator before it is stable. |
| 4 | "UniFFI does not mean… an automatic AAR pipeline" (ARCHITECTURE §15.3); XCFramework and AAR delivery (§4.5) | Confirmed | Gradle page: "We'd like to make a gradle plugin for that, but until then you can add to your build.gradle the following". Xcode page: "configuring Xcode to compile the Rust crate into a staticlib is beyond the scope of this document". [UniFFI Gradle](https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html), [UniFFI Xcode](https://mozilla.github.io/uniffi-rs/latest/swift/xcode.html) | Keep. The packaging scripts in `tools/packaging/` are project work. |
| 5 | "An FFI generator does not prove correct actor isolation and `Sendable` by itself" (ARCHITECTURE §15.4) | Confirmed | "UniFFI has partial support for Swift 6." "Most generated code will conform to `Sendable`… you may find rough edges." A foreign trait implementation must be `Sendable`. [UniFFI Swift overview](https://mozilla.github.io/uniffi-rs/latest/swift/overview.html) | Keep. Add a build with Swift 6 strict concurrency to the device tests. |
| 6 | "A small manual C ABI is permitted" (ARCHITECTURE §15.3); alternatives are not listed | New information | BoltFFI 0.32.1 (2026-10-30) lists Swift and Kotlin as "Full support" and packs an XCFramework and `jniLibs`. swift-bridge is 0.1.59 (2026-01-06). Diplomat is 0.17.0 (2026-10-20). cbindgen is 0.29.4 (2026-06-09). Gobley 0.3.7 (2025-10-08) generates UniFFI bindings for Kotlin Multiplatform. [BoltFFI README](https://github.com/boltffi/boltffi/blob/main/README.md), [swift-bridge](https://crates.io/crates/swift-bridge), [Diplomat](https://crates.io/crates/diplomat), [cbindgen](https://crates.io/crates/cbindgen), [Gobley](https://github.com/gobley/gobley) | Record the alternatives in §15.3 as evaluated candidates. All are pre-1.0. UniFFI stays the candidate with production users (row 39). |
| 7 | "`arm64e-apple-ios` is Tier 3 and does not come with precompiled artifacts" (ARCHITECTURE §13.5) | Confirmed | "Tier: 3". "Rust does not yet ship pre-compiled artifacts for this target." The stable channel manifest (Rust 1.100.1, 2026-11-25) has no `rust-std` entry for the target. [Target page](https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support/arm64e-apple-ios.md), [stable manifest](https://static.rust-lang.org/dist/channel-rust-stable.toml) | Keep. The tracking issue is still open: [rust-lang/rust#73628](https://github.com/rust-lang/rust/issues/73628). |
| 8 | "iOS 27 separately describes `arm64e.x1`… These capabilities do not automatically apply to each part of the Rust binary" (ARCHITECTURE §13.5) | New information | Apple: the checked pointer arithmetic entitlement is supported by the `arm64e.x1` slice, and Xcode "surfaces a build configuration warning if the… entitlement is present but a target dependency for the project doesn't enable `HARDWARE_CHECKED_POINTER_ARITHMETIC_SLICE`". The Rust platform list has `arm64e-apple-darwin`, `arm64e-apple-ios`, and `arm64e-apple-tvos` only. A search of `rust-lang/rust` for "arm64e.x1" returns one unrelated closed issue. [Apple Enhanced Security](https://developer.apple.com/documentation/xcode/enabling-enhanced-security-for-your-app), [iOS 27 release notes](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes), [Rust platform support](https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support.md), [issue search](https://github.com/rust-lang/rust/issues?q=%22arm64e.x1%22) | State in §13.5 that Rust has no `arm64e.x1` target on the date of the check. Add a row to §19: "Rust code in an `arm64e.x1` app". Do not claim CPA2 coverage of Rust code. |
| 9 | Whether a Rust static library can link into an app that ships an `arm64e.x1` slice, and MIE (memory tagging) behaviour of Rust code (ARCHITECTURE §13.5, §17.4) | Not verifiable | No Apple or Rust source that I opened states this. Apple states only the device support for hardware memory tagging (A19 or later, M5 or later) and the soft mode entitlement. [Apple Enhanced Security](https://developer.apple.com/documentation/xcode/enabling-enhanced-security-for-your-app) | Keep the device test "MIE enforcement and FFI ABI" in §17.4. Treat it as the only evidence. |
| 10 | iOS and Android Rust targets (ARCHITECTURE §4.5) | New information | `aarch64-apple-ios`, `aarch64-apple-ios-sim`, `aarch64-linux-android`, `armv7-linux-androideabi`, `i686-linux-android`, and `x86_64-linux-android` are Tier 2 without host tools. Rust supports "the most recent Long Term Support (LTS)" NDK. The latest LTS NDK is r30. [Rust platform support](https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support.md), [Rust Android page](https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support/android.md), [NDK downloads](https://developer.android.com/ndk/downloads) | Record the targets and the NDK policy in §4.5. Pin the NDK to the LTS that the pinned Rust toolchain supports. |
| 11 | "All native `.so` files… are verified for the 16 KB page size" (ARCHITECTURE §14.11) | Confirmed | "NDK version r28 and higher compile 16 KB-aligned by default." NDK r27 and lower need `-Wl,-z,max-page-size=16384`. AGP 8.5.1 or higher is needed for uncompressed libraries. Google Play requires 16 KB support for apps that target Android 15 or higher; the page names 2027-02-01 as a date for app updates. [16 KB pages](https://developer.android.com/guide/practices/page-sizes) | Keep. Add "NDK r28 or higher" as the minimum. Keep the ELF check on the final `.so` files, because a Rust build passes its own linker arguments. |
| 12 | "A manifest setting does not mean that the full Rust stack is automatically instrumented" (ARCHITECTURE §14.10) | Confirmed | Rust has `-Zsanitizer=memtag` only as an unstable (nightly) flag. It is supported on `aarch64-linux-android` and needs the `mte` target feature. Android: heap tagging comes from `android:memtagMode`; stack tagging needs a rebuild with instrumentation, and the page marks instrumented apps "for debugging purposes only". [Rust sanitizer docs](https://github.com/rust-lang/rust/blob/master/src/doc/unstable-book/src/compiler-flags/sanitizer.md), [Android MTE](https://developer.android.com/ndk/guides/arm-mte) | Keep. Add: Rust compiler instrumentation for MTE is nightly-only, so a pinned stable toolchain gives heap tagging from the allocator only. |
| 13 | "`libcrux` is explicitly marked as pre-release" (CRYPTOGRAPHY §14.2) | Confirmed | "libcrux is in pre-release (all of its crates are versioned < `0.1`)." Latest: `libcrux` 0.0.7, `libcrux-ml-kem` 0.0.12, `libcrux-ml-dsa` 0.0.12, `libcrux-kem` 0.0.11, all 2026-11-19. [libcrux README](https://github.com/celabshq/libcrux/blob/main/Readme.md), [crates.io](https://crates.io/crates/libcrux-ml-kem) | Keep. |
| 14 | libcrux "does not claim proven resistance of all compiled binaries to side channels or full zeroization" (CRYPTOGRAPHY §14.2) | Confirmed | "Executables compiled from the code in this repository are *not* verified to be side-channel resistant." "We do also not give guarantees on the zeroization of secret values on the stack or heap." [libcrux README](https://github.com/celabshq/libcrux/blob/main/Readme.md) | Keep. |
| 15 | libcrux reference and maintainer (CRYPTOGRAPHY §14.2, §17.2) | New information | The GitHub API returns `celabshq/libcrux` for `cryspen/libcrux` and `pereq-dev/hax` for `cryspen/hax`. The README contact is `info@celabs.eu`. The Cryspen post URL redirects to `pereq.eu`. [celabshq/libcrux](https://github.com/celabshq/libcrux), [pereq-dev/hax](https://github.com/pereq-dev/hax), [maintainer post](https://pereq.eu/blog/strengths-and-limitations/) | Add the new repository names to §17.2. Include maintainer continuity in the evaluation of criterion 7 (CRYPTOGRAPHY §14.1). |
| 16 | "libcrux subcrates: Rust and formally verified components… status of each component" (CRYPTOGRAPHY §14.2) | New information | `libcrux-ml-kem` and `libcrux-ml-dsa` carry the "verified" badge for field arithmetic, NTT, and serialization (ML-KEM also for the generic high-level code). `libcrux-kem`, which holds X-Wing, carries "pre-verification". [ml-kem README](https://github.com/celabshq/libcrux/blob/main/libcrux-ml-kem/README.md), [ml-dsa README](https://github.com/celabshq/libcrux/blob/main/libcrux-ml-dsa/README.md), [kem README](https://github.com/celabshq/libcrux/blob/main/libcrux-kem/README.md) | Record the status per sub-crate in §14.2. The X-Wing combiner and the HPKE layer are not verified code. |
| 17 | "History of external analysis and fixes" for libcrux (CRYPTOGRAPHY §14.1 criterion 7) | New information | RustSec: `libcrux-ml-dsa` RUSTSEC-2026-0076 (panic in hint decoding during verification, CVSS 8.7), -0077 (incorrect check of signer response norm), both patched in 0.0.8; -0125 and -0126 (AVX2), patched in 0.0.9; `libcrux-chacha20poly1305` -0124, patched in 0.0.8. A paper reports "thirteen vulnerabilities that escaped formal verification", four "in formally verified specification and proof code". The maintainer post of 2026-02-12 says "So far, no bugs have been found in the verified code". No commissioned third-party audit report was found. [RustSec libcrux-ml-dsa](https://rustsec.org/packages/libcrux-ml-dsa.html), [RUSTSEC-2026-0077](https://rustsec.org/advisories/RUSTSEC-2026-0077.html), [ePrint 2026/192](https://eprint.iacr.org/2026/192), [maintainer post](https://pereq.eu/blog/strengths-and-limitations/) | Require `libcrux-ml-dsa` 0.0.9 or later if selected. Make the differential backend of §14.3 mandatory for signature verification. Do not write "formally verified" in user-facing text without the module boundary. |
| 18 | "Exact X-Wing/HPKE ciphertexts" (CRYPTOGRAPHY §15); X-Wing pinned to revision 11 (§3, §17.1) | Confirmed | Revision 11 is the latest (2026-09-23, expires 2027-03-27). [datatracker](https://datatracker.ietf.org/doc/draft-connolly-cfrg-xwing-kem/) | Keep the pin. |
| 19 | Apple CryptoKit cites revision 06 while the specification pins revision 11 | New information | CryptoKit: "defined in …draft-connolly-cfrg-xwing-kem-06". The change log in revision 11 lists, since 06: ASN.1 module, SHAKE-256 output stated in bits, implementations section, PEM header; since 07: editorial text. Both revisions give 1216-byte public key, 1120-byte ciphertext, the label `5c2e2f2f5e5c`, and the same SHA3-256 combiner. My comparison of the first test vector: seed, eseed, and shared secret are identical in 06 and 11. The change log has no entries for 08 to 11. [CryptoKit](https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519), [rev 11](https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-11.txt), [rev 06](https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-06.txt) | Add a note to CRYPTOGRAPHY §3: revisions 06 to 11 have the same KEM wire format per the draft change log. Prove it with the §15 vectors on CryptoKit and the Rust backend. |
| 20 | "PQ algorithms for HPKE are described by `draft-ietf-hpke-pq-05`" (CRYPTOGRAPHY §3) | New information | Revision 05 is the latest (2026-07-06, expires 2027-01-07). `hpke-rs` 0.8.0 states `draft-ietf-hpke-pq-04` (libcrux provider only, feature `draft-ietf-hpke-pq`). `hpke` 0.15.2 states `draft-ietf-hpke-pq-04` and X-Wing revision 10. [datatracker](https://datatracker.ietf.org/doc/draft-ietf-hpke-pq/), [hpke-rs CHANGELOG](https://github.com/celabshq/libcrux/blob/main/crates/protocols/hpke/CHANGELOG.md), [rust-hpke README](https://github.com/rozbb/rust-hpke/blob/main/README.md) | Before a backend is selected, compare revisions 04 and 05 (KEM ID, KDF ID, key schedule). Ask the user which revision the profile pins. The HPKE base document is also in revision: `draft-ietf-hpke-hpke-06` (2026-11-18), [datatracker](https://datatracker.ietf.org/doc/draft-ietf-hpke-hpke/). |
| 21 | HPKE with X-Wing in Rust (CRYPTOGRAPHY §14.2, ARCHITECTURE §19 "Portable backend") | New information | `hpke-rs` 0.8.1 (2026-11-19): "X-Wing (draft-06)"; it changed the X-Wing algorithm ID in 0.5.0 (`XWingDraft06` vs `XWingDraft06Obsolete`). `hpke` 0.15.2 (2026-11-26): X-Wing on by default, plus `XWingRejectNonContrib`; "nobody has performed a paid audit of this crate". RustCrypto `x-wing` 0.1.1 (2026-10-01): "matches the draft RFC version 06", never audited. [hpke-rs README](https://github.com/celabshq/libcrux/blob/main/crates/protocols/hpke/Readme.md), [hpke-rs CHANGELOG](https://github.com/celabshq/libcrux/blob/main/crates/protocols/hpke/CHANGELOG.md), [rust-hpke README](https://github.com/rozbb/rust-hpke/blob/main/README.md), [x-wing README](https://github.com/RustCrypto/KEMs/blob/master/x-wing/README.md) | Pin the HPKE KEM ID in the profile and in the vectors. The ID changed in one library in 2025. |
| 22 | `hpke-rs` history (CRYPTOGRAPHY §14.1 criterion 7) | New information | RUSTSEC-2026-0071 "Nonce Reuse in HPKE Context" (CVSS 9.3), -0070 (panic on export-only context), -0069 (incorrect length encoding on KDF export), all patched in 0.6.0; `hpke-rs-rust-crypto` RUSTSEC-2026-0072 (missing all-zero X25519 check). [RustSec hpke-rs](https://rustsec.org/packages/hpke-rs.html), [RUSTSEC-2026-0071](https://rustsec.org/advisories/RUSTSEC-2026-0071.html) | Require `hpke-rs` 0.6.0 or later if selected. Add a negative vector for the all-zero X25519 shared secret. |
| 23 | "Selected RustCrypto crates: audit of the specific version and parameters" (CRYPTOGRAPHY §14.2) | New information | Versions: `ml-kem` 0.3.4 (2026-10-31), `ml-dsa` 0.1.2 (2026-10-31), `x-wing` 0.1.1 (2026-10-01), `p256` 0.14.0 (2026-07-03), `chacha20poly1305` 0.11.0 (2026-06-28), `argon2` 0.6.0 (2026-08-27), `hkdf` 0.13.0 (2026-03-30), `sha2` 0.11.2 (2026-11-25), `sha3` 0.12.0 (2026-05-15). None is 1.0. None has a pre-release suffix. `ml-kem`, `ml-dsa`, `x-wing`, and `p256` READMEs say "never been independently audited". `chacha20poly1305` had one NCC Group audit (report of 2020). [crates.io ml-kem](https://crates.io/crates/ml-kem), [ml-kem README](https://github.com/RustCrypto/KEMs/blob/master/ml-kem/README.md), [ml-dsa README](https://github.com/RustCrypto/signatures/blob/master/ml-dsa/README.md), [p256 README](https://github.com/RustCrypto/elliptic-curves/blob/master/p256/README.md), [chacha20poly1305 README](https://github.com/RustCrypto/AEADs/blob/master/chacha20poly1305/README.md) | Keep the criterion. Record that the PQ crates and `p256` have no published audit. |
| 24 | RustCrypto advisories 2025-2026 | New information | `ml-dsa`: RUSTSEC-2025-0144, timing side channel in decomposition, reported 2025-12-12, patched in 0.1.0-rc.3, CVSS 6.4. `ml-dsa` 0.1.2 "Fixed constant time issues". `ml-kem` 0.3.3 "Eliminate secret-dependent CBD table lookups". RustSec has no page for `ml-kem`, `x-wing`, `p256`, `chacha20poly1305`, `argon2`, `hkdf`, `sha3`, or `zeroize`. `curve25519-dalek` has RUSTSEC-2026-0620 (AVX-512 backend, 2026-11-29). [RUSTSEC-2025-0144](https://rustsec.org/advisories/RUSTSEC-2025-0144.html), [ml-dsa CHANGELOG](https://github.com/RustCrypto/signatures/blob/master/ml-dsa/CHANGELOG.md), [ml-kem CHANGELOG](https://github.com/RustCrypto/KEMs/blob/master/ml-kem/CHANGELOG.md), [RUSTSEC-2026-0620](https://rustsec.org/advisories/RUSTSEC-2026-0620.html) | Set minimum versions: `ml-dsa` 0.1.2, `ml-kem` 0.3.4. Constant-time fixes arrived in October 2026, so criterion 4 (§14.1) needs a new check at each update. |
| 25 | "`aws-lc-rs` calls AWS-LC through FFI and needs a C/C++ toolchain. It is not pure Rust." (CRYPTOGRAPHY §14.2) | Confirmed | "Consuming projects will need a C/C++ compiler to build." For non-FIPS builds CMake, bindgen, and Go are "never required". Latest: 1.19.0 (2026-10-28). [aws-lc-rs README](https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/README.md), [requirements](https://github.com/aws/aws-lc-rs/blob/main/book/src/requirements/README.md) | Keep. Add "non-FIPS builds need only a C/C++ compiler". |
| 26 | `aws-lc-rs`: "mobile build, necessary modes" (CRYPTOGRAPHY §14.2) | New information | ML-KEM-512/768/1024 are in `aws_lc_rs::kem`. `ML_DSA_44/65/87` are in `aws_lc_rs::signature`; `unstable::signature` is deprecated since 1.18.0. The CI table lists `aarch64-apple-ios`, `aarch64-apple-ios-sim`, `aarch64-linux-android`, and `armv7-linux-androideabi` with build and tests. The iOS rows have no FIPS mark. [kem.rs](https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/src/kem.rs), [signature.rs](https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/src/signature.rs), [unstable.rs](https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/src/unstable.rs), [platform support](https://github.com/aws/aws-lc-rs/blob/main/book/src/platform_support.md) | Record in §14.2. `aws-lc-rs` is a usable differential backend for ML-KEM and ML-DSA in CI. No X-Wing or HPKE API was found in the files that I read. |
| 27 | "A FIPS feature… does not mean certification of a full mobile application" (CRYPTOGRAPHY §14.2) | Confirmed | The `fips` feature binds to AWS-LC-FIPS 4.x through `aws-lc-fips-sys`; FIPS builds always need CMake and Go. The iOS targets have no FIPS mark. `aws-lc-sys` had five advisories in March 2026 (X.509, PKCS7, AES-CCM timing). [aws-lc-rs README](https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/README.md), [platform support](https://github.com/aws/aws-lc-rs/blob/main/book/src/platform_support.md), [RustSec aws-lc-sys](https://rustsec.org/packages/aws-lc-sys.html) | Keep. |
| 28 | "`zeroize` is useful as controlled zeroing of specific buffers, not as proof that all secrets are gone" (ARCHITECTURE §10.3, §15.7) | Confirmed | `zeroize` 1.9.2 (2026-11-17). It prevents elimination of the writes. "Stack spilling and other optimizations may leave temporary copies." `Vec` and `String` impls "cannot guarantee copies of the data were not previously made by buffer reallocation". "Clearing registers… can't easily be solved by something like a crate." [zeroize source docs](https://github.com/RustCrypto/utils/blob/master/zeroize/src/lib.rs) | Keep. Add the rule "allocate secret buffers at final capacity" to §15.7. |
| 29 | Dedicated secret types without `Debug` (ARCHITECTURE §15.7, invariant 10) | New information | `secrecy` 0.10.3 (2024-10-09, no later release) gives `SecretBox<T>` with `ExposeSecret`, is `forbid(unsafe_code)`, and "does not provide more advanced memory protection mechanisms" such as `mlock`. [secrecy README](https://github.com/iqlusioninc/crates/blob/main/secrecy/README.md), [secrecy lib.rs](https://github.com/iqlusioninc/crates/blob/main/secrecy/src/lib.rs) | `secrecy` is optional. The project can write its own small types on `zeroize`. Ask the user before the dependency is added. |
| 30 | "Deterministic CBOR… a parser enforces depth, count, and size limits before it allocates, and it rejects a non-canonical encoding" (CRYPTOGRAPHY §5, invariant 9) | New information | `dcbor` 0.25.2: the decoder returns `NonCanonicalNumeric` and `NonCanonicalString`; it implements the dCBOR profile (adds NFC text and numeric reduction to CDE); `decode.rs` has no match for "depth", "recurs", or "limit". `ciborium` 0.2.2 (2024-01-24): recursion limit 256 by default and `from_reader_with_recursion_limit`; its `canonical` module only orders keys. `cbor4ii` 1.2.5: "The decode of serde module has a depth limit". `minicbor` 2.3.1: `no_std` codec; its decoder source has no match for "canonical", "determin", or "shortest". [dcbor README](https://github.com/BlockchainCommons/bc-dcbor-rust/blob/master/README.md), [dcbor decode.rs](https://github.com/BlockchainCommons/bc-dcbor-rust/blob/master/src/decode.rs), [ciborium de](https://github.com/enarx/ciborium/blob/main/ciborium/src/de/mod.rs), [cbor4ii README](https://github.com/quininer/cbor4ii/blob/master/README.md), [minicbor decoder](https://github.com/twittner/minicbor/blob/develop/minicbor/src/decode/decoder.rs) | Plan `pact-codec` as a strict layer of its own: a token-level decoder (`minicbor` or `cbor4ii` core) plus project checks for shortest form, key order, duplicates, depth, and size. Verify with the §15 negative vectors. Ask the user before the selection. |
| 31 | SQLite vault with transactions (ARCHITECTURE §10.2); "Commit, then release" (invariant 7) | New information | `rusqlite` 0.43.0 (2026-11-15) bundles SQLite 3.54.1 with the `bundled` feature. `bundled-sqlcipher` links a system crypto library; `bundled-sqlcipher-vendored-openssl` adds OpenSSL. SQLite: `synchronous=FULL` is ACID in WAL mode; with `NORMAL` in WAL mode a committed transaction "might roll back following a power loss". `fullfsync` is off by default; "Only Mac OS X supports F_FULLFSYNC". `libsqlite3-sys` has RUSTSEC-2026-0459 (patched in 0.39.0). [rusqlite README](https://github.com/rusqlite/rusqlite/blob/master/README.md), [SQLite pragma](https://www.sqlite.org/pragma.html), [SQLite WAL](https://www.sqlite.org/wal.html), [RUSTSEC-2026-0459](https://rustsec.org/advisories/RUSTSEC-2026-0459.html) | Record in §10.2: WAL with `synchronous=FULL` is the minimum for invariant 7. SQLCipher adds OpenSSL or a system crypto library; that conflicts with "one portable backend" (CRYPTOGRAPHY §14.3) unless the user approves it. |
| 32 | Durability on iOS and Android file systems (ARCHITECTURE §10, §17.3 item 10) | Not verifiable | The SQLite pages that I read name only Mac OS X for `F_FULLFSYNC`. They do not name iOS, APFS on iOS, or Android file systems. SQLite states that some storage does not honor sync requests. [SQLite pragma](https://www.sqlite.org/pragma.html), [How to corrupt](https://www.sqlite.org/howtocorrupt.html) | Keep the fault injection tests of §17.3. Test `PRAGMA fullfsync=ON` on an iOS device before the specification names it. |
| 33 | "The model can be described in Tamarin/ProVerif or a different suitable system" (ARCHITECTURE §17.2) | Confirmed | Tamarin 1.12.0 (2026-03-07) and ProVerif 2.05 (opam; date not verified) are current. A Tamarin library models KEM binding properties and finds the minimal properties that a protocol needs (Cremers, Dax, Medinger). hax (cargo-hax 0.5.0, 2026-11-09) translates Rust to Lean, F*, Rocq, ProVerif, and SSProve. [Tamarin releases](https://github.com/tamarin-prover/tamarin-prover/releases), [ProVerif on opam](https://opam.ocaml.org/packages/proverif/), [ePrint 2023/1933](https://eprint.iacr.org/2023/1933), [hax README](https://github.com/pereq-dev/hax/blob/main/README.md) | Keep. Name the KEM binding library as the candidate method for the X-Wing key confirmation model. |
| 34 | "the state and races in a separate formal model" (ARCHITECTURE §17.2) | New information | TLA+ tools v1.7.4 (2024-08-05) is the latest GitHub release. Stateright 0.31.0 (2025-07-27) is a Rust model checker. Kani 0.68.0 (2026-09-16). Aeneas has no tagged release; backends are F*, Coq, HOL4, and Lean. [TLA+ releases](https://github.com/tlaplus/tlaplus/releases), [Stateright](https://crates.io/crates/stateright), [Kani releases](https://github.com/model-checking/kani/releases), [Aeneas README](https://github.com/AeneasVerif/aeneas/blob/main/README.md) | Optional addition to §17.2. No change is required. |
| 35 | Fuzzing and property tests (ARCHITECTURE §17.5) | New information | `cargo-fuzz` 0.13.2 (2026-06-09) "only works on x86-64 and Aarch64, and only on Unix-like operating systems" and "needs a nightly compiler". `proptest` 1.12.0 (2026-10-10). [cargo-fuzz README](https://github.com/rust-fuzz/cargo-fuzz/blob/main/README.md), [proptest](https://crates.io/crates/proptest) | Record that fuzzing runs on host targets with a nightly toolchain, separate from the pinned release toolchain. |
| 36 | "A release pins… An SBOM is prepared" (ARCHITECTURE §17.6) | New information | `cargo-audit` 0.23.0 (2026-11-10), `cargo-deny` 0.22.2 (2026-11-27), `cargo-vet` 0.10.3 (2026-10-22), `cargo-auditable` 0.7.8 (2026-11-25), `cargo-cyclonedx` 0.5.10 (2026-11-06). `cargo-auditable`: "Linux, Windows and Mac OS are officially supported… All other ELF targets should work, but are not tested on CI." [cargo-audit](https://crates.io/crates/cargo-audit), [cargo-deny](https://crates.io/crates/cargo-deny), [cargo-vet](https://crates.io/crates/cargo-vet), [cargo-auditable README](https://github.com/rust-secure-code/cargo-auditable/blob/master/README.md), [cargo-cyclonedx](https://crates.io/crates/cargo-cyclonedx) | Record the tools when the build system is added (`tools/README.md`, section "Toolchain"). `cargo-auditable` on iOS static libraries is not a documented target. |
| 37 | "Reproducibility is evaluated on comparable parts of the artifact" (ARCHITECTURE §17.6) | Not verifiable | Cargo's `trim-paths` profile option is still in the unstable reference. I found no primary source on reproducible Rust builds for iOS or Android. [Cargo unstable features](https://doc.rust-lang.org/cargo/reference/unstable.html) | Keep the careful wording. Use `--remap-path-prefix` on stable and measure. |
| 38 | "Mandatory cross-platform vectors" (CRYPTOGRAPHY §15) | New information | Wycheproof has `mldsa_{44,65,87}_{sign_seed,sign_noseed,verify}_test.json`, `mlkem_{512,768,1024}_{test,encaps,keygen_seed,semi_expanded_decaps}_test.json`, `hpke_mlkem*`, `hpke_x25519*`, `xchacha20_poly1305_test.json`, and `ecdsa_secp256r1_sha256(_p1363)_test.json`. It has no X-Wing file. NIST ACVP-Server has `ML-DSA-{keyGen,sigGen,sigVer}-FIPS204` and `ML-KEM-{keyGen,encapDecap}-FIPS203`. [Wycheproof testvectors_v1](https://github.com/C2SP/wycheproof/tree/main/testvectors_v1), [ACVP json-files](https://github.com/usnistgov/ACVP-Server/tree/master/gen-val/json-files) | Add these sources to §15 as inputs of `pact-test-vectors`. X-Wing vectors come from the draft appendix and its repository; PQ HPKE vectors from `hpkewg/hpke-pq`. |
| 39 | Rust core shared by iOS and Android (ARCHITECTURE §4, §15.3) | New information | Mozilla application-services uses UniFFI for Kotlin and Swift. Bitwarden `sdk-internal` has `bitwarden-uniffi`: "Mobile bindings for swift and kotlin using UniFFI". Signal's libsignal uses its own `#[bridge_fn]` macros that emit C (Swift), JNI, and Node entry points. 1Password publishes `typeshare` for type definitions across an FFI. [application-services README](https://github.com/mozilla/application-services/blob/main/README.md), [sdk-internal README](https://github.com/bitwarden/sdk-internal/blob/main/README.md), [libsignal bridge README](https://github.com/signalapp/libsignal/blob/main/rust/bridge/README.md), [typeshare](https://github.com/1Password/typeshare) | Cite in §15.3: UniFFI has production users in security products; a hand-written bridge (Signal) is the precedent for the "small manual C ABI" option. |
| 40 | Proton Mail binding approach | Not verifiable | A search summary says the new Proton Mail apps share about 80 % of the code in a Rust core under SwiftUI and Compose. I could not read the page text, and the summary does not name the binding tool. [Proton blog](https://proton.me/blog/next-generation-proton-mail-mobile-apps) | Do not cite Proton for the binding approach. |

### 4.3. Details

#### 4.3.1. UniFFI

- Latest version: 0.33.0. The changelog in the `v0.33.0` tag dates it 2026-11-20; crates.io shows 2026-11-25. Earlier releases: 0.32.2 (2026-09-22), 0.32.0 (2026-06-30), 0.31.0 (2026-01-14), 0.30.0 (2025-10-08), 0.29.0 (2025-02-06). [CHANGELOG at v0.33.0](https://github.com/mozilla/uniffi-rs/blob/v0.33.0/CHANGELOG.md), [crates.io](https://crates.io/crates/uniffi)
- Async: UniFFI converts a Rust `Future` to and from foreign futures (`async`/`await` in Swift, `suspend fun` in Kotlin). The foreign side supplies the executor; "There's no requirement for a Rust event loop." [UniFFI futures](https://mozilla.github.io/uniffi-rs/latest/futures.html)
- Cancellation: "There's no builtin way to cancel a future, nor to cause/raise a platform native async cancellation error (eg, a swift `CancellationError`)." The guide recommends "exposing a `cancel()` method that sets a flag that the library checks periodically". [UniFFI futures](https://mozilla.github.io/uniffi-rs/latest/futures.html)
- Kotlin: "UniFFI relies on JNA for the ability to call native methods. JNA 5.12.0 or greater is required." The dependency is `net.java.dev.jna:jna:5.12.0@aar`. Kotlin coroutines core 1.6 or greater is needed for async. The guide recommends `AttachCurrentThread` for Rust threads that call Java, because JNA otherwise attaches and detaches on each call. [UniFFI Gradle](https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html)
- Kotlin changes: 0.30.0 switched to JNA direct mapping. 0.33.0 added the experimental `uniffi-bindgen-kotlin-jni` and renamed `disable_java_cleaner` to `java_8_compatible`. [CHANGELOG at v0.33.0](https://github.com/mozilla/uniffi-rs/blob/v0.33.0/CHANGELOG.md)
- Kotlin Multiplatform: not in UniFFI itself. Gobley (v0.3.7, 2025-10-08) is a third-party project that generates UniFFI bindings for Android, JVM, and Kotlin/Native. [Gobley README](https://github.com/gobley/gobley/blob/main/README.md)
- Swift 6: partial support. 0.29.0 marked Swift interfaces `Sendable`; 0.29.1 made generated protocols conform to `Sendable`. The open work is tracked in issue 2448. [UniFFI Swift overview](https://mozilla.github.io/uniffi-rs/latest/swift/overview.html), [CHANGELOG](https://github.com/mozilla/uniffi-rs/blob/main/CHANGELOG.md)
- Packaging: the Swift output is a C header, a modulemap, and a Swift file. The guide gives no XCFramework procedure and no Gradle plugin. [UniFFI Swift overview](https://mozilla.github.io/uniffi-rs/latest/swift/overview.html), [UniFFI Xcode](https://mozilla.github.io/uniffi-rs/latest/swift/xcode.html), [UniFFI Gradle](https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html)
- Alternatives:
  - BoltFFI 0.32.1 (2026-10-30). Swift and Kotlin "Full support"; Kotlin Multiplatform "Experimental, JVM and Android"; C "Experimental, synchronous APIs". It produces `YourCrate.xcframework` with `Package.swift` and `jniLibs` with Kotlin bindings. Its speed claims against UniFFI are the project's own. [BoltFFI README](https://github.com/boltffi/boltffi/blob/main/README.md)
  - swift-bridge 0.1.59 (2026-01-06); last push 2026-09-05; Swift only. [swift-bridge](https://github.com/chinedufn/swift-bridge)
  - Diplomat 0.17.0 (2026-10-20). [Diplomat](https://crates.io/crates/diplomat)
  - cbindgen 0.29.4 (2026-06-09) for a hand-written C ABI. [cbindgen](https://crates.io/crates/cbindgen)

#### 4.3.2. Rust targets, NDK, MTE, and Apple hardening

- Stable Rust is 1.100.1 (2026-11-25). [stable manifest](https://static.rust-lang.org/dist/channel-rust-stable.toml)
- Tier 2 without host tools: `aarch64-apple-ios`, `aarch64-apple-ios-sim`, `x86_64-apple-ios`, `aarch64-linux-android`, `armv7-linux-androideabi`, `i686-linux-android`, `x86_64-linux-android`. [Rust platform support](https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support.md)
- Tier 3: `arm64e-apple-ios` (iOS 14.0+), `arm64e-apple-darwin`, `arm64e-apple-tvos`. For `arm64e-apple-ios`: "To compile for this target, you will need to build Rust with the target enabled." C code for the target must be built "with the same compiler and flags". [arm64e-apple-ios](https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support/arm64e-apple-ios.md)
- `arm64e.x1`: "arm64e.x1 introduces additional hardware security and performance instructions, including CPA2 for stronger MIE protection." Supported devices are iPhone with A20 Pro or later, Mac with M6 or later, and Apple Watch with S11 or later. [iOS 27 release notes](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes)
- Xcode enables the slice with "Enable Hardware-Checked Pointer Arithmetic Slice for All Targets" and the build setting `HARDWARE_CHECKED_POINTER_ARITHMETIC_SLICE`. Memory integrity enforcement is a prerequisite. Simulators cannot test it. [Apple Enhanced Security](https://developer.apple.com/documentation/xcode/enabling-enhanced-security-for-your-app)
- Rust and `arm64e.x1`: no such target is in the platform list. Inference: a Rust library can be built as `arm64` (Tier 2) or `arm64e` (Tier 3, custom toolchain) only. [Rust platform support](https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support.md)
- Hardware memory tagging on Apple devices needs A19 or later, or M5 or later. Soft mode is a separate entitlement (`…checked-allocations.soft-mode`). [Apple Enhanced Security](https://developer.apple.com/documentation/xcode/enabling-enhanced-security-for-your-app)
- Android NDK: the latest LTS is r30. Rust supports the most recent LTS NDK. [NDK downloads](https://developer.android.com/ndk/downloads), [Rust Android page](https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support/android.md)
- 16 KB pages: NDK r28 and higher align to 16 KB by default. NDK r27 and lower need `-Wl,-z,max-page-size=16384`. [16 KB pages](https://developer.android.com/guide/practices/page-sizes)
- MTE: Android supports SYNC and ASYNC modes and the manifest attribute `android:memtagMode=(off|default|sync|async)`. Stack tagging is available from Android 14 QPR3 and needs instrumentation. The page lists Pixel 8 to Pixel 10a as known MTE devices. [Android MTE](https://developer.android.com/ndk/guides/arm-mte)
- Rust MTE instrumentation: `-Zsanitizer=memtag`, target `aarch64-linux-android`, "requires hardware support and the `mte` target feature". The flag is in the unstable book. [Rust sanitizer docs](https://github.com/rust-lang/rust/blob/master/src/doc/unstable-book/src/compiler-flags/sanitizer.md)

#### 4.3.3. libcrux

- Repository: `celabshq/libcrux` (redirect from `cryspen/libcrux`), last push 2026-11-26. MSRV 1.89.0. `no_std` with a global allocator. [libcrux README](https://github.com/celabshq/libcrux/blob/main/Readme.md)
- Versions (all 2026-11-19): `libcrux` 0.0.7, `libcrux-ml-kem` 0.0.12, `libcrux-ml-dsa` 0.0.12, `libcrux-kem` 0.0.11, `libcrux-traits` 0.0.10. The README recommends the sub-crates, not the `libcrux` crate. [crates.io libcrux](https://crates.io/crates/libcrux), [libcrux README](https://github.com/celabshq/libcrux/blob/main/Readme.md)
- Verification badges: "pre-verification", "verified-hacl" (HACL* code; "Top-level Rust APIs in these crates accessing the code from HACL* may not be verified"), and "verified" (hax; panic freedom and functional correctness "where indicated"). [libcrux README](https://github.com/celabshq/libcrux/blob/main/Readme.md)
- ML-KEM: portable, AVX2, and NEON implementations; "verified" badge; constant-time is "best-effort, as there are no guarantees from the compiler", checked by inspection of generated assembly. A `check-secret-independence` feature gives compile-time checks. [ml-kem README](https://github.com/celabshq/libcrux/blob/main/libcrux-ml-kem/README.md)
- ML-DSA: variants 44, 65, 87; portable and AVX2 (no NEON implementation is stated); "verified" badge for field arithmetic, NTT, and serialization. [ml-dsa README](https://github.com/celabshq/libcrux/blob/main/libcrux-ml-dsa/README.md)
- X-Wing: `Algorithm::XWingKemDraft06` in `libcrux-kem` ("pre-verification"). Support for drafts 02 was dropped in 0.0.3. [kem README](https://github.com/celabshq/libcrux/blob/main/libcrux-kem/README.md), [kem CHANGELOG](https://github.com/celabshq/libcrux/blob/main/libcrux-kem/CHANGELOG.md)
- XChaCha20-Poly1305 is listed in `libcrux-chacha20poly1305`. [libcrux README](https://github.com/celabshq/libcrux/blob/main/Readme.md)
- Advisory policy: "Starting February 2026, we will issue GitHub security advisories for any releases whose CHANGELOG includes bug-fixes." [SECURITY.md](https://github.com/celabshq/libcrux/blob/main/SECURITY.md)
- RustSec 2026: `libcrux-ml-dsa` -0076, -0077, -0125, -0126; `libcrux-chacha20poly1305` -0124; `libcrux-psq` -0024, -0025; `libcrux-ecdh` -0023; `libcrux-ed25519` -0026, -0075. `libcrux-ml-kem` has no RustSec page. [RustSec libcrux-ml-dsa](https://rustsec.org/packages/libcrux-ml-dsa.html), [RustSec libcrux-chacha20poly1305](https://rustsec.org/packages/libcrux-chacha20poly1305.html)
- External analysis: "Verification Theatre" (N. Kobeissi, ePrint 2026/192) lists for ML-KEM "a wrong decompression constant, a missing inverse NTT, and a false serialization proof" and for ML-DSA "a wrong multiplication specification". The maintainer post of 2026-02-12 states that the guarantee "extends to the verified modules" and announces clearer advisory policies. I found no commissioned audit report. [ePrint 2026/192](https://eprint.iacr.org/2026/192), [maintainer post](https://pereq.eu/blog/strengths-and-limitations/)

#### 4.3.4. RustCrypto crates

| Crate | Version | Date | Audit statement | RustSec 2025-2026 |
| --- | --- | --- | --- | --- |
| [`ml-kem`](https://crates.io/crates/ml-kem) | 0.3.4 | 2026-10-31 | [Never independently audited](https://github.com/RustCrypto/KEMs/blob/master/ml-kem/README.md) | None |
| [`ml-dsa`](https://crates.io/crates/ml-dsa) | 0.1.2 | 2026-10-31 | [Never independently audited](https://github.com/RustCrypto/signatures/blob/master/ml-dsa/README.md) | [RUSTSEC-2025-0144](https://rustsec.org/advisories/RUSTSEC-2025-0144.html) |
| [`x-wing`](https://crates.io/crates/x-wing) | 0.1.1 | 2026-10-01 | [Never independently audited; matches draft 06](https://github.com/RustCrypto/KEMs/blob/master/x-wing/README.md) | None |
| [`p256`](https://crates.io/crates/p256) | 0.14.0 | 2026-07-03 | [Never independently audited; assembly not assessed for constant time](https://github.com/RustCrypto/elliptic-curves/blob/master/p256/README.md) | None |
| [`chacha20poly1305`](https://crates.io/crates/chacha20poly1305) | 0.11.0 | 2026-06-28 | [One NCC Group audit; includes XChaCha20Poly1305](https://github.com/RustCrypto/AEADs/blob/master/chacha20poly1305/README.md) | None |
| [`argon2`](https://crates.io/crates/argon2) | 0.6.0 | 2026-08-27 | No audit statement in the README | None |
| [`hkdf`](https://crates.io/crates/hkdf) | 0.13.0 | 2026-03-30 | No audit statement in the README | None |
| [`sha2`](https://crates.io/crates/sha2) | 0.11.2 | 2026-11-25 | No audit statement in the README | None (one advisory of 2021) |
| [`sha3`](https://crates.io/crates/sha3) | 0.12.0 | 2026-05-15 | No audit statement in the README | None |

- `ml-kem` 0.3.4: "Redact secret key material from `Debug` output", "Harden zeroization", "Harden reduction using newly-hardened `ctutils`". 0.3.3 (2026-10-17): "Eliminate secret-dependent CBD table lookups". [ml-kem CHANGELOG](https://github.com/RustCrypto/KEMs/blob/master/ml-kem/CHANGELOG.md)
- `ml-dsa` 0.1.2: "Fixed constant time issues", "Reject oversized contexts in `compute_mu`", "Return an error when signing exhausts rejection sampling". 0.1.0 is dated 2026-05-17. [ml-dsa CHANGELOG](https://github.com/RustCrypto/signatures/blob/master/ml-dsa/CHANGELOG.md)
- The NCC audit link in the `chacha20poly1305` README is a 2020 report. It does not cover version 0.11.0. [chacha20poly1305 README](https://github.com/RustCrypto/AEADs/blob/master/chacha20poly1305/README.md)

#### 4.3.5. aws-lc-rs

- `aws-lc-rs` 1.19.0 and `aws-lc-sys` 0.47.0, both 2026-10-28. [crates.io](https://crates.io/crates/aws-lc-rs)
- Build: non-FIPS needs a C/C++ compiler only and uses pre-generated bindings. FIPS needs CMake, Go, and sometimes bindgen. [requirements](https://github.com/aws/aws-lc-rs/blob/main/book/src/requirements/README.md)
- ML-KEM: `ML_KEM_512`, `ML_KEM_768`, `ML_KEM_1024` in `aws_lc_rs::kem`. [kem.rs](https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/src/kem.rs)
- ML-DSA: `ML_DSA_44`, `ML_DSA_65`, `ML_DSA_87` and `PqdsaKeyPair` in `aws_lc_rs::signature`. The `unstable` module still exists for other APIs and is "not covered by semver guarantees". [signature.rs](https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/src/signature.rs), [unstable.rs](https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/src/unstable.rs)
- Mobile: iOS and Android targets are in the CI table (build and tests for `aarch64-apple-ios`, `aarch64-apple-ios-sim`, `aarch64-linux-android`, `arm-linux-androideabi`, `armv7-linux-androideabi`; build only for `x86_64-apple-ios`, `i686-linux-android`, `x86_64-linux-android`). [platform support](https://github.com/aws/aws-lc-rs/blob/main/book/src/platform_support.md)
- FIPS: `aws-lc-fips-sys` binds to AWS-LC-FIPS 4.x (branch `fips-2025-09-12-lts`). [aws-lc-rs README](https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/README.md)
- Advisories of March 2026: `aws-lc-sys` RUSTSEC-2026-0044 to -0048; `aws-lc-fips-sys` -0042 and -0043. They concern X.509, PKCS7, CRL, and AES-CCM tag timing. [RustSec aws-lc-sys](https://rustsec.org/packages/aws-lc-sys.html), [RustSec aws-lc-fips-sys](https://rustsec.org/packages/aws-lc-fips-sys.html)

#### 4.3.6. HPKE with X-Wing, and the draft revisions

- X-Wing: `draft-connolly-cfrg-xwing-kem-11`, 2026-09-23, expires 2027-03-27. [datatracker](https://datatracker.ietf.org/doc/draft-connolly-cfrg-xwing-kem/)
- PQ HPKE: `draft-ietf-hpke-pq-05`, 2026-07-06, expires 2027-01-07. [datatracker](https://datatracker.ietf.org/doc/draft-ietf-hpke-pq/)
- Related drafts: `draft-irtf-cfrg-concrete-hybrid-kems-04` (2026-07-24), `draft-irtf-cfrg-hybrid-kems-12` (2026-07-24), `draft-ietf-hpke-hpke-06` (2026-11-18). [concrete hybrid KEMs](https://datatracker.ietf.org/doc/draft-irtf-cfrg-concrete-hybrid-kems/), [hybrid KEMs](https://datatracker.ietf.org/doc/draft-irtf-cfrg-hybrid-kems/), [HPKE bis](https://datatracker.ietf.org/doc/draft-ietf-hpke-hpke/)
- X-Wing change log in revision 11 (Appendix G). Since 04: label moved to the end, SHAKE-256 to stretch the seed, HPKE codepoint added. Since 05: HPKE/TLS codepoint requests changed, X.509 text. Since 06: ASN.1 module, "we request number of bits from SHAKE-256 instead of number of bytes", PEM header. Since 07: editorial. Inference: revisions 04 and 05 are not safe to treat as equal to 06; revisions 06 to 11 are equal at the KEM level. [rev 11](https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-11.txt)
- Test vector check done for this report: in both revision texts the first vector has seed `7f9c2ba4e88f827d6160455…`, the same eseed, and the same shared secret `d2df0522128f09dd8e2c92b1…`. The public key and ciphertext fields were not compared in full, because page breaks cut my extraction. [rev 06](https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-06.txt), [rev 11](https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-11.txt)

| Implementation | Version | X-Wing revision stated | PQ HPKE revision stated | Source |
| --- | --- | --- | --- | --- |
| Apple CryptoKit `XWingMLKEM768X25519` | iOS SDK | 06 | Not stated on the page | [CryptoKit](https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519) |
| `hpke-rs` | 0.8.1 (2026-11-19) | 06 | 04 (libcrux provider, feature flag) | [README](https://github.com/celabshq/libcrux/blob/main/crates/protocols/hpke/Readme.md), [CHANGELOG](https://github.com/celabshq/libcrux/blob/main/crates/protocols/hpke/CHANGELOG.md) |
| `hpke` (rozbb) | 0.15.2 (2026-11-26) | 10 | 04 | [README](https://github.com/rozbb/rust-hpke/blob/main/README.md) |
| RustCrypto `x-wing` (KEM only) | 0.1.1 (2026-10-01) | 06 | Not applicable | [README](https://github.com/RustCrypto/KEMs/blob/master/x-wing/README.md) |
| `libcrux-kem` (KEM only) | 0.0.11 (2026-11-19) | 06 | Not applicable | [README](https://github.com/celabshq/libcrux/blob/main/libcrux-kem/README.md) |

- `hpke-rs` 0.8.0 names the hybrid KEM `MLKEM768-X25519` with ID `0x647a` "via X-Wing draft-06" and adds SHAKE128/SHAKE256 single-stage KDFs. 0.5.0 corrected the X-Wing algorithm ID. 0.6.0 added zeroization of the context and ephemeral keys. [hpke-rs CHANGELOG](https://github.com/celabshq/libcrux/blob/main/crates/protocols/hpke/CHANGELOG.md)
- `hpke` (rozbb): default features `getrandom`, `alloc`, `chacha`, `x25519`, `mlkem`. Audit history: no paid audit; Cloudflare reviewed version 0.8. [rust-hpke README](https://github.com/rozbb/rust-hpke/blob/main/README.md)

#### 4.3.7. zeroize and secrecy

- `zeroize` 1.9.2 (2026-11-17). Guarantee: the zeroing "prevent[s] the compiler from eliminating writes using volatile operations or, on supported targets, assembly optimization barriers". Limits: microarchitectural leaks, stack spills, moves, reallocation of `Vec`/`String`, registers, no `mlock`. The crate has `zeroize_stack` and recommends heap storage and `Pin`. [zeroize source docs](https://github.com/RustCrypto/utils/blob/master/zeroize/src/lib.rs)
- `secrecy` 0.10.3 (2024-10-09). `SecretBox<T>` limits exposure to the `ExposeSecret` trait, blocks debug logging of the value, and wipes on drop through `zeroize`. With `serde`, it "doesn't guarantee" that no extra copy is made. [secrecy README](https://github.com/iqlusioninc/crates/blob/main/secrecy/README.md)

#### 4.3.8. Deterministic CBOR

| Crate | Version | Deterministic encode | Rejects non-deterministic input | Depth limit | `no_std` |
| --- | --- | --- | --- | --- | --- |
| [`ciborium`](https://crates.io/crates/ciborium) | 0.2.2 (2024-01-24) | Not stated; a `canonical` module orders keys per RFC 7049 §3.9 / RFC 8949 §4.2.3 | Not found | Yes, default 256, configurable ([de/mod.rs](https://github.com/enarx/ciborium/blob/main/ciborium/src/de/mod.rs)) | Not checked |
| [`minicbor`](https://crates.io/crates/minicbor) | 2.3.1 (2026-10-18) | Not stated | Not found in [decoder.rs](https://github.com/twittner/minicbor/blob/develop/minicbor/src/decode/decoder.rs) | Not found (pull decoder; the caller recurses) | Yes; `alloc` is optional ([lib.rs](https://github.com/twittner/minicbor/blob/develop/minicbor/src/lib.rs)) |
| [`cbor4ii`](https://crates.io/crates/cbor4ii) | 1.2.5 (2026-11-16) | Not stated | Not found | Yes, in the serde decoder ([README](https://github.com/quininer/cbor4ii/blob/master/README.md)) | Not checked |
| [`dcbor`](https://crates.io/crates/dcbor) | 0.25.2 (2026-03-16) | Yes (dCBOR profile) | Yes (`NonCanonicalNumeric`, `NonCanonicalString`, duplicate keys per profile) | Not found in [decode.rs](https://github.com/BlockchainCommons/bc-dcbor-rust/blob/master/src/decode.rs) | Feature `no_std` ([Cargo.toml](https://github.com/BlockchainCommons/bc-dcbor-rust/blob/master/Cargo.toml)) |

- "Not found" means that a keyword search of the named file gave no match. It is not proof of absence.
- dCBOR is `draft-mcnally-deterministic-cbor-18` (2026-08-10). CDE is `draft-ietf-cbor-cde-13` (2026-04-16). dCBOR requires NFC text strings and numeric reduction on top of CDE. The specification prohibits floats, so only the NFC rule changes behaviour. [dCBOR draft](https://datatracker.ietf.org/doc/draft-mcnally-deterministic-cbor/), [CDE draft](https://datatracker.ietf.org/doc/draft-ietf-cbor-cde/), [dcbor README](https://github.com/BlockchainCommons/bc-dcbor-rust/blob/master/README.md)
- `dcbor` pulls `chrono`, `hex`, `unicode-normalization`, and `half` as non-optional dependencies. That is relevant to criterion 8 of CRYPTOGRAPHY §14.1. [dcbor Cargo.toml](https://github.com/BlockchainCommons/bc-dcbor-rust/blob/master/Cargo.toml)

#### 4.3.9. Storage

- `rusqlite` 0.43.0 (2026-11-15). Minimum SQLite 3.45.3. The `bundled` feature compiles SQLite 3.54.1 with the `cc` crate, so a C compiler is needed. `LIBSQLITE3_FLAGS` sets compile-time options. [rusqlite README](https://github.com/rusqlite/rusqlite/blob/master/README.md)
- SQLCipher: feature `sqlcipher` links a system SQLCipher; `bundled-sqlcipher` "links against a system-installed crypto library on native targets"; `bundled-sqlcipher-vendored-openssl` vendors OpenSSL. [rusqlite README](https://github.com/rusqlite/rusqlite/blob/master/README.md)
- Durability: "FULL is atomic, consistent, isolated, and durable (ACID) in WAL mode." In rollback mode, FULL "is not necessarily durable across a power loss"; EXTRA is recommended for that case. "Transactions are durable across application crashes regardless of the synchronous setting or journal mode." [SQLite pragma](https://www.sqlite.org/pragma.html)
- `PRAGMA fullfsync` and `PRAGMA checkpoint_fullfsync` default to off. [SQLite pragma](https://www.sqlite.org/pragma.html)
- The WAL file "is part of the persistent state" of the database. This agrees with ARCHITECTURE §10.4. [SQLite WAL](https://www.sqlite.org/wal.html)
- Storage that does not honor sync requests can lose or corrupt data after power loss; "There is no way for SQLite to" detect it. [How to corrupt](https://www.sqlite.org/howtocorrupt.html)
- Advisory: `libsqlite3-sys` RUSTSEC-2026-0459 (C SQLite CVE, reported 2026-10-30, CVSS 6.8, patched in 0.39.0). [RUSTSEC-2026-0459](https://rustsec.org/advisories/RUSTSEC-2026-0459.html)

#### 4.3.10. Protocol and code verification tools

- Tamarin 1.12.0 (2026-03-07). [Tamarin releases](https://github.com/tamarin-prover/tamarin-prover/releases)
- ProVerif 2.05 is the latest opam version. The release date was not verified; the ProVerif home page returned no readable text to my fetch. [ProVerif on opam](https://opam.ocaml.org/packages/proverif/)
- Post-quantum KEM modelling: "Keeping Up with the KEMs" gives symbolic KEM models with binding properties as a Tamarin library, and can "automatically derive the minimal binding properties required from the KEM". This is from a search summary of the ePrint page. [ePrint 2023/1933](https://eprint.iacr.org/2023/1933)
- hax: `cargo-hax` 0.5.0 and `hax-lib` 0.5.0 (2026-11-09), repository `pereq-dev/hax`. It translates "a large subset of Rust" to Lean, F*, or Rocq; ProVerif and SSProve backends are listed. [hax README](https://github.com/pereq-dev/hax/blob/main/README.md), [hax-lib](https://crates.io/crates/hax-lib)
- F* v2026.11.29 (2026-11-29). [F* releases](https://github.com/FStarLang/FStar/releases)
- Aeneas: no tagged release; last push 2026-11-29; backends F*, Coq, HOL4, Lean. [Aeneas README](https://github.com/AeneasVerif/aeneas/blob/main/README.md)
- State machines: TLA+ tools v1.7.4 (2024-08-05); Stateright 0.31.0 (2025-07-27); Kani 0.68.0 (2026-09-16). [TLA+ releases](https://github.com/tlaplus/tlaplus/releases), [Stateright](https://crates.io/crates/stateright), [Kani releases](https://github.com/model-checking/kani/releases)

#### 4.3.11. Testing and supply chain

- `cargo-fuzz` 0.13.2 (2026-06-09) and `libfuzzer-sys` 0.4.13 (2026-06-04). Unix-like hosts on x86-64 and AArch64, nightly compiler, C++11 compiler. [cargo-fuzz README](https://github.com/rust-fuzz/cargo-fuzz/blob/main/README.md), [libfuzzer-sys](https://crates.io/crates/libfuzzer-sys)
- `proptest` 1.12.0 (2026-10-10). [proptest](https://crates.io/crates/proptest)
- `cargo-audit` 0.23.0 (2026-11-10), `cargo-deny` 0.22.2 (2026-11-27), `cargo-vet` 0.10.3 (2026-10-22). [cargo-audit](https://crates.io/crates/cargo-audit), [cargo-deny](https://crates.io/crates/cargo-deny), [cargo-vet](https://crates.io/crates/cargo-vet)
- `cargo-auditable` 0.7.8 (2026-11-25) embeds the dependency list in the binary. Official support is Linux, Windows, and macOS; WebAssembly since 0.6.3; other ELF targets untested. [cargo-auditable README](https://github.com/rust-secure-code/cargo-auditable/blob/master/README.md)
- `cargo-cyclonedx` 0.5.10 (2026-11-06) for SBOM output. [cargo-cyclonedx](https://crates.io/crates/cargo-cyclonedx)
- `cargo-ndk` 4.1.2 (2025-08-09) for Android builds. [cargo-ndk](https://crates.io/crates/cargo-ndk)
- Reproducible builds: Cargo `trim-paths` is unstable. UniFFI 0.33.0 fixed a non-reproducible `uniffi_bindgen` build (`#[derive(Node)]` order). [Cargo unstable features](https://doc.rust-lang.org/cargo/reference/unstable.html), [UniFFI CHANGELOG](https://github.com/mozilla/uniffi-rs/blob/main/CHANGELOG.md)

#### 4.3.12. Interoperability test vectors

- NIST ACVP: `usnistgov/ACVP-Server`, directory `gen-val/json-files`, latest release v1.1.0.43 (2026-08-12). Folders: `ML-KEM-keyGen-FIPS203`, `ML-KEM-encapDecap-FIPS203`, `ML-DSA-keyGen-FIPS204`, `ML-DSA-sigGen-FIPS204`, `ML-DSA-sigVer-FIPS204`, also `ECDSA-SigVer-FIPS186-5` and `SLH-DSA-*`. [ACVP json-files](https://github.com/usnistgov/ACVP-Server/tree/master/gen-val/json-files)
- Wycheproof (`C2SP/wycheproof`, last push 2026-11-29) has ML-DSA and ML-KEM vectors, HPKE vectors with ML-KEM and X25519, XChaCha20-Poly1305, and ECDSA P-256 in DER and P1363 form. It has no X-Wing vectors. [Wycheproof testvectors_v1](https://github.com/C2SP/wycheproof/tree/main/testvectors_v1)
- X-Wing: test vectors are in the draft appendix; the draft repository is `dconnolly/draft-connolly-cfrg-xwing-kem`. [rev 11](https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-11.txt), [draft repository](https://github.com/dconnolly/draft-connolly-cfrg-xwing-kem)
- HPKE: RFC 9180 vectors come from `cfrg/draft-irtf-cfrg-hpke`; PQ vectors from `hpkewg/hpke-pq`; hybrid vectors from `cfrg/draft-irtf-cfrg-concrete-hybrid-kems`. The `hpke` crate tests against these three sets. [rust-hpke README](https://github.com/rozbb/rust-hpke/blob/main/README.md), [hpkewg/hpke-pq](https://github.com/hpkewg/hpke-pq)

#### 4.3.13. Experience reports

- Signal libsignal (v0.108.7, 2026-11-24): the Rust code is "exposed as a Java, Swift, or TypeScript library". `libsignal-bridge` uses `#[bridge_fn]` and `#[bridge_io]` proc macros that emit `ffi`, `jni`, and `node` entry points. The JNI, C, and Node bridge layers are "subject to change without notice". [libsignal README](https://github.com/signalapp/libsignal/blob/main/README.md), [bridge README](https://github.com/signalapp/libsignal/blob/main/rust/bridge/README.md)
- Mozilla application-services (v162.0, 2026-11-19): components use UniFFI "to generate API wrappers for multiple languages, such as Kotlin and Swift"; consumers are Firefox for Android and Firefox for iOS. [application-services README](https://github.com/mozilla/application-services/blob/main/README.md)
- Bitwarden `sdk-internal` (Rust crates v4.0.0, 2026-09-28): `bitwarden-uniffi` gives the mobile bindings with UniFFI; the crate types are `lib`, `staticlib`, `cdylib`; web clients use `bitwarden-wasm-internal`. [sdk-internal README](https://github.com/bitwarden/sdk-internal/blob/main/README.md), [bitwarden-uniffi Cargo.toml](https://github.com/bitwarden/sdk-internal/blob/main/crates/bitwarden-uniffi/Cargo.toml)
- 1Password: `typeshare` converts Rust types to Swift, Kotlin, and TypeScript with serde-based serialization "on both sides of the FFI". The 1Password 8 post describes one shared non-UI codebase; the fetched text did not name the binding tool. [typeshare](https://github.com/1Password/typeshare), [1Password 8 post](https://1password.com/blog/1password-8-the-story-so-far)
- Proton Mail: not verified (finding 40). [Proton blog](https://proton.me/blog/next-generation-proton-mail-mobile-apps)

### 4.4. Sources

- https://crates.io/crates/uniffi (and the crates.io API records of each crate named in this report)
- https://github.com/mozilla/uniffi-rs/blob/v0.33.0/CHANGELOG.md
- https://github.com/mozilla/uniffi-rs/blob/main/CHANGELOG.md
- https://mozilla.github.io/uniffi-rs/latest/futures.html
- https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html
- https://mozilla.github.io/uniffi-rs/latest/kotlin/configuration.html
- https://mozilla.github.io/uniffi-rs/latest/swift/overview.html
- https://mozilla.github.io/uniffi-rs/latest/swift/xcode.html
- https://mozilla.github.io/uniffi-rs/latest/swift/configuration.html
- https://github.com/boltffi/boltffi/blob/main/README.md
- https://github.com/gobley/gobley/blob/main/README.md
- https://github.com/chinedufn/swift-bridge
- https://crates.io/crates/swift-bridge
- https://crates.io/crates/diplomat
- https://crates.io/crates/cbindgen
- https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support.md
- https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support/arm64e-apple-ios.md
- https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support/android.md
- https://github.com/rust-lang/rust/blob/master/src/doc/unstable-book/src/compiler-flags/sanitizer.md
- https://github.com/rust-lang/rust/issues/73628
- https://github.com/rust-lang/rust/issues?q=%22arm64e.x1%22
- https://static.rust-lang.org/dist/channel-rust-stable.toml
- https://static.rust-lang.org/dist/channel-rust-nightly.toml
- https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes
- https://developer.apple.com/documentation/xcode/enabling-enhanced-security-for-your-app
- https://developer.apple.com/documentation/cryptokit/xwingmlkem768x25519
- https://developer.android.com/guide/practices/page-sizes
- https://developer.android.com/ndk/guides/arm-mte
- https://developer.android.com/ndk/downloads
- https://github.com/celabshq/libcrux
- https://github.com/celabshq/libcrux/blob/main/Readme.md
- https://github.com/celabshq/libcrux/blob/main/SECURITY.md
- https://github.com/celabshq/libcrux/blob/main/libcrux-ml-kem/README.md
- https://github.com/celabshq/libcrux/blob/main/libcrux-ml-dsa/README.md
- https://github.com/celabshq/libcrux/blob/main/libcrux-kem/README.md
- https://github.com/celabshq/libcrux/blob/main/libcrux-kem/CHANGELOG.md
- https://github.com/celabshq/libcrux/blob/main/crates/protocols/hpke/Readme.md
- https://github.com/celabshq/libcrux/blob/main/crates/protocols/hpke/CHANGELOG.md
- https://github.com/pereq-dev/hax
- https://github.com/pereq-dev/hax/blob/main/README.md
- https://pereq.eu/blog/strengths-and-limitations/
- https://eprint.iacr.org/2026/192
- https://eprint.iacr.org/2023/1933
- https://rustsec.org/packages/libcrux-ml-dsa.html
- https://rustsec.org/packages/libcrux-chacha20poly1305.html
- https://rustsec.org/packages/hpke-rs.html
- https://rustsec.org/packages/aws-lc-sys.html
- https://rustsec.org/packages/aws-lc-fips-sys.html
- https://rustsec.org/advisories/RUSTSEC-2025-0144.html
- https://rustsec.org/advisories/RUSTSEC-2026-0069.html
- https://rustsec.org/advisories/RUSTSEC-2026-0070.html
- https://rustsec.org/advisories/RUSTSEC-2026-0071.html
- https://rustsec.org/advisories/RUSTSEC-2026-0072.html
- https://rustsec.org/advisories/RUSTSEC-2026-0076.html
- https://rustsec.org/advisories/RUSTSEC-2026-0077.html
- https://rustsec.org/advisories/RUSTSEC-2026-0124.html
- https://rustsec.org/advisories/RUSTSEC-2026-0125.html
- https://rustsec.org/advisories/RUSTSEC-2026-0126.html
- https://rustsec.org/advisories/RUSTSEC-2026-0459.html
- https://rustsec.org/advisories/RUSTSEC-2026-0620.html
- https://github.com/RustCrypto/KEMs/blob/master/ml-kem/README.md
- https://github.com/RustCrypto/KEMs/blob/master/ml-kem/CHANGELOG.md
- https://github.com/RustCrypto/KEMs/blob/master/x-wing/README.md
- https://github.com/RustCrypto/signatures/blob/master/ml-dsa/README.md
- https://github.com/RustCrypto/signatures/blob/master/ml-dsa/CHANGELOG.md
- https://github.com/RustCrypto/elliptic-curves/blob/master/p256/README.md
- https://github.com/RustCrypto/AEADs/blob/master/chacha20poly1305/README.md
- https://github.com/RustCrypto/password-hashes/blob/master/argon2/README.md
- https://github.com/RustCrypto/KDFs/blob/master/hkdf/README.md
- https://github.com/RustCrypto/hashes/blob/master/sha2/README.md
- https://github.com/RustCrypto/hashes/blob/master/sha3/README.md
- https://github.com/RustCrypto/utils/blob/master/zeroize/src/lib.rs
- https://github.com/iqlusioninc/crates/blob/main/secrecy/README.md
- https://github.com/iqlusioninc/crates/blob/main/secrecy/src/lib.rs
- https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/README.md
- https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/Cargo.toml
- https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/src/kem.rs
- https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/src/signature.rs
- https://github.com/aws/aws-lc-rs/blob/main/aws-lc-rs/src/unstable.rs
- https://github.com/aws/aws-lc-rs/blob/main/book/src/platform_support.md
- https://github.com/aws/aws-lc-rs/blob/main/book/src/requirements/README.md
- https://github.com/rozbb/rust-hpke/blob/main/README.md
- https://github.com/rozbb/rust-hpke/blob/main/CHANGELOG.md
- https://datatracker.ietf.org/doc/draft-connolly-cfrg-xwing-kem/
- https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-11.txt
- https://www.ietf.org/archive/id/draft-connolly-cfrg-xwing-kem-06.txt
- https://datatracker.ietf.org/doc/draft-ietf-hpke-pq/
- https://datatracker.ietf.org/doc/draft-ietf-hpke-hpke/
- https://datatracker.ietf.org/doc/draft-irtf-cfrg-concrete-hybrid-kems/
- https://datatracker.ietf.org/doc/draft-irtf-cfrg-hybrid-kems/
- https://datatracker.ietf.org/doc/draft-ietf-cbor-cde/
- https://datatracker.ietf.org/doc/draft-mcnally-deterministic-cbor/
- https://github.com/enarx/ciborium/blob/main/ciborium/src/de/mod.rs
- https://github.com/enarx/ciborium/blob/main/ciborium/src/value/canonical.rs
- https://github.com/twittner/minicbor/blob/develop/minicbor/src/lib.rs
- https://github.com/twittner/minicbor/blob/develop/minicbor/src/decode/decoder.rs
- https://github.com/quininer/cbor4ii/blob/master/README.md
- https://github.com/BlockchainCommons/bc-dcbor-rust/blob/master/README.md
- https://github.com/BlockchainCommons/bc-dcbor-rust/blob/master/Cargo.toml
- https://github.com/BlockchainCommons/bc-dcbor-rust/blob/master/src/decode.rs
- https://github.com/rusqlite/rusqlite/blob/master/README.md
- https://www.sqlite.org/pragma.html
- https://www.sqlite.org/wal.html
- https://www.sqlite.org/howtocorrupt.html
- https://github.com/tamarin-prover/tamarin-prover/releases
- https://opam.ocaml.org/packages/proverif/
- https://github.com/FStarLang/FStar/releases
- https://github.com/AeneasVerif/aeneas/blob/main/README.md
- https://github.com/tlaplus/tlaplus/releases
- https://github.com/model-checking/kani/releases
- https://crates.io/crates/stateright
- https://github.com/rust-fuzz/cargo-fuzz/blob/main/README.md
- https://github.com/rust-secure-code/cargo-auditable/blob/master/README.md
- https://doc.rust-lang.org/cargo/reference/unstable.html
- https://github.com/C2SP/wycheproof/tree/main/testvectors_v1
- https://github.com/usnistgov/ACVP-Server/tree/master/gen-val/json-files
- https://github.com/dconnolly/draft-connolly-cfrg-xwing-kem
- https://github.com/hpkewg/hpke-pq
- https://github.com/signalapp/libsignal/blob/main/README.md
- https://github.com/signalapp/libsignal/blob/main/rust/bridge/README.md
- https://github.com/mozilla/application-services/blob/main/README.md
- https://github.com/bitwarden/sdk-internal/blob/main/README.md
- https://github.com/bitwarden/sdk-internal/blob/main/crates/bitwarden-uniffi/Cargo.toml
- https://github.com/1Password/typeshare
- https://1password.com/blog/1password-8-the-story-so-far
- https://proton.me/blog/next-generation-proton-mail-mobile-apps (not readable; search summary only)

## 5. Carriers, serverless operation, and censorship context

Research date: 2026-11-30. Method: each fact below was fetched in this run. About 60 web calls were used (the budget was about 45). The label "search summary" marks a fact that came from a search result summary and whose page was not opened. The label "Inference" marks a conclusion of this report, not a statement of a source.

### 5.1. Summary

- **Confirmed.** The reason for "no backend" in ARCHITECTURE §1.4 is correct. Human Rights Watch (2026-03-31) and Filterwatch (2026-03-10) describe shutdowns in which only a list of approved services stays reachable. The state messenger MAX is on the Russian list. Telegram is not.
- **Confirmed.** A capsule and the two signatures do not fit into one QR symbol. The largest symbol (version 40, level L) holds 2,953 bytes. A 7,000-byte capsule needs 3 symbols at version 40-L and 6 to 17 symbols at versions 15 to 25.
- **New.** The premise of CRYPTOGRAPHY §13 ("only a voice call or SMS is available") is not always true. Iran blocked SMS for about eight days in January 2026. HRW reports "cell networks shutdown" in Russian regions. Only the in-person channel is a guaranteed floor.
- **New.** Under a whitelist, the messengers that still work are state-aligned (MAX in Russia; Bale, Eitaa, Rubika in Iran). An audit found no end-to-end encryption in the three Iranian apps. The specification says that a carrier can recognize Pact data (§8.3, §16.2). It does not state the user risk that follows from this in such a carrier.
- **New.** Store removal is a measured risk. Apple removed 1,213 apps at the request of Roskomnadzor in 2025 (171 in 2024). ARCHITECTURE §3.2 puts distribution outside the design; no other section covers it.
- **New.** Prior art exists for the open decisions in §19: Multipart UR (fountain-coded QR frames), OpenPGP key revocation signatures (a revocation that binds to the key only, not to a chain state), and OCRA signature modes. BEP 44 and Nostr do not fit the dual-signature size or the profile.
- **New.** Briar entered maintenance mode on 2026-07-09 and names unreliable background operation as a long-standing problem. Briar has no iOS version for the same reason. This supports the Pact decision not to depend on background operation.
- **Confirmed.** The voice code parameters are in line with NIST SP 800-63B-4: at least six decimal digits, a validity of at most 10 minutes for out-of-band secrets, and at most 100 consecutive failed attempts. The 8-digit code of §13.2 is above the minimum. The attempt limit in §13.3 has no number yet.
- **Not verifiable in this run.** PSD2 dynamic linking (EUR-Lex did not return the text), the status of Signal, Viber, and FaceTime in Russia, MAX encryption and pre-installation, the June 2025 shutdown in Iran, sanctions effects on developer accounts, Freedom on the Net 2026, Session, and the per-message length limits of messengers.

### 5.2. Findings

| # | Claim in the specification (file §) | Verdict | Evidence | Proposed action |
| --- | --- | --- | --- | --- |
| 1 | "Some networks permit only a list of approved domestic services during a shutdown, for example the shutdowns in Russia and Iran in 2026." (ARCHITECTURE §1.4) | Confirmed | HRW: authorities announced "whitelists" of sites that stay accessible; MAX is on the lists, Telegram is not. [HRW, 2026-03-31](https://www.hrw.org/news/2026/03/31/russia-internet-shutdowns-escalate). Filterwatch: near-total international blackout from 2026-02-28, the National Information Network stays active, "service and user-level whitelisting". [Filterwatch, 2026-03-10](https://filter.watch/english/2026/03/10/investigative-report-irans-strategic-internet-shutdown-of-february-28/) | No change. Optional: add that HRW reports that whitelisted sites also fail at times and that shutdowns without whitelist access occur. |
| 2 | "Network shutdown, or a list of permitted services … each carrier that still works" (ARCHITECTURE §3.2) | New information | The carriers that still work are state-aligned. HRW: MAX is listed because it "cooperated with Russian state bodies via closed channels". An OTF audit found that Bale, Eitaa, and Rubika have no end-to-end encryption (search summary of [Filterwatch, 2024-12-17](https://filter.watch/english/2024/12/17/investigative-report-december-iranian-messaging-apps/)). Mediazona: MAX reported to its servers whether a VPN was active. [Mediazona, 2026-04-07](https://en.zona.media/article/2026/04/07/russian_internet_censorship_2026) | Add a row to §3.2, or text to §16.2: a state-operated carrier can read every non-Pact byte, can recognize a capsule, and can link it to a verified account. State the user risk. Decide if a less recognizable representation is a requirement or a non-goal. |
| 3 | "The carrier sees who exchanges Pact data, and it can delay, block, or hide messages" (ARCHITECTURE §3.2, §16.2) | Confirmed | Same sources as #2. Filterwatch: Iranian authorities sent SMS from the sender "POLICE" to users who tried to reach the international internet. [Filterwatch, 2026-03-10](https://filter.watch/english/2026/03/10/investigative-report-irans-strategic-internet-shutdown-of-february-28/) | No change of the claim. See #2 for the missing consequence. |
| 4 | "A capsule is larger than the capacity of one QR code, so the image representation uses several codes." (ARCHITECTURE §8.3) | Confirmed | Version 40 binary capacity: L 2,953, M 2,331, Q 1,663, H 1,273 bytes. [Denso Wave, version table 31-40](https://www.qrcode.com/en/about/versionPage/versionPage31_40.html) | Add the numbers. State the symbol count for the target version (see §5.3.1). |
| 5 | "The two signatures do not fit into one QR code, so the paper copy has several codes." (ARCHITECTURE §11.9) | Confirmed | 4,691 bytes > 2,953 bytes (same Denso Wave table). | No change. |
| 6 | "QR code … Framing, limits, and frame assembly need verification" (ARCHITECTURE §8.2, §19) | New information | Multipart UR: fixed-rate parts, then fountain-coded parts, CRC-32 of the whole message in each part. [BCR-2020-005, v2.1.0, revised 2023-08-21](https://github.com/BlockchainCommons/Research/blob/master/papers/bcr-2020-005-ur.md). txqr: Luby transform, record of about 25 kbps (13 KB in 501 ms, 12 FPS, 1,850 bytes per symbol, low error correction). [txqr author, 2018-12-01](https://divan.github.io/posts/fountaincodes/) | Evaluate a UR-style framing for the animated case. For a still image and for paper, use a fixed sequence (index, total, message checksum), because a fountain code gives no benefit there. |
| 7 | "text in an armored encoding, which the user can paste into a message" (ARCHITECTURE §8.3, §19) | New information | Base45: 2 bytes become 3 characters; the output can contain characters that are not URL-safe. [RFC 9285, August 2022](https://www.rfc-editor.org/rfc/rfc9285.txt). Bech32: a string is at most 90 characters. [BIP-173](https://github.com/bitcoin/bips/blob/master/bip-0173.mediawiki). Bytewords minimal: 2 characters per byte. [BCR-2020-012](https://github.com/BlockchainCommons/Research/blob/master/papers/bcr-2020-012-bytewords.md) | Bech32 is not usable for a capsule. Base64url is the smallest common text form (about 9,334 characters for 7,000 bytes; Inference). Check the message length limits of the target messengers before the decision; this run did not check them. |
| 8 | "Bluetooth LE: Primary radio channel between devices that are near each other, also between iOS and Android" (ARCHITECTURE §8.2, §8.4) | Not verifiable | No controlled iOS-Android measurement was found. Forum and vendor numbers (search summaries, pages not opened): 82 to 160 kbps for GATT on iPhones with the 1M PHY ([Infineon](https://community.infineon.com/t5/ModusToolbox-Blog/BLE-Throughput-Rate-Benchmark-Test-for-Cypress-BT-SoCs/bc-p/267238)); about 60 KB/s for L2CAP with iOS as central ([Apple forum](https://developer.apple.com/forums/thread/723218)). | Keep the claim as a candidate. A 7 KB capsule needs about one second at the lowest number (Inference), so GATT is sufficient and L2CAP is optional. Add a device test to §17.4. |
| 9 | "The Bluetooth LE profile, its background behavior on the two platforms, and the session binding are open decisions" (ARCHITECTURE §8.4) | New information | From parallel research: a backgrounded iOS peripheral is discoverable only by a scanning iOS device. Inference: an Android central cannot find a backgrounded iOS peripheral by service UUID. Thus in an iOS-Android pair, the iOS device is in the foreground, or it is the central and the Android device advertises. On Apple platforms the L2CAP PSM is dynamic and must be published, for example in a GATT characteristic (search summary, [blew example](https://docs.rs/crate/blew/0.2.2/source/examples/l2cap_server.rs)). | Record the role rule in the BLE profile decision. The QR-first flow of §8.4 already puts the two apps in the foreground. |
| 10 | "Pact sends no push notifications … a response can take hours" (ARCHITECTURE §9.3, §16.3) | Confirmed | Briar: an iOS version is "probably not" possible because Briar must run in the background (search summary of the [Briar FAQ](https://code.briarproject.org/briar/briar/-/wikis/FAQ)). Briar names "unreliable background operation on Android" as a long-standing issue. [Briar, 2026-07-09](https://briarproject.org/news/2026-maintenance-mode/) | No change. The design does not depend on background operation. |
| 11 | "Removal of the application from a store: No protection in the protocol. The distribution of the application is outside this design" (ARCHITECTURE §3.2) | New information | Apple removed 2,045 apps on government request in 2025; 1,213 of them for Roskomnadzor; China 196. [Meduza, 2026-05-25, cites the Apple transparency report](https://meduza.io/en/news/2026/05/25/apple-removed-1-213-apps-at-russia-s-internet-regulator-s-request-in-2025). Apple removes VPN apps from the Russian store "on a near-monthly basis". [Mediazona, 2026-04-07](https://en.zona.media/article/2026/04/07/russian_internet_censorship_2026). The bitchat repository reports takedown demands and publishes a build verification procedure. [bitchat README](https://github.com/permissionlesstech/bitchat/blob/main/README.md) | Add a distribution item to §19: reproducible builds, a per-release hash manifest, and the Android developer verification schedule from the parallel research. |
| 12 | "SMS is not a capsule carrier. The two signatures and the X-Wing ciphertext alone are 5811 bytes" (ARCHITECTURE §8.2) | Confirmed | 4,691 + 1,120 = 5,811 (arithmetic on CRYPTOGRAPHY §3.5). The SMS segment size was not fetched in this run. | No change. |
| 13 | "networks where no data carrier works and only a voice call or SMS is available" (CRYPTOGRAPHY §13.1) | New information | Iran restored SMS on 2026-01-17 "after eight days of near-total internet disruption"; domestic apps came back in a second phase. [Al Jazeera, 2026-01-17](https://www.aljazeera.com/news/2026/1/17/iran-restores-sms-as-phased-rollback-of-internet-blackout-begins). HRW names "cell networks shutdown" in Russian regions. [HRW, 2026-03-31](https://www.hrw.org/news/2026/03/31/russia-internet-shutdowns-escalate) | State in §13.1 that voice and SMS are not guaranteed during a shutdown. In Iran the domestic data network returned before the international one, so the share-sheet carrier can return before, or together with, SMS. |
| 14 | "A challenge-response code over transaction data is an established construction, and OCRA is one example." (CRYPTOGRAPHY §13.1) | Confirmed | RFC 6287 (June 2011, Informational) has signature modes (§7.3 "Plain Signature", "Signature with Server Authentication") for a "short-signature computation for authenticating transaction". Truncation is 4 to 10 digits; 4 digits are "not recommended in the general case". [RFC 6287](https://www.rfc-editor.org/rfc/rfc6287.txt) | No change. Optional: note that the OCRA default is HMAC-SHA-1; the Pact candidate uses HMAC-SHA-512. |
| 15 | "8 decimal digits"; "The mode needs a limit on attempts, a challenge that is used one time, and a short validity period." (CRYPTOGRAPHY §13.2, §13.3) | Confirmed | NIST SP 800-63B-4: secrets of "at least six decimal digits"; an out-of-band authentication is invalid "unless completed within 10 minutes"; at most 100 consecutive failed attempts, chosen for a six-digit OTP. [NIST SP 800-63B-4](https://pages.nist.gov/800-63-4/sp800-63b.html) | Put numbers into the separate specification. Inference: 8 digits and 5 attempts give a forgery probability of 5 × 10⁻⁸ for each challenge. |
| 16 | "A social relay stays possible" (CRYPTOGRAPHY §13.3) | Not verifiable | No published attack on a code-over-voice scheme was fetched in this run. The FBI describes voice cloning of "a close relative in a crisis situation". [FBI IC3 PSA I-120324, 2024-12-03](https://www.ic3.gov/PSA/2024/PSA241203) | Keep the claim. Add a reference when the separate specification is written. |
| 17 | "No server distributes revocations." (ARCHITECTURE §11.4) | New information | BEP 44 mutable items: Ed25519 keys only; a value longer than 1,000 bytes can be refused; status Draft, last modified 2017-02-01. [BEP 44](https://www.bittorrent.org/beps/bep_0044.html). Nostr: one event type, signed with Schnorr on secp256k1, sent to relays. [NIP-01](https://github.com/nostr-protocol/nips/blob/master/01.md) | Record in an ADR that a DHT or a Nostr relay is not a fit: a dual-signed event (4,691 bytes of signatures) is above the BEP 44 limit, the signature algorithms are outside the profile, and relays are endpoints that can be blocked. |
| 18 | "An ordinary trust event names the hash of the previous state, and an event that is signed in advance cannot know a later state." (ARCHITECTURE §11.9) | New information | OpenPGP: a Key Revocation Signature (type 0x20) "is calculated directly on the key being revoked". Reason codes include 2 (key material compromised) and 3 (key retired). [RFC 9580 §5.2.1.11, §5.2.3.31, July 2024](https://www.rfc-editor.org/rfc/rfc9580.txt) | Candidate for the open decision: the self-revocation event binds only to the hash of its own bundle and has no previous-state field. It is valid against each later state of that bundle. The RFC text on the time semantics of a revocation was not extracted in this run. |
| 19 | "Share sheet to a third-party app: Remote delivery through a messenger or a mail service that works for the two users" (ARCHITECTURE §8.2) | Confirmed | Filterwatch: "DeltaChat remains one of the main functional tools, with servers inside the country". [Filterwatch, 2026-03-10](https://filter.watch/english/2026/03/10/investigative-report-irans-strategic-internet-shutdown-of-february-28/). Delta Chat relays "temporarily hold messages" and a profile can have several relays. [Delta Chat FAQ](https://delta.chat/en/help) | No change. Mail with a domestic relay is a carrier that worked in the 2026 shutdown in Iran. Test the `.pact` attachment and the text form through Delta Chat. |
| 20 | "A radio observer near the devices can detect a Bluetooth LE transfer." (ARCHITECTURE §16.2) | Confirmed | bitchat: "the mesh does use a persistent per-device identifier derived from your identity key". [bitchat README](https://github.com/permissionlesstech/bitchat/blob/main/README.md). Bridgefy "permitted its users to be tracked, offered no authenticity, no effective confidentiality protections". [Albrecht et al., ePrint 2021/214, 2021-03-02](https://eprint.iacr.org/2021/214) | Add a rule to the BLE profile decision: no stable identifier in an advertisement. The QR code gives a fresh value (§8.4 item 1); derive the advertised identifier from it. |
| 21 | PSD2 dynamic linking as prior art for the voice code (task item; not in the specification) | Not verifiable | EUR-Lex returned an empty response for Delegated Regulation (EU) 2018/389. The EBA rulebook page that was tried showed a different article. | Fetch Article 5 by hand before it is cited. |

### 5.3. Details

#### 5.3.1. QR code capacity

Source for all capacities: Denso Wave version tables ([11-20](https://www.qrcode.com/en/about/versionPage/versionPage11_20.html), [21-30](https://www.qrcode.com/en/about/versionPage/versionPage21_30.html), [31-40](https://www.qrcode.com/en/about/versionPage/versionPage31_40.html)). The pages have no publication date.

| Version | Modules | Binary L | Binary M | Binary Q | Binary H |
| --- | --- | ---: | ---: | ---: | ---: |
| 15 | 77 × 77 | 520 | 412 | 292 | 220 |
| 20 | 97 × 97 | 858 | 666 | 482 | 382 |
| 25 | 117 × 117 | 1,273 | 997 | 715 | 535 |
| 30 | 137 × 137 | 1,732 | 1,370 | 982 | 742 |
| 40 | 177 × 177 | 2,953 | 2,331 | 1,663 | 1,273 |

Inference (arithmetic, no framing overhead), symbols for a 7,000-byte payload:

| Symbol | Level L | Level M |
| --- | ---: | ---: |
| Version 40 | 3 | 4 |
| Version 30 | 5 | 6 |
| Version 25 | 6 | 8 |
| Version 20 | 9 | 11 |
| Version 15 | 14 | 17 |

- Realistic capacity: no primary source gives a limit for reliable phone-to-phone scanning. One measurement exists: the txqr author reached his best result with 1,850 bytes for each symbol at a low error correction level and 12 frames per second ([2018-12-01](https://divan.github.io/posts/fountaincodes/)). Inference: 1,850 bytes is about version 31 or 32 at level L. This is one test setup from 2018, not a reliability limit. A device test is necessary (ARCHITECTURE §17.4).
- Alphanumeric mode: version 25-L holds 1,853 alphanumeric characters or 1,273 bytes (Denso Wave). Inference: Base45 text in alphanumeric mode carries 1,235 bytes in that symbol (97 % of binary mode). Bytewords minimal text carries 926 bytes (73 %).

#### 5.3.2. Multi-frame and animated QR protocols

- **Uniform Resources (UR).** BCR-2020-005, version 2.1.0, revised 2023-08-21. Design goals stated by the document: alphanumeric QR mode, case-agnostic text, a CRC-32 of the whole message in each part, each part a valid URI, and "an arbitrary amount of data both as a minimal, finite sequence of parts and as an indefinite sequence of parts using a rateless encoding". Parts 1..seqLen are plain fragments. Later parts are XOR mixes of fragments. [BCR-2020-005](https://github.com/BlockchainCommons/Research/blob/master/papers/bcr-2020-005-ur.md). The implementation guide is [BCR-2024-001](https://github.com/BlockchainCommons/Research/blob/master/papers/bcr-2024-001-multipart-ur.md); it uses Xoshiro256** for the fragment selection.
- **Maturity (GitHub API, read 2026-11-30).** `BlockchainCommons/Research`: last push 2026-06-25, licence not detected by the API. `BlockchainCommons/bc-ur` (C++): last push 2023-09-05, licence not detected by the API. `sparrowwallet/hummingbird` (Java): last push 2026-10-12, Apache-2.0. The licence text of the Blockchain Commons repositories was not opened; check it before use.
- **txqr.** Go, MIT, uses fountain codes ([README](https://github.com/divan/txqr)); last push 2024-04-21 (GitHub API). The Luby transform codec comes from `google/gofountain`. Record: about 13 KB in 501 ms, "almost 25kbps" ([author's blog, 2018-12-01](https://divan.github.io/posts/fountaincodes/)).
- **Air-gapped wallet practice.** Not verified beyond the existence of the Hummingbird library. No wallet documentation was opened.
- **Inference for Pact.** A fountain code helps when the receiver scans a looping animation and loses frames. It does not help for a still image with several codes, for the photo library import, or for paper (§11.9). These cases need a fixed sequence with an index, a total, and a checksum of the whole capsule. UR spends 2 characters for each byte; Base45 in alphanumeric mode or binary mode is denser (§5.3.1).

#### 5.3.3. Text armor encodings

Sizes for a 7,000-byte capsule. The ratios for Base45, Bech32, and Bytewords come from the sources. The Base64 and Base32 ratios are standard arithmetic and were not fetched (RFC 4648 was not opened).

| Encoding | Ratio | Characters for 7,000 bytes | Overhead | Source and notes |
| --- | --- | ---: | ---: | --- |
| Base64 / Base64url, no padding | 3 bytes → 4 characters | 9,334 | 33 % | Arithmetic. Base64url has `-` and `_`; standard Base64 has `+`, `/`, `=`. |
| OpenPGP ASCII armor | Base64 plus header and tail lines | about 9,500 | about 36 % | Inference. The examples in [RFC 9580](https://www.rfc-editor.org/rfc/rfc9580.txt) wrap at 64 characters. The line length rule and the CRC-24 rule were not extracted. |
| Base45 | 2 bytes → 3 characters | 10,500 | 50 % | [RFC 9285](https://www.rfc-editor.org/rfc/rfc9285.txt), August 2022, Informational. The alphabet is the QR alphanumeric set. The RFC says the result "might include non-URL-safe characters". A decoder MUST reject characters outside the alphabet and triplets above 65,535. |
| Base32 / Crockford | 5 bytes → 8 characters | 11,200 | 60 % | Arithmetic. |
| Bytewords minimal | 1 byte → 2 letters | 14,000 | 100 % | [BCR-2020-012](https://github.com/BlockchainCommons/Research/blob/master/papers/bcr-2020-012-bytewords.md). A full word is 4 letters; a 4-word CRC-32 follows the body. |
| Bech32 / Bech32m | 5 bits for each character | not usable | — | [BIP-173](https://github.com/bitcoin/bips/blob/master/bip-0173.mediawiki): a string is "at most 90 characters long"; the checksum guarantees detection of errors in at most 4 characters. The BIP-350 text for Bech32m was not opened. |

- **Which encodings survive messenger reformatting: Not verifiable.** No primary source was found. Inference: the Base45 alphabet contains the space, `*`, `+`, `/`, `:`, `$`, and `%`; a messenger that trims spaces or applies `*bold*` formatting can damage it. Base64url and Base32 use only letters, digits, `-`, and `_`. A test through each target messenger is necessary.
- **Message length limits of messengers were not checked.** A 7 KB capsule is about 9,300 characters in Base64url. If a target messenger has a lower limit for one message, the text representation needs several parts with the same framing as the QR sequence.

#### 5.3.4. Bluetooth LE between iOS and Android

- No Bluetooth SIG, Apple, or Android primary document was opened in this run. All numbers below are search summaries of forum and vendor pages. Treat them as indications.
- GATT notifications, MTU 515: iPhones about 82 to 160 kbps with the 1M PHY and 311 to 365 kbps with the 2M PHY; a Pixel 3 about 527 kbps and 1,236 to 1,320 kbps ([Infineon benchmark](https://community.infineon.com/t5/ModusToolbox-Blog/BLE-Throughput-Rate-Benchmark-Test-for-Cypress-BT-SoCs/bc-p/267238)).
- iOS as peripheral with GATT: about 206 kbps reported by one developer; an Apple engineer suggested L2CAP channels ([Apple forum thread 774300](https://developer.apple.com/forums/thread/774300)).
- L2CAP with iOS as central: about 60 KB/s after the peripheral negotiated a 15 ms connection interval; the connection parameters cannot be set from the Apple side ([Apple forum thread 723218](https://developer.apple.com/forums/thread/723218)).
- A Nordic engineer reported no significant gain of L2CAP over GATT ([Nordic DevZone](https://devzone.nordicsemi.com/f/nordic-q-a/61028/confusion-to-use-l2cap-vs-gatt-for-max-throughput-with-ios)).
- Inference: at 80 kbps a 7 KB capsule transfers in under one second, and a full key bundle of some tens of kilobytes in a few seconds. The transfer time is not the problem. Discovery and roles are the problem.
- Roles (Inference from the parallel research fact about the iOS overflow area): an Android central cannot discover a backgrounded iOS peripheral by service UUID. A reliable iOS-Android pair needs the iOS app in the foreground, or the iOS device as central and the Android device as advertiser. The QR-first flow in §8.4 gives the foreground state on the two devices.
- Background limits of Android (foreground service rules) were not researched.

#### 5.3.5. Existing serverless and censorship-resistant apps

| App | Transports (own documentation) | iOS | Works without internet | Published analysis | Source |
| --- | --- | --- | --- | --- | --- |
| Briar | Tor when the internet is up; Bluetooth, Wi-Fi, memory cards when it is down | No. FAQ: "Probably not" (search summary) | Yes | Not fetched | [How it works](https://briarproject.org/how-it-works/); [maintenance mode, 2026-07-09](https://briarproject.org/news/2026-maintenance-mode/) |
| bitchat | Bluetooth LE mesh with multi-hop relay; Nostr relays as fallback; Noise for private messages | Yes (iOS, macOS; an Android app is linked) | Yes, in radio range | None named in the README | [README](https://github.com/permissionlesstech/bitchat/blob/main/README.md) |
| Bridgefy | Bluetooth mesh | Not checked | Yes | "no authenticity, no effective confidentiality", users trackable | [ePrint 2021/214, 2021-03-02](https://eprint.iacr.org/2021/214) |
| Delta Chat | Email; chatmail relays that "temporarily hold messages"; several relays for one profile | Yes (push for iOS and Android is named) | No. It needs a reachable relay, which can be inside the country | The FAQ has an audit section; its content was not extracted | [FAQ](https://delta.chat/en/help) |
| SimpleX | Relay servers that anyone can run; no user identifiers | Not checked | No | The site links "Security Audits"; not opened | [simplex.chat](https://simplex.chat/) |
| Meshtastic | LoRa radio mesh, "no internet or cellular service" | Not checked | Yes, with separate radio hardware | Not fetched | [Overview](https://meshtastic.org/docs/overview/) |
| Berty / Wesh | Page opened ([Wesh protocol, 2023-03-29](https://berty.tech/docs/protocol)); the transport details were not extracted | Not verified | Not verified | Not verified | — |
| Session | Not opened | Not verified | Not verified | Not verified | — |

Status in censored networks:

- Delta Chat with servers inside Iran stayed "one of the main functional tools" in the shutdown from 2026-02-28 ([Filterwatch, 2026-03-10](https://filter.watch/english/2026/03/10/investigative-report-irans-strategic-internet-shutdown-of-february-28/)). Delta Chat is named as a contributor to that report. Its status in Russia was not verified.
- Briar: "the project is still active but we're only making essential security updates and bugfixes for now"; no funding; long-standing issues are "high battery usage and unreliable background operation on Android" ([Briar, 2026-07-09](https://briarproject.org/news/2026-maintenance-mode/)).
- bitchat: the repository "has been the target of takedown demands" ([README](https://github.com/permissionlesstech/bitchat/blob/main/README.md)).

Lessons for a design that sends small signed capsules (Inference):

1. Background operation is the common point of failure (Briar on Android, no Briar on iOS). Pact avoids it: the two users open the app, or a carrier app notifies.
2. A Bluetooth link gives no security (Bridgefy). §8.4 item 3 is the correct rule.
3. A stable radio identifier permits tracking (bitchat states it; Bridgefy was broken on it). The advertisement must use a value from the QR exchange.
4. A domestic store-and-forward relay that the project does not operate (mail, chatmail) worked in Iran. The share sheet and the `.pact` attachment cover it without a Pact server.
5. Distribution is an attack surface (takedown demands, store removals). A build verification procedure is prior art.

#### 5.3.6. Self-authenticating public data without a server

- **OpenPGP revocation.** A Key Revocation Signature (type 0x20) "is calculated directly on the key being revoked". The Reason for Revocation subpacket has one octet of code and a text; code 2 is "Key material has been compromised", code 3 is "Key is retired and no longer used". [RFC 9580, July 2024](https://www.rfc-editor.org/rfc/rfc9580.txt). Inference: the signature covers the key only. It names no previous state, so it can be made in advance and stays valid. This is the model for ARCHITECTURE §11.9. How OpenPGP treats signatures that are older than a revocation ("valid at any later time") was not extracted from the RFC in this run: Not verifiable.
- **BitTorrent BEP 44.** Status Draft, last modified 2017-02-01. A mutable item is addressed by a 32-byte Ed25519 public key with a sequence number, a signature, and an optional salt. "It's not safe to assume storing more than 1000 bytes will succeed". Nodes re-announce items "to keep them alive". [BEP 44](https://www.bittorrent.org/beps/bep_0044.html). Inference: a Pact trust event with two signatures (4,691 bytes) is above the limit; the item can hold only a hash or a pointer. The DHT needs UDP to nodes outside the country, which a whitelist blocks.
- **Nostr.** One object type, the event, signed with Schnorr on secp256k1 and sent to relays. [NIP-01](https://github.com/nostr-protocol/nips/blob/master/01.md). Inference: a relay is a server that can be blocked. A Pact event would be an opaque payload inside a Nostr event with a second key type. Relay size limits were not checked.
- **IPFS.** Not researched in this run.
- **iOS in the background.** No Apple document was opened. Briar states that it cannot run on iOS because it must stay active in the background (search summary of the [Briar FAQ](https://code.briarproject.org/briar/briar/-/wikis/FAQ)). Inference: a DHT node on iOS is not practical; a one-time lookup while the app is open is possible.

#### 5.3.7. Russia 2025-2026

- **Shutdowns.** Mobile internet has been blocked "in many regions due to drone attacks since at least spring 2025"; in some regions "for more than six months"; HRW confirmed cases in Orel, Vladimir, Nizhniy Novgorod, Novorossiysk, and Moscow. An official said that shutdowns are a "new norm" and that shutdowns "without access to even whitelisted sources were also possible". [HRW, 2026-03-31](https://www.hrw.org/news/2026/03/31/russia-internet-shutdowns-escalate).
- **Who orders them.** Mediazona reports that the FSB supplied operators with lists of base stations to disable, and that a law empowers the FSB to "demand that mobile operators shut down cellular communications". [Mediazona, 2026-04-07](https://en.zona.media/article/2026/04/07/russian_internet_censorship_2026).
- **White list contents.** Gosuslugi, the services of large Russian internet companies, the State Duma and ministries, Russian Post, Alfa Bank, and state-controlled news; whitelists exist in 57 of more than 80 regions (Monitor Runet); "There is no official procedure for applying". [Carnegie, 2025-12-16, modified 2026-02-26](https://carnegieendowment.org/russia-eurasia/politika/2025/12/russia-internet-restrictions?lang=en). Mediazona adds MAX, Yandex, regional government sites, the Maxim taxi service, and a weather app, and reports that banks that did not install SORM equipment were excluded.
- **Ulyanovsk.** Mobile internet "will be entirely blocked in some districts until the war in Ukraine comes to an end" (Carnegie, same article).
- **WhatsApp and Telegram.** Voice calls blocked from August 2025; WhatsApp throttled by late November 2025 (Mediazona). Restricted in 34 regions, "about 40%", by 2025-10-22 ([The Moscow Times](https://www.themoscowtimes.com/2026/08/05/telegram-and-whatsapp-access-restricted-in-34-russian-regions-monitor); the URL shows 2026-08-05, the page metadata shows 2025-10-22). Wider Telegram restrictions from about 2026-02-10 and a full block from 2026-04-01 are search summaries only: Not verifiable. The status on 2026-11-30 was not found.
- **MAX.** On the whitelist (HRW). A presidential decree of June 2025 started its roll-out; a law of December 2025 requires building managers outside Moscow to use it; the app reported to its servers whether a VPN was active (Mediazona). Encryption properties and pre-installation: not verified in this run.
- **Cloudflare.** Mediazona links an article with the title "The 16-kilobyte curtain, confirmed. Cloudflare accuses Russia of throttling its traffic". The article was not opened.
- **VPN.** Roskomnadzor disrupts VPN protocols with TSPU equipment; VLESS was reported blocked in late 2025; providers were fined when YouTube was reachable (Mediazona). "Using a VPN in Russia is not illegal" and 460 VPN services were blocked by early 2026: search summaries, not opened.
- **SMS and voice.** HRW names "cell networks shutdown". One Moscow resident "couldn't even make a call or send an SMS" (search summary of The Moscow Times). No source says that SMS and voice are reliably kept.
- **Signal, Viber, FaceTime, Google services; restrictions on encryption apps; legal risk for a user of an unregistered encrypted app:** Not verifiable in this run. No Roskomsvoboda, Na Svyazi, or OONI page was opened.

#### 5.3.8. Iran 2025-2026

- **January 2026.** The shutdown began about 2026-01-08 (search summary). SMS returned on 2026-01-17 "after eight days of near-total internet disruption". The plan had three phases: SMS, then the national network with domestic apps (Eitaa and Bale resumed), then international access. [Al Jazeera, 2026-01-17](https://www.aljazeera.com/news/2026/1/17/iran-restores-sms-as-phased-rollback-of-internet-blackout-begins). International calls to landlines returned after about 20 days (search summary).
- **From 2026-02-28.** "Near-total international internet blackout" after the US-Israeli strikes; "the National Information Network remains active to preserve domestic services"; tiered pricing for international traffic; SMS from the sender "POLICE" warns users who try to connect to the international internet. [Filterwatch, 2026-03-10](https://filter.watch/english/2026/03/10/investigative-report-irans-strategic-internet-shutdown-of-february-28/).
- **Return.** First signs of connectivity on 2026-05-26 "after 88 days"; international traffic at about 60 % of the level before 2026-01-08 on 2026-05-28; Filterwatch calls it a "hybrid shutdown model". [Filterwatch, 2026-06-01](https://filter.watch/english/2026/06/01/network-monitoring-may-2026-new-hybrid-model-of-internet-shutdowns-in-iran/). No source after June 2026 was found.
- **Tiered access.** "White SIM" lines without filtering for officials and approved persons, and a paid "Internet Pro" tier for businesses: search summaries of [Schneier, February 2026](https://www.schneier.com/essays/archives/2026/02/why-tehrans-two-tiered-internet-is-so-dangerous.html) and [IODA](https://ioda.inetintel.cc.gatech.edu/reports/from-war-to-sovereignty-the-normalization-of-tiered-internet-in-iran/); the pages were not opened.
- **Domestic messengers.** OTF audit (2023-2024): Bale, Eitaa, and Rubika use client-server encryption and have no end-to-end encryption; Eitaa sends unsent drafts and URLs to its servers; Rubika sends the decryption key with each message. Search summary of [Filterwatch, 2024-12-17](https://filter.watch/english/2024/12/17/investigative-report-december-iranian-messaging-apps/) and the [OTF report](https://opentech.fund/wp-content/uploads/2024/12/Phase_II_Iranian_Msgs_Apps_Report.pdf); not opened. Soroush was not in the audit.
- **June 2025 shutdown; legal risk for users of circumvention or encryption tools:** Not verifiable in this run, except the police SMS above.

#### 5.3.9. Other cases

Not researched. The budget did not permit it.

#### 5.3.10. App distribution under pressure

- Apple, 2025: 2,045 apps removed on government request; Russia 1,213, Vietnam 335, China 196, South Korea 108, India 54, United States 39. [Meduza, 2026-05-25](https://meduza.io/en/news/2026/05/25/apple-removed-1-213-apps-at-russia-s-internet-regulator-s-request-in-2025). The Apple report was not opened. Earlier years for Russia (171 in 2024, 12 in 2023, 7 in 2022) and the Google number (801 Roskomnadzor demands in 2025) are search summaries of the same article.
- Apple removed VPN apps from the Russian App Store "on a near-monthly basis" ([Mediazona, 2026-04-07](https://en.zona.media/article/2026/04/07/russian_internet_censorship_2026)).
- Iran; AppleCensorship data; sanctions effects on developer accounts and on users in Iran and Russia: Not verifiable in this run.
- Inference: an app for encrypted confirmation between persons is in the class that a regulator asks a store to remove. §3.2 is honest about it. A plan for distribution and build verification is missing.

#### 5.3.11. Safe words and voice-clone fraud

- FBI: "Create a secret word or phrase with your family to verify their identity." The same notice describes cloned voices of "a close relative in a crisis situation". [FBI IC3 PSA I-120324, 2024-12-03](https://www.ic3.gov/PSA/2024/PSA241203).
- FBI IC3 report for 2025 (released April 2026): 22,364 complaints with an AI descriptor and USD 893 million in losses; total losses USD 20.877 billion. Search summary of [Malwarebytes, June 2026](https://www.malwarebytes.com/blog/scams/2026/06/americans-lost-nearly-900-million-to-ai-powered-scams-fbi-says); the FBI report was not opened. The number covers all AI-related fraud, not voice cloning only.
- FTC and national CERT advice were not fetched. No measurement of voice-clone fraud alone was found in a primary source.
- Inference: a static safe word is a shared secret that is disclosed on first use and can be replayed. The voice code of CRYPTOGRAPHY §13 is the dynamic form: a new challenge each time and a binding to the intent fields.

#### 5.3.12. Transaction signing with short codes

- **OCRA.** RFC 6287, June 2011, Informational. Modes: one-way and mutual challenge-response, plain signature, signature with server authentication. The default computation is HOTP with HMAC-SHA-1 and dynamic truncation; truncation lengths are 4 to 10 digits or none. [RFC 6287](https://www.rfc-editor.org/rfc/rfc6287.txt).
- **NIST SP 800-63B-4.** Authentication secrets "at least six decimal digits (or equivalent)". An out-of-band authentication is "invalid unless completed within 10 minutes". A verifier "SHALL limit consecutive failed authentication attempts … to no more than 100"; "The limit of 100 was chosen to balance the likelihood of a correct guess (e.g., 100 attempts against a six-digit decimal OTP authenticator output)". An out-of-band secret can go over the PSTN "(i.e., SMS or voice)". [NIST SP 800-63B-4](https://pages.nist.gov/800-63-4/sp800-63b.html). The publication date was not extracted.
- **EMV CAP, chipTAN, PSD2 dynamic linking:** Not verifiable. EUR-Lex returned an empty response.
- **Published attacks on code-over-voice schemes:** none fetched.
- Inference: the 8-digit code is 100 times stronger for one guess than the NIST minimum. The interactive wait period of five minutes (ARCHITECTURE §9.3) is inside the 10-minute NIST bound for out-of-band secrets.

### 5.4. Sources

Opened in this run:

- https://www.qrcode.com/en/about/version.html and the tables https://www.qrcode.com/en/about/versionPage/versionPage11_20.html, https://www.qrcode.com/en/about/versionPage/versionPage21_30.html, https://www.qrcode.com/en/about/versionPage/versionPage31_40.html — Denso Wave, no date
- https://github.com/BlockchainCommons/Research/blob/master/papers/bcr-2020-005-ur.md — version 2.1.0, revised 2023-08-21
- https://github.com/BlockchainCommons/Research/blob/master/papers/bcr-2024-001-multipart-ur.md — no date extracted
- https://github.com/BlockchainCommons/Research/blob/master/papers/bcr-2020-012-bytewords.md — no date extracted
- https://github.com/divan/txqr — README; last push 2024-04-21 (GitHub API)
- https://divan.github.io/posts/fountaincodes/ — 2018-12-01
- GitHub API metadata for `divan/txqr`, `BlockchainCommons/bc-ur`, `BlockchainCommons/Research`, `sparrowwallet/hummingbird` — read 2026-11-30
- https://www.rfc-editor.org/rfc/rfc9285.txt — August 2022
- https://www.rfc-editor.org/rfc/rfc9580.txt — July 2024
- https://www.rfc-editor.org/rfc/rfc6287.txt — June 2011
- https://github.com/bitcoin/bips/blob/master/bip-0173.mediawiki — no date extracted
- https://www.bittorrent.org/beps/bep_0044.html — last modified 2017-02-01
- https://github.com/nostr-protocol/nips/blob/master/01.md — no date extracted
- https://briarproject.org/how-it-works/ — no date
- https://briarproject.org/news/2026-maintenance-mode/ — 2026-07-09
- https://github.com/permissionlesstech/bitchat/blob/main/README.md — read 2026-11-30
- https://delta.chat/en/help — no date
- https://eprint.iacr.org/2021/214 — 2021-03-02, revised 2021-05-21
- https://berty.tech/docs/protocol — 2023-03-29 (opened; no facts extracted)
- https://simplex.chat/ — no date
- https://meshtastic.org/docs/overview/ — no date
- https://www.hrw.org/news/2026/03/31/russia-internet-shutdowns-escalate — 2026-03-31
- https://en.zona.media/article/2026/04/07/russian_internet_censorship_2026 — 2026-04-07
- https://carnegieendowment.org/russia-eurasia/politika/2025/12/russia-internet-restrictions?lang=en — 2025-12-16, modified 2026-02-26
- https://www.themoscowtimes.com/2026/08/05/telegram-and-whatsapp-access-restricted-in-34-russian-regions-monitor — page metadata 2025-10-22
- https://meduza.io/en/news/2026/05/25/apple-removed-1-213-apps-at-russia-s-internet-regulator-s-request-in-2025 — 2026-05-25
- https://filter.watch/english/2026/03/10/investigative-report-irans-strategic-internet-shutdown-of-february-28/ — 2026-03-10, modified 2026-03-11
- https://filter.watch/english/2026/06/01/network-monitoring-may-2026-new-hybrid-model-of-internet-shutdowns-in-iran/ — 2026-06-01
- https://www.aljazeera.com/news/2026/1/17/iran-restores-sms-as-phased-rollback-of-internet-blackout-begins — 2026-01-17
- https://www.ic3.gov/PSA/2024/PSA241203 — 2024-12-03
- https://pages.nist.gov/800-63-4/sp800-63b.html — date not extracted

Search summaries only (page not opened):

- https://code.briarproject.org/briar/briar/-/wikis/FAQ — the page was fetched, but its text did not load; the quote comes from the search summary
- https://community.infineon.com/t5/ModusToolbox-Blog/BLE-Throughput-Rate-Benchmark-Test-for-Cypress-BT-SoCs/bc-p/267238
- https://developer.apple.com/forums/thread/723218 and https://developer.apple.com/forums/thread/774300
- https://devzone.nordicsemi.com/f/nordic-q-a/61028/confusion-to-use-l2cap-vs-gatt-for-max-throughput-with-ios
- https://docs.rs/crate/blew/0.2.2/source/examples/l2cap_server.rs
- https://filter.watch/english/2024/12/17/investigative-report-december-iranian-messaging-apps/ — 2024-12-17
- https://opentech.fund/wp-content/uploads/2024/12/Phase_II_Iranian_Msgs_Apps_Report.pdf — December 2024
- https://www.schneier.com/essays/archives/2026/02/why-tehrans-two-tiered-internet-is-so-dangerous.html — February 2026
- https://ioda.inetintel.cc.gatech.edu/reports/from-war-to-sovereignty-the-normalization-of-tiered-internet-in-iran/
- https://www.malwarebytes.com/blog/scams/2026/06/americans-lost-nearly-900-million-to-ai-powered-scams-fbi-says — June 2026
- https://www.themoscowtimes.com/2026/08/06/as-kremlin-cuts-off-the-internet-vpns-become-a-way-of-life — date in the URL not confirmed

Failed:

- https://eur-lex.europa.eu/legal-content/EN/TXT/HTML/?uri=CELEX:32018R0389 and https://eur-lex.europa.eu/eli/reg_del/2018/389/oj/eng — empty response

## 6. Product premise, trust model, and prior art

Research date: 2026-11-30. Method: 48 web calls (28 searches, 20 page fetches; 2 fetches failed with HTTP 403). Each fact below has a link. A fact that comes from a search-result summary and not from the opened page is marked "(search summary)". A statement that starts with "Inference:" is the conclusion of the researcher, not of the source.

### 6.1. Summary

- **The premise is supported by measured data.** UK Finance reports GBP 576.4 million of authorised push payment (APP) losses in 2025, up 19 percent, in 248,070 cases ([UK Finance, June 2026](https://www.ukfinance.org.uk/news-and-insight/press-release/fraud-report-2026-press-release)). Secondary reports of the FBI IC3 2025 report give USD 20.877 billion of total losses and 22,364 AI-related complaints with USD 893 million of losses ([The Register, 2026-04-07](https://www.theregister.com/2026/04/07/cybercrime_losses_reach_alltime_high/), [iTnews](https://www.itnews.com.au/news/ai-assisted-fraud-makes-big-debut-in-fbis-cybercrime-stats-624819)). The FBI recommends a family secret word ([IC3 PSA I-120324-PSA, 2024-12-03](https://www.ic3.gov/psa/2024/PSA241203)).
- **The specification answers the limits that the original author states.** The article lists five failure modes: compromised device, coercion, interception (relay), impersonation between members, and clock drift ([article, 2026-11-29](https://shkspr.mobi/blog/2026/11/your-family-should-have-a-shared-two-factor-authentication-code/)). ARCHITECTURE §1.2, §3.2, §5.3, and §7.9 remove the impersonation between members and the drift, bind the answer to an action, and state the relay and coercion limits openly.
- **The specification does not answer the strongest objections of the discussion.** The objections are about usability and availability, not about cryptography: a dead or lost phone, non-technical relatives, and simpler rules that already work ("hang up and call back", "it can wait until tomorrow") ([Hacker News item 50687538](https://news.ycombinator.com/item?id=50687538)). Inference: when the known channel to the real contact works, a call back gives most of the protection. The added value of the design is the case where that channel is compromised, and the signed record of the exact terms.
- **The Hacker News link in ARCHITECTURE §22.5 is incorrect.** Item 50693569 is the discussion "Post-quantum encryption adoption (cloudflare.com)". The article itself links item 50687538 as its discussion.
- **Contact verification is solved prior art, but intent confirmation between private persons is not.** Signal, WhatsApp, Apple, Threema, and Matrix verify the binding of an account to keys. Signal states that key transparency "does not verify the identity of the user who controls a particular phone number or username" ([Signal blog, August 2026](https://signal.org/blog/automatic-key-verification/)). Typed transaction confirmation exists only between a user and an institution (PSD2 dynamic linking, W3C Secure Payment Confirmation, EUDI Wallet transaction data). The searches found no product that gives a per-device signed answer to a typed question between two private persons.
- **Close products use the shared-secret model that the specification rejects.** Trust Onion (launched 2026-09-03) gives a group three codewords that rotate each 60 seconds and are generated locally ([press release](https://cybermagazine.com/globenewswire/3356048)). SlashID "Mutual TOTP" (April 2026) shows matching six-digit codes to two employees ([SlashID](https://www.slashid.com/use-cases/stop-impersonation-attacks/)).
- **Three cryptographic claims are confirmed.** RFC 6189 confirms that a short string is safe only with a commitment (§6.3). BSI and ANSSI recommend hybrid use for ML-DSA signatures, which agrees with the two mandatory signatures. The Clay Mathematics Institute page still marks P vs NP as "Unsolved".
- **Usable-security research challenges the user-facing assumptions.** Studies of Signal show that users complete a verification ceremony faster with prompts, but many stay confused about its purpose ([SOUPS 2018](https://www.usenix.org/conference/soups2018/presentation/vaziripour), search summary). Warning research shows habituation in days ([MISQ 2018](https://aisel.aisnet.org/misq/vol42/iss2/3), search summary). ARCHITECTURE §16.7 does not name habituation.
- **Evidence for technical friction against APP fraud is weak; evidence for liability rules is stronger but contested.** An evaluation for the UK Payment Systems Regulator estimates a fall of GBP 73 million in fraud after the reimbursement rule ([PSR](https://www.psr.org.uk/news-and-updates/latest-news/news/payment-fraud-falls-by-73m-following-psr-reimbursement-scheme/)). UK Finance reports a 19 percent rise of APP losses in the same year.
- **New compared with prior art:** the combination of (a) keys pinned in person, (b) a typed intent that a third person confirms, (c) third-party verifiable signatures by design, and (d) no server, with a self-carried "trust head" in place of key transparency. Each element has prior art. The searches did not find the combination.

### 6.2. Findings

| # | Claim or design decision in the specification (file §) | Verdict | Evidence | Proposed action |
| --- | --- | --- | --- | --- |
| 1 | The Hacker News link is the discussion of the original article (ARCHITECTURE §22.5) | Incorrect | Item 50693569 has the title "Post-quantum encryption adoption (cloudflare.com)" ([HN 50693569](https://news.ycombinator.com/item?id=50693569)). The article page links item 50687538 as its discussion ([article](https://shkspr.mobi/blog/2026/11/your-family-should-have-a-shared-two-factor-authentication-code/)). Item 50687538 has the title of the article, 376 points and 132 comments at fetch time ([HN 50687538](https://news.ycombinator.com/item?id=50687538)). | Change the link to `item?id=50687538`. |
| 2 | A shared secret lets each member impersonate the others; a code does not describe the action; a middleman can relay a code (ARCHITECTURE §1.2) | Confirmed | The author lists the same limits: "any of those people can pretend to be each other", a man in the middle who passes the code on, coercion, a compromised device, and drift ([article](https://shkspr.mobi/blog/2026/11/your-family-should-have-a-shared-two-factor-authentication-code/)). | No change. Optional: say that the author states these limits himself. |
| 3 | A signed answer "is more useful than a shared family password or a shared TOTP code" (README; ARCHITECTURE §1) | Challenged | Commenters object on availability and usability: a dead or lost phone (Telaneo, blue_sauce_bean), "promptly ignored by any non technical person" (TeddyDD), a static phrase "seems much easier and more reliable" (blue_sauce_bean), and "just calling them back provides a lot of protection" (snowwrestler) ([HN 50687538](https://news.ycombinator.com/item?id=50687538)). The specification needs two phones, the application, and a carrier, and "a response can take hours" (ARCHITECTURE §1.4). | Limit the claim: "more specific" or "gives more facts", not "more useful". State when a memorized word or a call back is the better tool. |
| 4 | The product premise: impersonation of a known person is a material fraud problem (README; ARCHITECTURE §1) | Confirmed | APP losses GBP 576.4 million in 2025, +19 percent, 248,070 cases ([UK Finance](https://www.ukfinance.org.uk/news-and-insight/press-release/fraud-report-2026-press-release)). FTC: USD 3.5 billion lost to imposter scams in 2025, more than 1 million reports ([FTC press release, June 2026](https://www.ftc.gov/news-events/news/press-releases/2026/06/ftc-data-show-people-reported-losing-3-point-5-billion-imposter-scams-2025); page returned HTTP 403, figures from [BleepingComputer](https://bleepingcomputer.com/news/security/ftc-warns-of-record-35-billion-losses-to-imposter-scams-in-2025), search summary). | Optional: cite these figures in §1 with the dates. |
| 5 | The size of the family or friend subtype ("Hi mum", grandparent scam) | Not verifiable | No source that was opened gives a separate figure for family impersonation in 2025. UK Finance names purchase scams as the largest APP category at GBP 118.1 million ([IBTimes UK](https://www.ibtimes.co.uk/ai-driven-fraud-costs-uk-1-28-billion-1808188), search summary). The FTC and IC3 breakdowns were not opened. | Do not state a figure for this subtype until the UK Finance report PDF and the FTC data book are read. |
| 6 | Pact as the answer to a suspicious call (ARCHITECTURE §7.9) | New information | Official advice is a secret word and an independent check: "Create a secret word or phrase with your family to verify their identity" ([IC3 PSA](https://www.ic3.gov/psa/2024/PSA241203)); "Stop, Challenge, Protect" ([UK Finance](https://www.ukfinance.org.uk/news-and-insight/press-release/fraud-report-2026-press-release)). | State that Pact adds to this advice and does not replace it. Keep "call back on a known number" in the user guidance. |
| 7 | Coercion: "Explicit UX, the option to decline, separate organizational measures" (ARCHITECTURE §3.2) | New information | Commenters and a blog reader describe a duress phrase beside the normal phrase (3RTB297 on [HN](https://news.ycombinator.com/item?id=50687538); comment 6 on the [article](https://shkspr.mobi/blog/2026/11/your-family-should-have-a-shared-two-factor-authentication-code/)). The specification has `approve` and `decline` only. | Decide and record if a covert duress decision is in scope. If not, state the reason in §3.2 or §19. |
| 8 | A missing answer (ARCHITECTURE §9.3, §16.5) | New information | A commenter gives the usual excuse: "the scammer can easily say 'I dont have my phone to do that'" (zzzeek, [HN](https://news.ycombinator.com/item?id=50687538)). A second commenter describes the honest case: a person without phone, wallet, and keys cannot give the code and is refused. | Define the wording of the "no answer" result: it is "not confirmed", and the caller's excuse does not change it. Describe the honest lost-phone path (§11.8) in user terms. |
| 9 | The initial binding is done in person with a QR code (ARCHITECTURE §6.1) | Confirmed | Threema gives its highest level only after a scan of the QR code of the contact in person ([Threema FAQ](https://threema.com/faq/levels_expl), search summary). Signal states that key transparency does not verify the person and that more verification is still necessary for a full account takeover ([Signal blog](https://signal.org/blog/automatic-key-verification/)). Apple states that Contact Key Verification "isn't designed to prevent fraud such as phishing or other text-based scams" ([Apple Support 118246](https://support.apple.com/en-tj/118246), search summary). | No change. Use these three sources as prior art in §22. |
| 10 | The user "verified the initial mapping between the person and the keys" (ARCHITECTURE §3.3) | Challenged | Studies of Signal: with added prompts, users found and completed the ceremony faster, but "many were still unsure or confused about the purpose" ([SOUPS 2018](https://www.usenix.org/conference/soups2018/presentation/vaziripour), search summary). A 2017 study with 36 pairs of participants reports that WhatsApp, Facebook Messenger, and Viber scored in the "C" range of the System Usability Scale (search summary of "Is that you, Alice?" by Vaziripour et al.; the link to the paper was not confirmed). | Add a release condition in §17: a user study of pairing and of the result screen, with a comprehension measure, not only a completion measure. |
| 11 | "Compare six digits of the public key hash" is not a safe pairing by itself (ARCHITECTURE §6.3) | Confirmed | RFC 6189 §4.4.1.1: the hash commitment "constrains the attacker to only one guess". Without it, the attacker "could then use that information to quickly perform a bunch of trial DH calculations for both sides until he finds two with a matching SAS" ([RFC 6189](https://www.rfc-editor.org/rfc/rfc6189.txt)). | Cite RFC 6189 §4.4.1.1 in §6.3. |
| 12 | A remote SAS needs "commitment to contributions, reveal, a limit on attempts, and a channel check" (ARCHITECTURE §6.3, §2.2) | Confirmed | The Vaudenay protocol uses a commitment and bounds the attack near QA·QB·2^-k ([CRYPTO 2005](https://www.iacr.org/conferences/crypto2005/p/1.pdf), search summary; the paper was not opened). ZRTP uses the same idea ([RFC 6189](https://www.rfc-editor.org/rfc/rfc6189.txt)). | No change. |
| 13 | Remote pairing direction (ARCHITECTURE §2.2) | New information | A PAKE is the second option. CPace is not an RFC yet: draft-irtf-cfrg-cpace-21 is dated 2026-04-23 and is "In IESG Review" ([datatracker](https://datatracker.ietf.org/doc/draft-irtf-cfrg-cpace/), search summary). RFC 9383 states that SPAKE2+ is an augmented PAKE for a client and a server and that "Neither SPAKE2 nor SPAKE2+ was selected as the result of the CFRG PAKE selection competition" ([RFC 9383, September 2023](https://www.rfc-editor.org/rfc/rfc9383.txt)). A hybrid post-quantum PAKE exists only as an individual draft ([draft-vos-cfrg-pqpake](https://datatracker.ietf.org/doc/draft-vos-cfrg-pqpake/), search summary). | Record in §19: the remote pairing design selects between a commitment-based SAS and a balanced PAKE. Neither option has a post-quantum standard. |
| 14 | Typed intent, exact terms on the screen, one hash binds the screen to the signed object (ARCHITECTURE §7.3, §7.6) | Confirmed | The same principle is a legal rule in EU payments: the transaction, "including amount and payee", must be linked under the dynamic linking principle of Article 5 of Regulation 2018/389 ([EBA Q&A 2025_7678](https://www.eba.europa.eu/single-rule-book-qa/qna/view/publicId/2025_7678), search summary). The EUDI Wallet pilots use the OpenID4VP `transaction_data` feature for the same purpose ([EWC RFC 008](https://ewc-consortium.github.io/eudi-wallet-rfcs/payment-rfcs/ewc-rfc008-payment-data-confirmation.html), search summary). | Add these as prior art. State the difference: in Pact, the person who confirms is not the payer and no institution is a party. |
| 15 | Trusted confirmation proof is optional evidence (ARCHITECTURE §14.4, §16.6) | New information | The WebAuthn transaction confirmation extensions were removed from Level 2 because no browser implemented them ([W3C WebAuthn issue 1386](https://github.com/w3c/webauthn/issues/1386), [fido-dev](https://groups.google.com/a/fidoalliance.org/g/fido-dev/c/IN48MRHj4yg), search summaries). W3C Secure Payment Confirmation is still a Candidate Recommendation Draft (latest found: [2026-07-02](https://www.w3.org/TR/2026/CRD-secure-payment-confirmation-20260702/)). Android states that Protected Confirmation "doesn't provide a secure information channel for the user" and that the relying party checks the `TRUSTED_CONFIRMATION_REQUIRED` attestation flag and `extraData` against replay ([Android](https://developer.android.com/privacy-and-security/security-android-protected-confirmation)). | Keep the proof optional. Do not make a policy depend on it by default. Device coverage of Protected Confirmation was not verified here. |
| 16 | No existing product does this (implied by README) | Not verifiable | Two searches found shared-secret products (Trust Onion, SlashID Mutual TOTP), device-identity badges for meetings (Beyond Identity RealityCheck, [The Hacker News, May 2025](https://thehackernews.com/2025/05/deepfake-defense-in-age-of-ai.html?hl=en)), and deepfake detection (isVerified, [SecurityWeek](https://www.securityweek.com/isverified-emerges-from-stealth-with-voice-deepfake-detection-apps/)). They found no product with signed typed intents between private persons. Two searches are not proof of absence. | Add a "related products" list to the specification. Do not claim that Pact is the first. |
| 17 | Device admission: the old device signs a `DeviceAdmission`; no automatic acceptance (ARCHITECTURE §11.1) | New information | State-aligned groups abused the "linked devices" function of Signal: a malicious QR code links the account of the victim to a device of the attacker ([Google Threat Intelligence Group, 2025-02-19](https://cloud.google.com/blog/topics/threat-intelligence/russia-targeting-signal-messenger), search summary). | Add this attack to §3.2. Require that an admission starts on the old device, shows the consequence in plain words, and never starts from a QR code or link that a remote party sent. |
| 18 | Trust events form a hash-linked chain; "old permissions authorize the event" (ARCHITECTURE §11.2) | Confirmed | Keybase used the same structure: a per-user "sigchain" of links with `prev` and `seqno`, one key for each device, and "old links remain valid even if their signing keys are revoked later" ([Keybase docs](https://book.keybase.io/docs/server)). | Cite Keybase as prior art. Note the difference in row 19. |
| 19 | The trust head and forwarding replace a server for revocation (ARCHITECTURE §11.4, §16.1) | Confirmed | The limits that §11.4 states agree with the literature. Keybase needed a server-signed Merkle tree so that clients "can find evidence of malicious rollback" ([Keybase docs](https://book.keybase.io/docs/server)). Signal uses third-party auditors ([Signal blog](https://signal.org/blog/automatic-key-verification/)). For CONIKS, an offline client does not catch a bad binding when it occurs, and detection depends on an out-of-band step ([Stanford CS 350S lecture 4](https://cs350s.stanford.edu/lectures/lecture_4.pdf), search summary). A 2024 paper argues that gossip is not a satisfying solution for consistency ([ePrint 2024/879](https://eprint.iacr.org/2024/879.pdf), search summary). | Keep the wording "decrease this risk, but they do not make delivery certain". Add: without a log and an auditor, detection is eventual and depends on who talks to whom. |
| 20 | Guardian recovery: two of three independent people sign (ARCHITECTURE §11.7) | New information | Apple uses a different model: one recovery contact gives a code, has no access to the account, and Apple does not know who the contact is ([Apple Support 102641](https://support.apple.com/en-us/102641)). Commentary on wallet social recovery names guardian collusion, phishing of single guardians, and guardian unavailability ([Cantina blog](https://cantina.xyz/blog/smart-wallet-social-recovery-risks), search summary; commentary, not research). | Add "a guardian is deceived by an impersonator of the owner" to §11.8. This is the same fraud that Pact addresses, moved to the recovery path. |
| 21 | Self-revocation event that is created at setup (ARCHITECTURE §11.9) | Not verifiable | The comparison with OpenPGP revocation certificates was not researched in the budget. The Keybase page only notes that a dishonest key server can "ignore updates that revoke keys" ([Keybase docs](https://book.keybase.io/docs/server)). | Research OpenPGP revocation certificate practice before the format decision in §19. |
| 22 | Approvals are third-party verifiable; no deniability by default (ARCHITECTURE §16.4) | Confirmed | This is the opposite of messenger design. Signal wants a deniable handshake, and the signature on the ephemeral key in PQXDH already reduces deniability ([Fiedler and Janson, PoPETs 2024](https://www.petsymposium.org/popets/2024/popets-2024-0148.php), search summary). | Keep the decision. Add to §16.4 that the request is signed too (§7.5), so the question of the initiator is also transferable proof. |
| 23 | "Cryptographic verifiability is not the legal qualification of an electronic signature" (ARCHITECTURE §16.4) | New information | eIDAS Article 25(1): an electronic signature "shall not be denied legal effect and admissibility as evidence" only because it is electronic. Article 25(2): only a qualified electronic signature equals a handwritten signature ([Regulation 910/2014, Article 25](https://www.legislation.gov.uk/eur/2014/910/chapter/III/section/4), search summary). | Keep "no legal qualification". Add a warning for users: in some jurisdictions a signed approval can be used as evidence. This needs legal review. |
| 24 | Critical screen: large text, screen reader, color is not the only carrier (ARCHITECTURE §16.7) | Confirmed | WCAG 2.2 Success Criterion 3.3.4 requires, for legal commitments and financial transactions, that a submission is reversible, checked, or confirmed by "a mechanism ... for reviewing, confirming, and correcting information before finalizing" ([W3C](https://www.w3.org/WAI/WCAG22/Understanding/error-prevention-legal-financial-data.html)). An approval is not reversible (§7.8), so the review screen is the conformance path. | Name WCAG 2.2 and SC 3.3.4 in §16.7 as the reference. |
| 25 | Error prevention on the confirmation screen (ARCHITECTURE §16.7) | New information | Habituation: attention to a repeated warning falls in a five-day work week, and adherence to standard warnings fell in a three-week field experiment ([Vance et al., MISQ 2018](https://aisel.aisnet.org/misq/vol42/iss2/3), search summary). The original article asks families to make the check a habit ([article](https://shkspr.mobi/blog/2026/11/your-family-should-have-a-shared-two-factor-authentication-code/)). | Add habituation of the approver to §3.2. Consider a higher-friction review for `action_approval` than for `contact_check`, and a limit on the request rate of one contact. |
| 26 | "Control characters and ambiguous bidi characters in critical fields are prohibited or are explicitly visualized" (CRYPTOGRAPHY §5.2) | Confirmed | The attack class is real: CVE-2021-42574 (bidirectional override) and CVE-2021-42694 (homoglyphs) ([CERT/CC VU#999008](https://www.kb.cert.org/vuls/id/999008), [Red Hat](https://access.redhat.com/node/6457891), search summaries). No source about bidi spoofing of payment details was found. | Select one rule ("prohibited") for account identifiers. Research Unicode UTS #39 before the schema freeze; it was not opened here. |
| 27 | Pact does not detect a relay and does not prove free will (ARCHITECTURE §3.2, §7.9) | Confirmed | The measured effect in the UK comes from a liability rule, not from a confirmation screen: the evaluation for the PSR estimates GBP 73 million less fraud ([PSR](https://www.psr.org.uk/news-and-updates/latest-news/news/payment-fraud-falls-by-73m-following-psr-reimbursement-scheme/); [Frontier Economics summary](https://www.frontier-economics.com/media/2ctd3jq2/app-fraud-evaluation-final-summary-report-26-06-26.pdf), search summary). APP losses still rose 19 percent in 2025 ([UK Finance](https://www.ukfinance.org.uk/news-and-insight/press-release/fraud-report-2026-press-release)). | Keep the limits. Consider a "wait" recommendation in the result text for a large amount. Evidence for payment delays was not found. |
| 28 | Two mandatory signatures: ECDSA P-256 and ML-DSA-87 (README; ARCHITECTURE §1.1) | Confirmed | ANSSI "still strongly emphasizes the necessity of hybridation"; the exception is hash-based signatures ([ANSSI follow-up position paper](https://cyber.gouv.fr/en/publications/follow-position-paper-post-quantum-cryptography), search summary). BSI requires non-hash-based PQC, ML-DSA included, in hybrid form ([Fraunhofer AISEC comparison](https://www.aisec.fraunhofer.de/en/spotlights/Competence-Center-PQC/developments-in-pqc.html), search summary; the BSI PDF was not opened). | No change. Read BSI TR-02102-1 version 2026-01 directly before a citation. |
| 29 | Migration timeline context | New information | NCSC UK: discovery and plan by 2028, highest-priority migration by 2031, complete migration by 2035 ([NCSC, 2025-03-20](https://www.ncsc.gov.uk/guidance/pqc-migration-timelines)). The page discusses hybrid key exchange in browsers. It gives no rule for hybrid signatures. | Optional citation. The NCSC position on hybrid signatures stays not verified. |
| 30 | Cloudflare Radar shows the share of HTTPS requests with a post-quantum key exchange (ARCHITECTURE §8.5, §22.4) | Not verifiable | The Radar page returned HTTP 403. Last figure found: 52 percent of human-generated traffic, in the 2025 Year in Review ([Cloudflare blog](https://blog.cloudflare.com/radar-2025-year-in-review/), search summary). A commenter on 2026-11-29 quotes "28.7% of the origins supporting it" ([HN 50693569](https://news.ycombinator.com/item?id=50693569)); this is a comment, not a measurement that was checked. | The specification gives no number, which is correct. Check the page by hand if a number is added. |
| 31 | The Clay Mathematics Institute lists P versus NP as open (CRYPTOGRAPHY §2.3) | Confirmed | The page carries the tag "Unsolved"; page metadata: modified 2026-11-24 ([Clay](https://www.claymath.org/millennium/p-vs-np/)). | No change. |
| 32 | Unverified and unknown devices get no trust (ARCHITECTURE §5.5, §6.4) | Confirmed | The trend in messengers is the same. Matrix v1.18 recommends that encrypted to-device messages are not sent to devices that are not cross-signed ([Matrix v1.18, 2026-03-26](https://matrix.org/blog/2026/03/26/matrix-v1.18-release/), search summary). Element announced the exclusion of unverified devices for April 2026 ([Element blog](https://element.io/blog/verifying-your-devices-is-becoming-mandatory-2/), search summary). Whether Element shipped it on time was not verified. | No change. |

### 6.3. Details

#### 6.3.1. The original article and the discussion (topic A.1)

**The proposal.** Terence Eden published the article on 2026-11-29 ([article](https://shkspr.mobi/blog/2026/11/your-family-should-have-a-shared-two-factor-authentication-code/)). The steps:

1. Generate one TOTP QR code. The author gives a browser tool for this ([Family-TOTP-QR-Generator](https://edent.codeberg.page/Family-TOTP-QR-Generator/), MIT license per the author's comment).
2. Each family member scans the same code into an authenticator application.
3. To verify a caller, ask for the first three digits of the current code.
4. The caller then asks for the last three digits. The author gives the reason: "It's very easy for a scammer to say 'Yes, that's the correct code' without knowing the actual code."

The author accepts a guess chance of 1 in 1,000 for one half of the code. He lists five failure modes: compromised device ("You have verified the code, but not the person"), coercion ("You have verified the person but not their actions"), interception by a man in the middle who passes the codes on, impersonation ("One code shared by many people means any of those people can pretend to be each other"), and drift. He also writes: "If someone genuinely has lost their phone, you'll need another way to verify them" and "It isn't just for emergencies; it needs to be normal."

**The link error.** ARCHITECTURE §22.5 links `news.ycombinator.com/item?id=50693569`. That page is "Post-quantum encryption adoption (cloudflare.com)", 264 points, 127 comments at fetch time. The article page links `item?id=50687538`, which is "Your family should have a shared two-factor authentication code (shkspr.mobi)", 376 points, 132 comments at fetch time. The comments of the incorrect thread include unverified rumours about cryptanalysis; this report does not use them.

**Strongest objections and alternatives in the correct thread** ([HN 50687538](https://news.ycombinator.com/item?id=50687538)):

| Objection or alternative | Commenter | Does the specification answer it? |
| --- | --- | --- |
| The phone can be dead, lost, or in a lake; then the scheme fails | Telaneo, blue_sauce_bean; also Olivier Dagenais on the blog | No. The design needs both phones. §11.8 gives the safe exit (new identity, new pairing), but there is no path for the urgent honest case. |
| A static passphrase or a private question is simpler and needs no device | blue_sauce_bean, jdprgm, robrain | Partly. §1.2 explains the weakness of a shared secret. It does not compare the usability. |
| Memory questions fall to social engineering and to bad memory | bradknowles, dspillett | Yes. Keys do not depend on memory. |
| "Just calling them back provides a lot of protection" | snowwrestler | No. §7.9 tells the user to start from the verified card. The specification does not say when a call back is sufficient. |
| Use Signal with verified safety numbers; "Don't roll your own cryptographic schemes" | dminuoso | Partly. §2.2 excludes a messenger. The specification does not explain why a verified messenger chat is not sufficient. Inference: the answer is the typed intent, the per-request freshness, and the signed record. A verified chat proves the account, not the exact terms. |
| Normal family channels are "already in some way MFA"; if you doubt them, the usual path is compromised | mistercow | Partly. Inference: this is the case where Pact adds value, because trust does not depend on the messenger account. The specification does not state this positioning. |
| The scammer says "I don't have my phone" (arrest story) | zzzeek | No explicit rule for the "no answer" case in user terms. |
| A cloned voice is used to cause fear, with no time for a check | 3RTB297 | No. Time pressure is not in §3.2. |
| Duress phrase ("I'm NOT OK" variant) | 3RTB297; blog comment 6 | No. See finding 7. |
| Non-technical people will ignore it | TeddyDD | No. See finding 10. |
| "I've just told grandma I will never ask her for money over the phone"; "It can always wait until tomorrow" | Telaneo | No. A policy rule and a delay are not in the design. |
| A printed one-time pad, exchanged in person; "not immune to some sort MITM relay attack" | antihero | Yes for impersonation between members; the relay limit is the same (§7.9). |
| "Can we make an app that wraps modern OpenPGP (V6, with PQC ...) into a seamless version of this where each person has one key?" | Velocifyer | Yes. This is the direction of the specification, with device keys in place of one key for each person. |

Inference: the specification answers each cryptographic limit of the article. The discussion shows that readers reject the family TOTP mainly for effort and availability, and the specification increases both costs.

#### 6.3.2. Measured scale of impersonation fraud (topic A.2)

- **UK, 2025.** APP fraud losses GBP 576.4 million (up 19 percent); 248,070 cases (up 7 percent). "Almost £1.3 billion was stolen" in total. Banks prevented GBP 1.68 billion of unauthorised fraud. UK Finance says that most APP fraud starts on online platforms or through telecoms ([UK Finance press release, June 2026](https://www.ukfinance.org.uk/news-and-insight/press-release/fraud-report-2026-press-release)). The report PDF ([link](https://www.ukfinance.org.uk/system/files/2026-06/UK%20Finance%20Fraud%20Report%202026.pdf)) was not opened, so the impersonation categories are not in this report.
- **USA, FBI IC3, 2025 report (April 2026).** Secondary reports: 1,008,597 complaints; USD 20.877 billion of losses, up 26 percent; people aged 60 or more lost USD 7.7 to 7.8 billion, up 59 percent; 22,364 AI-related complaints with USD 893 million of losses, the first year with an AI section ([The Register, 2026-04-07](https://www.theregister.com/2026/04/07/cybercrime_losses_reach_alltime_high/), [CyberScoop](https://cyberscoop.com/fbi-internet-crime-complaint-center-annual-cybercrime-report/), [iTnews](https://www.itnews.com.au/news/ai-assisted-fraud-makes-big-debut-in-fbis-cybercrime-stats-624819), search summaries). The IC3 PDF was not opened. No grandparent-scam figure was found.
- **USA, FTC, 2025 data.** Imposter scams: more than 1 million reports, USD 3.5 billion of losses, up nearly 20 percent; all fraud about USD 15.9 billion ([FTC press release, June 2026](https://www.ftc.gov/news-events/news/press-releases/2026/06/ftc-data-show-people-reported-losing-3-point-5-billion-imposter-scams-2025), HTTP 403 on fetch; figures from [BleepingComputer](https://bleepingcomputer.com/news/security/ftc-warns-of-record-35-billion-losses-to-imposter-scams-in-2025) and [The Spokesman-Review, 2026-04-03](https://www.spokesman.com/stories/2026/apr/03/americans-lost-a-record-159-billion-to-scams-in-20), search summaries). Business and government impersonation dominate the breakdown that the search returned. The family and friend share was not found.
- **Europe.** Europol released IOCTA 2026 on 2026-04-28 ([PDF](https://www.europol.europa.eu/cms/sites/default/files/documents/IOCTA-2026.pdf), not opened). Press coverage says that it names AI voice cloning and live video deepfakes as amplifiers of fraud ([SecurityWeek](https://www.securityweek.com/ai-is-turbocharging-organized-crime-eu-police-agency-warns/amp/), search summary). No number was retrieved.
- **Official advice.** FBI: "Create a secret word or phrase with your family to verify their identity"; listen to tone and word choice; limit public voice and image content ([IC3 PSA I-120324-PSA, 2024-12-03](https://www.ic3.gov/psa/2024/PSA241203)). UK Take Five: "Stop", "Challenge", "Protect" ([UK Finance](https://www.ukfinance.org.uk/news-and-insight/press-release/fraud-report-2026-press-release)). The US National Cybersecurity Alliance runs a safe word campaign ([staysafeonline.org](https://www.staysafeonline.org/campaigns/safeword), not opened).

Inference: the reports confirm the scale of impersonation fraud in general. They do not isolate the case that Pact addresses (a known private person is impersonated). The largest loss categories (investment, purchase, bank and government impersonation) are outside the design, because the victim has no paired contact to ask.

#### 6.3.3. Contact verification in messengers (topic B.3)

- **Signal.** Signal launched "Automatic Key Verification" on key transparency in August 2026, with Cloudflare and Trail of Bits as "trusted third-party auditors". Signal states: key transparency "does not verify the identity of the user who controls a particular phone number or username", and "additional verification (such as following up after a Safety Number change) would still be necessary to detect a scenario where Mallory has fully taken control of Alice's account" ([Signal blog](https://signal.org/blog/automatic-key-verification/); date from [Trail of Bits, 2026-08-11](https://blog.trailofbits.com/2026/08/11/how-trail-of-bits-helps-verify-the-integrity-of-your-signal-chats/)).
- **WhatsApp.** Key transparency is built on CONIKS, SEEMless, and Parakeet, with an open-source directory and Cloudflare as auditor ([Engineering at Meta, 2023-04-13](https://engineering.fb.com/2023/04/13/security/whatsapp-key-transparency/), [Cloudflare blog](https://blog.cloudflare.com/key-transparency), search summaries).
- **Apple.** iMessage Contact Key Verification uses key transparency plus a manual comparison of a Public Verification Code. Apple says that it is designed to detect attacks against iMessage servers and "isn't designed to prevent fraud such as phishing or other text-based scams" ([Apple Support 118246](https://support.apple.com/en-tj/118246), [Apple Security Research](https://security.apple.com/blog/imessage-contact-key-verification/), search summaries).
- **Threema.** Three levels. The highest level needs a scan of the QR code of the contact in person ([Threema FAQ](https://threema.com/faq/levels_expl), search summary).
- **Matrix.** See finding 32.
- **User comprehension.** "Action Needed!" (SOUPS 2018): prompts made the ceremony faster, but many users stayed unsure about its purpose ([USENIX](https://www.usenix.org/conference/soups2018/presentation/vaziripour)). Wu et al. (SOUPS 2019) redesigned the Signal warnings with a comprehension-first method ([USENIX](https://www.usenix.org/conference/soups2019/presentation/wu)). Turner, Shahandashti, and Petrie (ARES 2023, 162 participants) measured how the length of numeric fingerprints affects errors; Signal and WhatsApp use 60 digits ([White Rose](https://eprints.whiterose.ac.uk/200111/8/The_Effect_of_Length_on_Key_Fingerprint_Verification_Security_and_Usability_Accepted_Manuscript.pdf)). All three are search summaries; the papers were not opened.

Inference: the in-person QR pairing of §6.1 is equal to the strongest existing practice. The trend of 2023 to 2026 is automation of key consistency through logs and auditors, because users do not do manual checks. Pact goes the other way: it makes the manual in-person step mandatory and has no log. This is a deliberate trade, and the user studies are the main risk for it.

#### 6.3.4. Transaction and intent confirmation (topic B.4)

- **FIDO / WebAuthn.** The Level 1 extensions `txAuthSimple` and `txAuthGeneric` were removed from Level 2 because no browser implemented them. A working group member said that the removal was not a deprecation. A revised extension was discussed in 2024 ([W3C issue 1386](https://github.com/w3c/webauthn/issues/1386), [fido-dev](https://groups.google.com/a/fidoalliance.org/g/fido-dev/c/IN48MRHj4yg), [PR 2020](https://github.com/w3c/webauthn/pull/2020), search summaries).
- **W3C Secure Payment Confirmation.** Candidate Recommendation Draft; latest version found is dated 2026-07-02. Progress needs "two independent, interoperable implementations in user agents" ([W3C](https://www.w3.org/TR/2026/CRD-secure-payment-confirmation-20260702/), [Web Payments WG 2026](https://www.w3.org/groups/wg/payments/activity/2026/), search summaries).
- **EU PSD2.** Dynamic linking: the authentication code is linked to the amount and the payee (Article 5 of Regulation 2018/389, through [EBA Q&A 2025_7678](https://www.eba.europa.eu/single-rule-book-qa/qna/view/publicId/2025_7678), search summary). The phrase "what you see is what you sign" was not found in an official text.
- **EU PSR / PSD3.** Commentaries of April 2026 say: subject to formal adoption; application 21 months after entry into force; mandatory verification of payee; a refund right when a fraudster impersonates the payment service provider ([PwC, April 2026](https://legal.pwc.de/content/services/regcore-client-alert/pwc-client-alert-eus-new-payments-framework-april-2026.pdf), [Clifford Chance, April 2026](https://www.cliffordchance.com/content/dam/cliffordchance/briefings/2026/04/impact-of-psd3-are-you-ready.pdf), search summaries). The legal texts were not opened.
- **EUDI Wallet.** The `transaction_data` feature of OpenID4VP binds a presentation to payment data; hashes of the transaction data are part of the presentation ([EWC RFC 008](https://ewc-consortium.github.io/eudi-wallet-rfcs/payment-rfcs/ewc-rfc008-payment-data-confirmation.html), [German BMI architecture concept](https://bmi.usercontent.opencode.de/eudi-wallet/eidas-2.0-architekturkonzept/content/upcoming-features/qes/), search summaries). A vendor paper says that payment service providers must accept the wallet for authentication by 2027-12-24 ([iGrant.io](https://igrant.io/papers/payment-authorisation-in-eudi-wallets-igrantio-paper-v2.3.pdf), search summary; vendor source).
- **Android Protected Confirmation.** The relying party checks the signature, the attestation chain, the `TRUSTED_CONFIRMATION_REQUIRED` flag, and `extraData` "to make sure that this confirmation message belongs to a new request". Android warns that the function is not a confidential channel ([Android](https://developer.android.com/privacy-and-security/security-android-protected-confirmation)).
- **Confirmation of Payee.** Pay.UK calls it "an important safeguard" with millions of checks each day ([Pay.UK](https://www.wearepay.uk/protection-and-fraud-prevention-in-payments/), search summary). No measured effect after rollout was found.

Inference, how a signed typed intent between two private persons differs:

1. **Who confirms.** In each scheme above, the payer confirms the payer's own payment to an institution. In Pact, a third person confirms a claim about a request. Dynamic linking does not help when the payer is deceived; Pact asks a second human.
2. **Who relies.** The relying party above is a bank or a merchant with a server, a risk engine, and legal liability. In Pact it is a private person with one phone.
3. **Effect.** A PSD2 code authorizes a payment. A Pact result authorizes nothing (§2.3). It is evidence for a human decision.
4. **Payee data.** Confirmation of Payee checks a name against the account register of a bank. Pact cannot check that the account belongs to the contact; it shows only that the contact approved these digits.

#### 6.3.5. Existing products near the idea (topic B.5)

| Product | What it does | Security model as documented |
| --- | --- | --- |
| Family-TOTP-QR-Generator (Terence Eden, 2026-11) | Browser tool that makes one TOTP QR code for a family | Shared TOTP secret; limits listed by the author ([article](https://shkspr.mobi/blog/2026/11/your-family-should-have-a-shared-two-factor-authentication-code/)) |
| Trust Onion (Alibi Ledger, LLC; 2026-09-03) | Free application; a group joins by QR code; three codewords rotate each 60 seconds; "Proofie" timestamped live selfie | "The codewords are generated locally on each family member's device. Nothing is transmitted over the internet or stored on Trust Onion's servers"; no account; works offline ([press release](https://cybermagazine.com/globenewswire/3356048)). Inference: a shared group secret, so each member can impersonate each other member, and a middleman can relay the words. The press release does not discuss these limits. |
| SlashID Mutual TOTP (April 2026) | Enterprise: caller and help desk each see a six-digit code on a verified device; "codes must match" | "cryptographic mutual verification"; "no face scan · no recording" ([SlashID](https://www.slashid.com/use-cases/stop-impersonation-attacks/); date from [TechIntelPro](https://techintelpro.com/news/cybersecurity/ai/slashid-launches-mutual-totp-to-combat-vishing-and-deepfake-attacks), search summary). Depends on the identity service of the vendor. |
| Beyond Identity RealityCheck | Verified identity badge for participants in Zoom and Microsoft Teams | Cryptographic device authentication and risk checks ([The Hacker News, May 2025](https://thehackernews.com/2025/05/deepfake-defense-in-age-of-ai.html?hl=en), search summary) |
| isVerified | Mobile applications that detect synthetic audio in a call | Detection, not cryptography ([SecurityWeek](https://www.securityweek.com/isverified-emerges-from-stealth-with-voice-deepfake-detection-apps/), search summary) |
| Savi Security (2026-07) | Filters scam texts, screens voicemail, monitors live calls; USD 7.99 for each month | Screening ([AZFamily, 2026-07-16](https://azfamily.com/2026/07/16/brothers-launch-ai-scam-protection-app-after-mother-targeted-by-voice-cloning-fraud), search summary) |

No product with individual device keys and a signed answer to a typed intent was found. The result is from two searches only.

#### 6.3.6. Short authentication strings and pairing (topic B.6)

- **ZRTP.** RFC 6189 §4.4.1.1 states: "The use of hash commitment in the DH exchange constrains the attacker to only one guess to generate the correct Short Authentication String (SAS) ... A 16-bit SAS, for example, provides the attacker only one chance out of 65536 of not being detected. Without this hash commitment feature, a MiTM attacker would acquire both the pvi and pvr public values from the two parties before having to choose his own two DH public values" ([RFC 6189](https://www.rfc-editor.org/rfc/rfc6189.txt)). This confirms ARCHITECTURE §6.3.
- **Vaudenay SAS.** The protocol relies on an extractable or equivocable commitment; the attack bound is about QA·QB·2^-k plus a negligible term ([CRYPTO 2005](https://www.iacr.org/conferences/crypto2005/p/1.pdf); [Pasini and Vaudenay, PKC 2006](https://www.iacr.org/archive/pkc2006/39580401/39580401.pdf); search summaries, papers not opened).
- **PAKE.** RFC 9383 (September 2023, Informational, independent submission): SPAKE2+ is augmented, "only one party makes direct use of the password", typical roles are client (Prover) and server (Verifier), and it was not selected by the CFRG competition ([RFC 9383](https://www.rfc-editor.org/rfc/rfc9383.txt)). CPace: draft 21, 2026-04-23, in IESG review, intended status Informational ([datatracker](https://datatracker.ietf.org/doc/draft-irtf-cfrg-cpace/), search summary). Hybrid post-quantum PAKE: individual draft, version 02 of July 2026 ([datatracker](https://datatracker.ietf.org/doc/draft-vos-cfrg-pqpake/), search summary).
- **Bluetooth numeric comparison and Matter commissioning** were not researched in the budget.

Inference, what a remote pairing design should use:

1. A SAS with commitment (Vaudenay or ZRTP pattern) fits when the two users compare a short value on a channel that they trust for integrity, for example a live call. In 2026 a voice call is no longer such a channel, because the threat is voice cloning. The specification's "channel check" condition carries all the weight.
2. A balanced PAKE fits when the two users share a short secret through a different channel (for example, on paper or in person earlier). Then no human comparison of a value is necessary. SPAKE2+ (RFC 9383) is the wrong shape for two peers, because it is a client and server protocol.
3. Neither path has a standardized post-quantum form. A remote pairing would bind ML-DSA and X-Wing bundles through a classical SAS or PAKE. An attacker must break it at the time of pairing, so this is an authentication risk, not a "record now, decrypt later" risk.

#### 6.3.7. Multiple devices, revocation, and recovery (topic B.7)

- **Signal linked devices.** Google Threat Intelligence Group (2025-02-19): groups aligned with Russia make malicious QR codes that link the account of a victim to a device of the attacker; named clusters include UNC5792, UNC4221, and APT44 ([GTIG](https://cloud.google.com/blog/topics/threat-intelligence/russia-targeting-signal-messenger), search summary).
- **Keybase.** Each account has a public "sigchain", "an ordered list of statements about how the account has changed over time". Each device has its own key ("sibkey"). "You add and remove sibkeys by adding links to your sigchain. Since every link is checked against the state of the account at that point in the sigchain, old links remain valid even if their signing keys are revoked later." The per-user key generation "increments whenever the per-user keys are rotated, typically after a device revocation". The server publishes a signed Merkle root, and clients "can find evidence of malicious rollback". Keybase names the PGP failure that it avoids: "a dishonest key server can still choose to ignore updates that revoke keys" ([Keybase docs](https://book.keybase.io/docs/server)).
- **Apple recovery contact.** "During the account recovery process, they can get a recovery code for you." "Your recovery contacts won't have any access to your account, only the ability to give you a code. To protect your privacy, Apple doesn't know who your recovery contacts are." With Advanced Data Protection, a recovery contact can also help the user get access to end-to-end encrypted data ([Apple Support 102641](https://support.apple.com/en-us/102641)).
- **Wallet social recovery.** Commentary sources name three risks: enough guardians collude; an attacker deceives single guardians; guardians are not available and the wallet is frozen. Argent and Loopring guardians hold only the power to rotate the key ([Cantina](https://cantina.xyz/blog/smart-wallet-social-recovery-risks), [Spark glossary](https://www.spark.money/glossary/social-recovery), search summaries). No peer-reviewed study was found. No source that compares Shamir shares with threshold signatures was found.
- **OpenPGP revocation certificates** were not researched.

Inference:

1. ARCHITECTURE §11.2 is a sigchain without the server Merkle tree. The Keybase design shows why the tree existed: to detect a withheld or rolled-back chain. Pact replaces it with the trust head, which is weaker (see 6.3.8).
2. The Keybase rule "old links stay valid after revocation" agrees with §11.3 ("stores the event for later verification of history").
3. The Signal attack shows that the device admission step is a main target. §11.1 has the correct control (a signature by the old device). The user interface of that step is as critical as the approval screen.
4. Guardian recovery (§11.7) puts guardians in the position of Anna in the README example: a caller claims to be the owner and asks for a recovery approval. The specification says "Each guardian verifies the owner in their own way". This is the original problem again, with a higher prize.

#### 6.3.8. Key transparency, gossip, and the trust head (topic B.8)

- **IETF KEYTRANS.** The working group charter: specify an architecture (Informational) and "standardize the core scheme for providing verifiability for identity-to-public-key bindings". Milestones on the page: architecture to the IESG in March 2025; core mechanism and MLS integration to the IESG in November 2025 ([datatracker](https://datatracker.ietf.org/wg/keytrans/about/)). Whether the milestones were met was not verified. No KEYTRANS RFC appeared in the search results.
- **Deployments.** WhatsApp (2023), Apple (2023), and Signal (2026) all use a provider log plus auditors (sources in 6.3.3).
- **Limits in the literature.** CONIKS: if the provider and most auditors are compromised, different clients can get different views; an offline client does not catch a bad binding when it occurs; detection uses an out-of-band step ([Stanford CS 350S lecture 4](https://cs350s.stanford.edu/lectures/lecture_4.pdf), search summary). Gossip: an out-of-band network is hard to find, detection is eventual and depends on communication patterns, and gossip can disclose who talks to whom ([Fortress, arXiv 2610.26327](https://arxiv.org/pdf/2610.26327), search summary). A 2024 paper argues that gossip, blockchains, and auditor committees are not satisfying for consistency ([ePrint 2024/879](https://eprint.iacr.org/2024/879.pdf), search summary). A witness-based gossip protocol prevents split views when a threshold of witnesses is honest ([Meiklejohn et al., arXiv 2011.04551](https://arxiv.org/pdf/2011.04551.pdf), search summary).

Inference on the trust head (§11.4):

1. Key transparency solves a different problem: a provider that lies about the keys of an account. Pact has no provider, and keys are pinned in person, so that problem does not exist. The trust head addresses the remaining problem, which is the freshness of revocation.
2. The trust head is in-band gossip of the sender about the sender's own state. It has the limits that the literature gives for gossip: detection is eventual, it depends on which honest device sends a message, and a carrier can stop it. §11.4 already states these limits.
3. One limit is not stated fully. With one device for each person (the common case), no honest second device exists that can send a newer head. Then the trust head gives nothing, and revocation depends only on the self-revocation event (§11.9) and on forwarding.
4. The cross-check of heads between contacts (§11.4, last paragraph) discloses relationships, as the gossip literature warns. §16.2 states this for forwarding. The cross-check needs the same statement.

#### 6.3.9. Non-repudiation, deniability, and legal status (topic B.9)

- **Messaging.** Signal wants a deniable initial handshake. PQXDH "does not meet the same deniability guarantees as X3DH due to the signature on the ephemeral key" ([Fiedler and Janson, PoPETs 2024](https://www.petsymposium.org/popets/2024/popets-2024-0148.php), search summary). A later analysis finds PQXDH deniable against "harvest-now-judge-later" attacks and proposes ring signatures for deniable post-quantum authentication ([Katsumata et al., USENIX Security 2025](https://www.usenix.org/conference/usenixsecurity25/presentation/katsumata), search summary). The predecessor of Signal used an OTR derivative with a deniable key exchange (same sources).
- **eIDAS.** Article 25(1): an electronic signature is not denied legal effect or admissibility as evidence only because it is electronic (the full wording of the paragraph was not retrieved). Article 25(2): a qualified electronic signature has the legal effect of a handwritten signature. An advanced electronic signature must meet Article 26; its first requirement is that it is "uniquely linked to the signatory". Regulation (EU) 2024/1183 amended the regulation ([Regulation 910/2014 on legislation.gov.uk](https://www.legislation.gov.uk/eur/2014/910/chapter/III/section/4), search summary; EUR-Lex was not opened).

Inference:

1. The decision in §16.4 is coherent with the purpose. A deniable approval has no value as a record. But it changes the risk for the approver: a coerced or mistaken approval is permanent proof against the approver.
2. The request is signed too (§7.5). The initiator also creates transferable proof of the question, with the amount and the account. §16.4 speaks only about "a signed consent".
3. "No legal qualification" is correct for the qualified level. It does not mean "no legal effect". Under Article 25(1), a court can admit the signed object as evidence. The user text must not suggest that a Pact approval has no legal weight. This needs review by a lawyer.

#### 6.3.10. Usable security of confirmation screens (topic B.10)

- **Habituation.** An fMRI study (25 participants) found that a polymorphic warning resists habituation better than a standard warning. A longitudinal study found a sharp fall of attention in a five-day work week. A three-week field experiment with permission warnings found that adherence fell for standard warnings and stayed high for polymorphic warnings ([Vance, Jenkins, Anderson, et al., MISQ 2018](https://aisel.aisnet.org/misq/vol42/iss2/3); [BYU archive](https://scholarsarchive.byu.edu/facpub/9306); search summaries). Readers of a 2015 summary noted that polymorphic designs can make a real warning harder to tell from an imitation ([Schneier on Security, 2015](https://www.schneier.com/blog/archives/2015/03/how_we_become_h.html), search summary).
- **Push fatigue and number matching (CISA guidance)** were not retrieved.
- **Bidi and homoglyphs.** "Trojan Source": CVE-2021-42574 uses bidirectional control characters so that the displayed order differs from the logical order; CVE-2021-42694 uses homoglyphs ([CERT/CC VU#999008](https://www.kb.cert.org/vuls/id/999008), [Red Hat RHSB-2021-007](https://access.redhat.com/node/6457891), search summaries). No source about payment details was found. Unicode UTS #39 was not opened.
- **Accessibility.** WCAG 2.2 SC 3.3.4 "Error Prevention (Legal, Financial, Data)": for pages that cause legal commitments or financial transactions, at least one is true: "Reversible", "Checked", or "Confirmed: A mechanism is available for reviewing, confirming, and correcting information before finalizing the submission". The intent is "to help users with disabilities avoid serious consequences as the result of a mistake when performing an action that cannot be reversed" ([W3C](https://www.w3.org/WAI/WCAG22/Understanding/error-prevention-legal-financial-data.html)). WCAG applies to web content; its use for a native application is by analogy. Other criteria (accessible authentication, target size) were not opened.

Inference: the article asks for a daily habit, and the research says that a daily prompt loses attention in days. The two roles differ. For the initiator, a habit is good. For the approver, a habit of approval is the attack surface of the relay in §7.9. The specification can separate them: frequent `contact_check` with low friction, rare `action_approval` with a review that the user cannot complete by reflex.

#### 6.3.11. Coercion, relay, and measures with a measured effect (topic B.11)

- **UK reimbursement rule.** In force from October 2024. An independent evaluation by Frontier Economics (published about 2026-07-01) covers the first year and estimates that the rules cut fraud losses by about GBP 73 million for each year, with benefits above costs in the short term ([PSR](https://www.psr.org.uk/news-and-updates/latest-news/news/payment-fraud-falls-by-73m-following-psr-reimbursement-scheme/), headline opened; [Frontier summary report](https://www.frontier-economics.com/media/2ctd3jq2/app-fraud-evaluation-final-summary-report-26-06-26.pdf), search summary). In Q1 2026, 89 percent of claim value was reimbursed, GBP 72.6 million ([PSR dashboard, updated 2026-07-30](https://www.psr.org.uk/information-for-consumers/app-scams-reimbursement-dashboard/), search summary).
- **Contested.** Which? argues that the interventions did not stop the growth of fraud ([Which?](https://www.which.co.uk/news/article/are-new-fraud-refund-rules-working-aazXh3x5rNAZ), search summary). UK Finance reports that APP losses rose 19 percent in 2025 and asks for duties on technology and telecoms companies ([UK Finance](https://www.ukfinance.org.uk/news-and-insight/press-release/fraud-report-2026-press-release)).
- **Confirmation of Payee.** Only pilot data was found: "an average 40% uplift in fraud detection at a 5:1 false positive rate" before the national rollout (Pay.UK, search summary; the page that owns the figure was not identified).
- **Payment delays, cooling-off periods, and warning screens.** No measured effect was found in this pass.

Inference: the published evidence supports measures that move liability and that work at the bank. No published evidence was found that a confirmation step on the device of the victim reduces APP fraud. Pact differs because the confirmation comes from a second person, but no evidence for or against that exists in these sources. The limits in §3.2 and §7.9 are stated correctly.

#### 6.3.12. Post-quantum guidance, Cloudflare Radar, and P vs NP (topic B.12)

- **NCSC UK** (published 2025-03-20): by 2028 define goals, complete discovery, build an initial plan; by 2031 complete the highest-priority migration; by 2035 complete migration of all systems. The page notes that browsers use "a hybrid of both traditional key exchange and post-quantum key exchange using ML-KEM" and that post-quantum signatures in the WebPKI are an open problem. It gives no rule for hybrid signatures ([NCSC](https://www.ncsc.gov.uk/guidance/pqc-migration-timelines)). A related NCSC blog post is dated 2026-11-24 (title on the same page; not opened).
- **BSI (Germany).** Secondary sources: BSI requires non-hash-based PQC in hybrid form; hash-based signatures (SLH-DSA, LMS, XMSS) can be used alone; the recommended ML-DSA parameter sets are ML-DSA-65 and ML-DSA-87 ([Fraunhofer AISEC](https://www.aisec.fraunhofer.de/en/spotlights/Competence-Center-PQC/developments-in-pqc.html), search summary). A trade report describes version 2026-01 of TR-02102 ([postquantum.com](https://postquantum.com/security-pqc/bsi-tr-02102-cryptographic-guideline-update/), search summary). The BSI PDF was not opened.
- **ANSSI (France).** The follow-up position paper "still strongly emphasizes the necessity of hybridation". The only post-quantum algorithms without a systematic hybridation recommendation are the hash-based signatures SLH-DSA, XMSS, and LMS ([ANSSI](https://cyber.gouv.fr/en/publications/follow-position-paper-post-quantum-cryptography), search summary). "ANSSI views on crypto agility" (2026-01-19) was not opened ([ANSSI publications](https://cyber.gouv.fr/publications/anssi-views-post-quantum-cryptography-transition)).
- **Answer to the question.** Yes for BSI and ANSSI: hybrid is recommended for lattice signatures (ML-DSA) as well as for key exchange. For NCSC: not verified.
- **Cloudflare Radar.** The live page returned HTTP 403 ([Radar](https://radar.cloudflare.com/post-quantum)). Last figures found: a majority of human-initiated traffic used post-quantum encryption in the last week of October 2025 ([Cloudflare blog](https://blog.cloudflare.com/pq-2025), search summary), and 52 percent in the 2025 Year in Review ([Cloudflare blog](https://blog.cloudflare.com/radar-2025-year-in-review/), search summary). The figure for today is not verified.
- **P vs NP.** The Clay Mathematics Institute page shows the tag "Unsolved" (page metadata: modified 2026-11-24) ([Clay](https://www.claymath.org/millennium/p-vs-np/)).

#### 6.3.13. Items that were not verified

- FBI IC3 2025 report PDF, FTC press release and data book, Europol IOCTA 2026 PDF, UK Finance report PDF: not opened; figures are from press releases or secondary reports.
- Family and friend impersonation as a separate loss category: no figure.
- Vaudenay paper, usability papers, deniability papers, eIDAS on EUR-Lex, BSI TR-02102-1, ANSSI papers: known through search summaries only.
- Bluetooth numeric comparison, Matter commissioning, OpenPGP revocation certificates, CISA number matching, Unicode UTS #39, Shamir shares compared with threshold signatures: not researched.
- Cloudflare Radar figure for today; NCSC position on hybrid signatures; KEYTRANS milestone status; Element rollout of mandatory verification; device coverage of Android Protected Confirmation.

### 6.4. Sources

Opened and read (page text was fetched):

- https://shkspr.mobi/blog/2026/11/your-family-should-have-a-shared-two-factor-authentication-code/ — 2026-11-29
- https://news.ycombinator.com/item?id=50687538 — 2026-11-29 (correct discussion)
- https://news.ycombinator.com/item?id=50693569 — 2026-11-29/30 (different discussion; the link in the specification)
- https://www.ukfinance.org.uk/news-and-insight/press-release/fraud-report-2026-press-release — June 2026
- https://www.ic3.gov/psa/2024/PSA241203 — 2024-12-03
- https://www.rfc-editor.org/rfc/rfc6189.txt — RFC 6189 (date not captured)
- https://www.rfc-editor.org/rfc/rfc9383.txt — September 2023
- https://datatracker.ietf.org/wg/keytrans/about/ — fetched 2026-11-30
- https://book.keybase.io/docs/server — undated
- https://support.apple.com/en-us/102641 — undated
- https://www.ncsc.gov.uk/guidance/pqc-migration-timelines — 2025-03-20
- https://signal.org/blog/automatic-key-verification/ — August 2026
- https://www.psr.org.uk/news-and-updates/latest-news/news/payment-fraud-falls-by-73m-following-psr-reimbursement-scheme/ — July 2026 (headline and links only)
- https://www.w3.org/WAI/WCAG22/Understanding/error-prevention-legal-financial-data.html — undated
- https://developer.android.com/privacy-and-security/security-android-protected-confirmation — undated
- https://www.claymath.org/millennium/p-vs-np/ — modified 2026-11-24
- https://cybermagazine.com/globenewswire/3356048 — 2026-09-03 (Trust Onion press release)
- https://www.slashid.com/use-cases/stop-impersonation-attacks/ — undated

Fetch failed (HTTP 403):

- https://www.ftc.gov/news-events/news/press-releases/2026/06/ftc-data-show-people-reported-losing-3-point-5-billion-imposter-scams-2025 — June 2026
- https://radar.cloudflare.com/post-quantum — live page

Known through search summaries only (not opened):

- https://edent.codeberg.page/Family-TOTP-QR-Generator/ — 2026-11
- https://www.theregister.com/2026/04/07/cybercrime_losses_reach_alltime_high/ — 2026-04-07
- https://cyberscoop.com/fbi-internet-crime-complaint-center-annual-cybercrime-report/ — April 2026
- https://www.itnews.com.au/news/ai-assisted-fraud-makes-big-debut-in-fbis-cybercrime-stats-624819 — April 2026
- https://bleepingcomputer.com/news/security/ftc-warns-of-record-35-billion-losses-to-imposter-scams-in-2025 — June 2026
- https://www.spokesman.com/stories/2026/apr/03/americans-lost-a-record-159-billion-to-scams-in-20 — 2026-04-03
- https://www.ukfinance.org.uk/system/files/2026-06/UK%20Finance%20Fraud%20Report%202026.pdf — June 2026
- https://www.ibtimes.co.uk/ai-driven-fraud-costs-uk-1-28-billion-1808188 — 2026
- https://www.europol.europa.eu/cms/sites/default/files/documents/IOCTA-2026.pdf — 2026-04-28
- https://www.securityweek.com/ai-is-turbocharging-organized-crime-eu-police-agency-warns/amp/ — 2026
- https://www.staysafeonline.org/campaigns/safeword — undated
- https://blog.trailofbits.com/2026/08/11/how-trail-of-bits-helps-verify-the-integrity-of-your-signal-chats/ — 2026-08-11
- https://engineering.fb.com/2023/04/13/security/whatsapp-key-transparency/ — 2023-04-13
- https://blog.cloudflare.com/key-transparency — undated
- https://support.apple.com/en-tj/118246 — undated
- https://security.apple.com/blog/imessage-contact-key-verification/ — October 2023
- https://threema.com/faq/levels_expl — undated
- https://matrix.org/blog/2026/03/26/matrix-v1.18-release/ — 2026-03-26
- https://element.io/blog/verifying-your-devices-is-becoming-mandatory-2/ — late 2025
- https://www.usenix.org/conference/soups2018/presentation/vaziripour — 2018
- https://par.nsf.gov//servlets/purl/10110670 — returned by the usability search; content not confirmed
- https://www.usenix.org/conference/soups2019/presentation/wu — 2019
- https://eprints.whiterose.ac.uk/200111/8/The_Effect_of_Length_on_Key_Fingerprint_Verification_Security_and_Usability_Accepted_Manuscript.pdf — 2023
- https://github.com/w3c/webauthn/issues/1386 — 2020
- https://groups.google.com/a/fidoalliance.org/g/fido-dev/c/IN48MRHj4yg — undated
- https://github.com/w3c/webauthn/pull/2020 — 2024
- https://www.w3.org/TR/2026/CRD-secure-payment-confirmation-20260702/ — 2026-07-02
- https://www.w3.org/groups/wg/payments/activity/2026/ — 2026
- https://www.eba.europa.eu/single-rule-book-qa/qna/view/publicId/2025_7678 — 2025
- https://legal.pwc.de/content/services/regcore-client-alert/pwc-client-alert-eus-new-payments-framework-april-2026.pdf — April 2026
- https://www.cliffordchance.com/content/dam/cliffordchance/briefings/2026/04/impact-of-psd3-are-you-ready.pdf — April 2026
- https://ewc-consortium.github.io/eudi-wallet-rfcs/payment-rfcs/ewc-rfc008-payment-data-confirmation.html — undated
- https://bmi.usercontent.opencode.de/eudi-wallet/eidas-2.0-architekturkonzept/content/upcoming-features/qes/ — undated
- https://igrant.io/papers/payment-authorisation-in-eudi-wallets-igrantio-paper-v2.3.pdf — undated (vendor)
- https://www.wearepay.uk/protection-and-fraud-prevention-in-payments/ — undated
- https://techintelpro.com/news/cybersecurity/ai/slashid-launches-mutual-totp-to-combat-vishing-and-deepfake-attacks — April 2026
- https://thehackernews.com/2025/05/deepfake-defense-in-age-of-ai.html?hl=en — May 2025
- https://www.securityweek.com/isverified-emerges-from-stealth-with-voice-deepfake-detection-apps/ — undated
- https://azfamily.com/2026/07/16/brothers-launch-ai-scam-protection-app-after-mother-targeted-by-voice-cloning-fraud — 2026-07-16
- https://www.iacr.org/conferences/crypto2005/p/1.pdf — 2005
- https://www.iacr.org/archive/pkc2006/39580401/39580401.pdf — 2006
- https://datatracker.ietf.org/doc/draft-irtf-cfrg-cpace/ — draft 21, 2026-04-23
- https://datatracker.ietf.org/doc/draft-vos-cfrg-pqpake/ — draft 02, July 2026
- https://cloud.google.com/blog/topics/threat-intelligence/russia-targeting-signal-messenger — 2025-02-19
- https://cantina.xyz/blog/smart-wallet-social-recovery-risks — undated (commentary)
- https://www.spark.money/glossary/social-recovery — undated (commentary)
- https://cs350s.stanford.edu/lectures/lecture_4.pdf — undated
- https://arxiv.org/pdf/2610.26327 — October 2026
- https://eprint.iacr.org/2024/879.pdf — 2024
- https://arxiv.org/pdf/2011.04551.pdf — 2020
- https://www.petsymposium.org/popets/2024/popets-2024-0148.php — 2024
- https://www.usenix.org/conference/usenixsecurity25/presentation/katsumata — 2025
- https://www.legislation.gov.uk/eur/2014/910/chapter/III/section/4 — Regulation of 2014-07-23, amended 2024
- https://aisel.aisnet.org/misq/vol42/iss2/3 — 2018
- https://scholarsarchive.byu.edu/facpub/9306 — undated
- https://www.schneier.com/blog/archives/2015/03/how_we_become_h.html — March 2015
- https://www.kb.cert.org/vuls/id/999008 — November 2021
- https://access.redhat.com/node/6457891 — November 2021
- https://www.frontier-economics.com/media/2ctd3jq2/app-fraud-evaluation-final-summary-report-26-06-26.pdf — 2026-06-26
- https://www.psr.org.uk/information-for-consumers/app-scams-reimbursement-dashboard/ — updated 2026-07-30
- https://www.which.co.uk/news/article/are-new-fraud-refund-rules-working-aazXh3x5rNAZ — 2026
- https://www.aisec.fraunhofer.de/en/spotlights/Competence-Center-PQC/developments-in-pqc.html — undated
- https://postquantum.com/security-pqc/bsi-tr-02102-cryptographic-guideline-update/ — 2026
- https://cyber.gouv.fr/en/publications/follow-position-paper-post-quantum-cryptography — 2023
- https://cyber.gouv.fr/publications/anssi-views-post-quantum-cryptography-transition — listing page
- https://blog.cloudflare.com/radar-2025-year-in-review/ — December 2025
- https://blog.cloudflare.com/pq-2025 — late October 2025
