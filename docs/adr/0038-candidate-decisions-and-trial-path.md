<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-038: Candidate decisions and the trial path of the main flows

- Status: Candidate. Each decision below waits for the review of the project owner. None is final.
- Date: 2026-12-16
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

[ADR-037](0037-core-api-for-review-and-result.md) added the release models of the review, the result, the decision, and the comparison codes. The inbox, the pairing, the send of a capsule, and the stores still need open decisions. On 16 December 2026 the project owner asked for two things: release-grade models where no decision is open, and a trial path for the main applications with a candidate choice for each open item. The main applications use the trial path only in debug and trial builds ([§18.2](../ARCHITECTURE.md#182-stage-b-one-vertical-scenario)).

## Candidate decisions

Each row names the option, the reason, and what a release decision still needs. [ARCHITECTURE.md §19](../ARCHITECTURE.md#19-decisions-to-finalize-before-production) marks each row "candidate, owner review pending".

| Item | Candidate option | Reason | Before release |
| --- | --- | --- | --- |
| Capsule backend | RustCrypto `hpke` 0.15.3 with X-Wing (`0x647a`), HKDF-SHA-256, and AES-256-GCM, the pin of the Stage B crate | The reference capsule of [CAPSULE-FORMAT.md](../CAPSULE-FORMAT.md) uses it. The owner selected RustCrypto for Pact-Vault-1 and for the verification of Pact-Sign-1. The pin needs no new crate family | The comparison of [CRYPTOGRAPHY.md §14.1](../CRYPTOGRAPHY.md#141-selection-criteria) on the device targets with the official vectors; the interop test against CryptoKit; owner approval of the pin in a release crate |
| Pairing transcript and key confirmation | The Stage B transcript: an offer (comparison 1 of 2) and an introduction (comparison 2 of 2). Each card carries the management public keys, but the transcript has no proof of possession of them | It is the only transcript that runs on devices today. Both users compare two full 64-byte codes | The Tamarin model ([§17.2](../ARCHITECTURE.md#172-protocol-attacks)); the encrypted key confirmation of [§6.2](../ARCHITECTURE.md#62-transcript-binding); the proofs of possession of [CRYPTOGRAPHY.md §4.5](../CRYPTOGRAPHY.md#45-proof-of-possession-by-key-purpose) |
| Trust head | The field format of the [signed object](../../protocol/schemas/signed-object.md). A trial contact has version 1, and its state hash is the transcript digest of comparison 2 | The candidate format exists, and the signed request already carries it | The reaction rules, the message that asks for missing events, and the form of an event that is not addressed to one contact |
| Capsule representations | File: the capsule bytes, extension `.pact`. Text: `pact1:` and the unpadded base64url of the capsule bytes. QR: Multipart UR fountain frames of the type `pact-capsule` | Each form decodes to the same bytes ([§8.3](../ARCHITECTURE.md#83-capsule-representations)). The prefix states the version | The header review, the limits, the registration of the file type and of the URL scheme. The trial path implements only the bytes |
| Contact and operation records | Two new record types of a local schema 3: a contact (pinned card, relationship, routes, trust state) and an operation (the `OperationRecord` of [§5.2](../ARCHITECTURE.md#52-minimal-entities)). The trial path keeps both in the memory of the session | A schema change needs a review ([§19](../ARCHITECTURE.md#19-decisions-to-finalize-before-production), state format). A session-only store changes no stored format | The schema 3 review, the migration from schema 2, and the rollback rules of the new records |
| Record of the first approval ([DESIGN.md §10.1](../DESIGN.md#101-open-items)) | A record of a local schema 3 whose value is the manifest version of the commit that stored the first approve response. The same transaction writes it. Nothing deletes it, except a new vault | The history keeps full terms for 90 days only ([§16.4](../ARCHITECTURE.md#164-history-and-transferability-of-proofs)), so the fact cannot come from the history. The fact selects only a text | The schema 3 review. The trial path keeps the fact in the memory of the session, so a new session shows the full text again |

## Trial path

- **Feature.** `pact-ffi` gets the Cargo feature `trial`. It is not a default feature. The feature adds the optional dependency `pact-trial`. Debug and trial builds of the main applications enable it. Release builds do not ([§18.2](../ARCHITECTURE.md#182-stage-b-one-vertical-scenario)).
- **Crate.** The code of the trial path is in the crate `crates/pact-trial`, with its own UniFFI namespace `pact_trial`. Thus a build without the feature has the same release bindings, the same callback list that CI checks, and no `hpke`. The trial bindings are separate files.
- **Content.** The crate copies the contact check of the Stage B crate: the candidate pairing, the capsules, the request, the review, the decision, and the result. It does not copy the quorum, the second-device admission, the attestation, or the recipient key rotation. The Stage B crate keeps them for its device tests. Contacts and operations are in the memory of the session only.
- **Release models.** The trial path uses the release models of ADR-037: `PreparedApproval`, `ResponseResult`, and `ComparisonCode`. Its records `TrialReview`, `TrialResult`, and `TrialComparison` have the same fields as the `pact-ffi` records. The decision goes through `PreparedApproval::sign_response`.
- **Names.** Each exported name has the prefix `Trial`, and each doc comment says "candidate".
- **Release check.** `tools/check_release_features.py` fails when the normal dependency graph of `pact-ffi` with its default features contains `pact-trial`, `hpke`, the feature `trial`, or a feature with the prefix `test-`. `tools/check.py` and CI run it.

## Candidate exception: background entry of the trial session

Status: candidate, owner review pending (decision of 16 December 2026, given for the open trial decisions).

- **Reason.** The stage 1 user test sends a capsule through a messenger: the share sheet opens a third-party application, and the user comes back with the reply. Background entry locks the vault ([ARCHITECTURE.md §15.4](../ARCHITECTURE.md#154-asynchrony-and-cancellation)), and the rule above then ends the trial session before the reply comes back. The requester can never accept the reply.
- **Exception.** In debug and trial builds only, the trial session in the memory of the process survives background entry. It keeps the contact, the open operation, and the state of the inbox (the kept capsule, the outgoing request, and the reply to send). The vault still locks at background entry without a change.
- **End of the session.** The trial session ends at a manual lock, at screen off or device lock, at the device lock seen at the return to the foreground, at the detection of screen capture or recording, at process death, and after 5 minutes or more in the background. The time is monotonic and counts deep sleep (Android `SystemClock.elapsedRealtime()`, iOS `ContinuousClock`). The application checks it at the return to the foreground and before each use of the session. Android also uses a timer while the process runs. That timer does not count deep sleep, so after deep sleep the check at the return ends the session. Nothing goes to storage.
- **Signatures.** A system prompt that is open at background entry is cancelled, and its decision fails as cancelled. As for each error inside an operation, this also ends the trial session. Each signature after the return needs the native per-use authorization again. Nothing is signed in the background.
- **Release builds.** Release builds have no trial session, and their background limit is zero, so background entry ends each session. The non-zero background limit and the detection of screen capture are only in debug builds. Release builds have no trial path and keep the rule of [ARCHITECTURE.md §15.4](../ARCHITECTURE.md#154-asynchrony-and-cancellation).
- **Risk.** For up to 5 minutes after background entry, a person who gets the unlocked device can see the trial contact and the request state in the inbox. That person cannot sign, because each signature needs the device authorization, and the trial path has no real request data.
- **Before release.** A release decision needs the store of the contact and the operation records (schema 3), a rule for what survives the vault lock, and a review of the time limit against the threat model of [ARCHITECTURE.md §3](../ARCHITECTURE.md#3-threat-model).

## Consequences

- The platform UI can drive pairing, request, review, decision, and result in debug and trial builds.
- Each candidate above can change. A change of a candidate needs no migration, because the trial path stores nothing that a release build reads.
- The Stage B crate and the trial crate have the same contact check for a time. A later change can make the Stage B crate use the trial crate.
- The root lock file gets `hpke` and the crates that it brings: `aes`, `aes-gcm`, `ctr`, `ghash`, `polyval`, `turboshake`, and `zeroize_derive`. Each has a `cargo vet` exemption, not an audit. [STATIC-ANALYSIS.md](../STATIC-ANALYSIS.md) says that a new crate needs an audit, so these exemptions are an exception that the project owner must approve. Before a release crate uses `hpke`, each crate gets an audit.
- The platform build of a debug or trial application must pass `--features trial` to the build of `pact-ffi`. A later platform change does this. `tools/check_release_features.py` checks only the default features. Thus the same platform change MUST add a check that the release artifacts (the XCFramework and the release `.so` files) have no `uniffi_pact_trial_` symbol.
- Locking the application ends the trial session: it drops the contact and the operation ([§18.2](../ARCHITECTURE.md#182-stage-b-one-vertical-scenario)). Background entry alone does not end it in debug and trial builds (see the candidate exception above). A pairing has one operation at a time, and either device can start the next one in either role. A request without a reply ends only when the session ends. The committed reply stays available for a redelivery until the next review. An error inside an operation ends the session.
- Two open items of ADR-037 get no candidate here, because they are not in §19: the policy field that states the authorization type, and the review text of Protected Confirmation. The trial path has no confirmation key, so it needs neither now.
