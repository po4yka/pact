<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-037: Core models for the review, the decision, and the result of an approval

- Status: Accepted for the parts in "Decision". [ADR-049](0049-protocol-freeze.md#decisions) settled three blocking items of "Open" on 22 December 2026. The other parts of "Open" wait for the project owner.
- Date: 2026-12-16
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

The main applications have the vault, the practice screens, and About. The flows of an approval (inbox, review, confirmation step, decision, result), pairing, and the send of a capsule exist only in the separate Stage B crate [`approval-exchange`](../../tools/compatibility/approval-exchange/). [§18.2](../ARCHITECTURE.md#182-stage-b-one-vertical-scenario) forbids the main applications to use its temporary pairing.

The release crates have most protocol checks of these flows. But `pact-ffi` exports none of them:

| Flow | In the release crates | Not in the release crates |
| --- | --- | --- |
| Inbox | `SignedRequest::verify`, `VerifiedRequest::bind`, `Vault::receive` | The open of a capsule, the contact pins, the operation store |
| Review | The `PreparedApproval` model and its FFI record | A function that makes the model from a request |
| Confirmation step | The same `PreparedApproval` ([DESIGN.md §5.2](../DESIGN.md#52-review)) | — |
| Decision | `PreparedApproval::select`, `response::ReplyPins::prepare` | The native signing callback, the durable commit, the seal of a capsule |
| Result | `response::ReplyPins::verify` | A model of the facts of [§16.5](../ARCHITECTURE.md#165-clear-results), the pending request store |
| Pairing | — | The transcript, the key confirmation, the comparison codes |
| Send of a capsule | `Vault::handoff_response` | The seal, the representations, the outbox |

These items block the missing parts:

- Open decisions of [§19](../ARCHITECTURE.md#19-decisions-to-finalize-before-production): the portable backend of the capsules, the pairing transcript and key confirmation, the trust head, and the capsule representations.
- Records that no document specifies yet: the contact store and the operation store. Each needs a migration of [local schema 2](../VAULT-AND-ARCHIVE.md#local-schema-version-2).
- The record of the first approval ([DESIGN.md §10.1](../DESIGN.md#101-open-items)).

## Decision

The core gets these models now. They need no open decision. They add no dependency and change no stored format.

### Review

`PreparedApproval::for_request` makes the review model from an `AddressedRequest`. Rust checked the two signatures, the route, the responder, and the policy of that request.

- The caller first looks up the local operation of the request. Thus a duplicate gets no second review ([§7.6](../ARCHITECTURE.md#76-approval-algorithm)).
- The function checks the deadline first. An expired request gets no review.
- The terms, the freshness profile, the deadline, and the permitted decisions come from the signed request. The UI does not format or group a value.
- The model states whether the pinned policy requires a trusted confirmation proof.
- A claim names a payer. The payer MUST be the member reference of the requester ([§15.5](../ARCHITECTURE.md#155-ui-model)). Rust rejects a different payer.
- The token gets three values from the checked request: the request hash as `immutable_payload_hash`, the version of the pinned policy, and the epoch of the responder device of the route. The pinned policy has the version of the request, because the bind check requires it.
- The caller gives the local facts that the request does not contain: the name, the device name, the trust state, and the member reference of the requester, the key data status, the number of prompts, the fact of an earlier approval, and the identifiers of the session.

`PreparedApproval::new` stays public for previews and tests. Only `for_request` binds a token to a request.

### Decision

`PreparedApproval::sign_response` makes the signed response to the decision of the user. The UI passes back only the operation ID and the decision ([§15.5](../ARCHITECTURE.md#155-ui-model)).

1. Rust checks the operation ID and the decision against the model, and the model against the request hash.
2. When the pinned request policy requires a trusted confirmation proof, Rust asks for Protected Confirmation first ([§14.4](../ARCHITECTURE.md#144-protected-confirmation)). It checks the returned bytes against the prompt. When the policy requires the proof and this device has no confirmation key, Rust stops with `UnsupportedCapability` before any native call. When this device has an enrolled confirmation key, Rust always asks for the confirmation, also when the policy does not require the proof, because an enrolled responder MUST send a proof ([§14.4](../ARCHITECTURE.md#144-protected-confirmation)). The review model states the confirmation only from the policy: the platform has the enrollment state, and the review text of the confirmation stays open in the Open table.
3. Rust puts the decision into the response `ToBeSigned`. Then it asks for the P-256 signature and the ML-DSA-87 signature. Each signing callback gets the exact `ToBeSigned` bytes and a token. The `immutable_payload_hash` of the token is the hash of these bytes ([§15.2](../ARCHITECTURE.md#152-native-interfaces)).
4. The step number of each signature comes from the prompt count of the review ([DESIGN.md §5.2.3](../DESIGN.md#523-system-authorization-prompts), rule 1). With two prompts, the steps are 1 of 2 and 2 of 2. With one prompt, both signatures have the step 1 of 1. The Protected Confirmation prompt has no step number, because its text must be the exact prompt text.
5. After each native return, Rust checks the token and the deadline again: the session generation, the device epoch, the version of the request policy, and the cancellation generation must be the values of the token ([§15.4](../ARCHITECTURE.md#154-asynchrony-and-cancellation)). The `responder_policy_version` of the response is a different value: it comes from the pins of this device.
6. Rust verifies the finished response with the pinned bundle of this device. On each error it drops the signatures that it has ([DESIGN.md §5.2.3](../DESIGN.md#523-system-authorization-prompts), rule 5).

The native side is the Rust trait `ResponseSigner`. The function does not commit the response: the caller commits it before the UI shows it or the transport sends it. `pact-ffi` gets no callback interface for it now, because no exported call uses it yet. The function borrows the model, so the user can try again after a cancelled prompt. The commit of the operation, not this function, stops a second response to one request ([§7.6](../ARCHITECTURE.md#76-approval-algorithm)).

### Comparison codes

`ComparisonCode` gives a full 64-byte transcript digest as 16 groups of eight lowercase hexadecimal digits, with the position of the code: 1 of 2 for the offer, 2 of 2 for the introduction ([DESIGN.md §5.4](../DESIGN.md#54-pairing)). The model has only full codes ([§6.3](../ARCHITECTURE.md#63-short-codes)). The digest came from the candidate pairing transcript. [Decision 5 of ADR-049](0049-protocol-freeze.md#decisions) selected a pairing without this comparison, so the selected pairing does not use this record. `pact-ffi` exports the record `ComparisonCode`.

### Result

`ReplyPins::verify_result` runs the checks of `ReplyPins::verify`. Both use one sequence of checks, so they cannot accept a different decision. The signatures come first, as [§7.7](../ARCHITECTURE.md#77-response-acceptance-algorithm) orders. The deadline comes before the binding, so that a late response shows no meaning:

1. **Size and signatures.** A failure gives `InvalidEvidence` and no facts, because nothing authenticated the response ([§8.1](../ARCHITECTURE.md#81-capsule)).
2. **Deadline.** A failure fails the freshness fact. A deadline failure inside the binding check also fails the freshness fact.
3. **Binding.** This check covers the request, the route, the endpoints, the trust head, the policy, and the confirmation proof. A failure fails the meaning fact. The code does not separate these causes.

The result has the facts of [§16.5](../ARCHITECTURE.md#165-clear-results) in this order:

| Fact | Source | Status |
| --- | --- | --- |
| Link to the contact | The caller (contact store) | Confirmed if verified in person, else needs attention |
| Owner of the response | Check 1 | Confirmed |
| Meaning: the intent type and the signed decision | Check 3 | Confirmed, failed, or not checked |
| Freshness, with the delay for the deferred profile | Check 2, `issued_at`, the clock | Interactive: confirmed. Deferred: needs attention. Failed after the deadline |
| Key data | The caller | Confirmed if current, else needs attention |
| Trusted display | Check 3 | Present only when Rust verified a proof |

A fact after a failed check, in the order of the checks, is not checked. The headline is the failed fact, or else the first fact that needs attention ([DESIGN.md §5.3](../DESIGN.md#53-result)). A decline is a confirmed meaning with the decision "decline". It is never an approval.

### FFI

`pact-ffi` exports the records `ApprovalResult`, `ResultFact`, `FactSubject`, `FactStatus`, `ContactLink`, `IntentKind`, and `ComparisonCode`. `PreparedApproval` gets `trusted_confirmation_required`. The UI can build its review, confirmation, and result screens and their previews on these records.

No exported call returns a review or a result yet. Such a call needs the contact pins and the operation store. It shows a result only after its durable commit ([§9.2](../ARCHITECTURE.md#92-local-invariants), item 5). Thus `pact-ffi` has no conversion from `ResponseResult` now. The later call converts only a committed result.

## Open

This table keeps the state of 16 December 2026. Later, [ADR-049](0049-protocol-freeze.md#decisions) selected the capsule backend (decision 3), the pairing (decision 5) and the capsule representations (decision 12). [ADR-048](0048-release-journal.md) added a candidate store for contacts and operations. No release crate implements these flows. The record of the first approval, the authorization fact and the review text of Protected Confirmation stay open. The table gives the target shape. It is not a decision. `inbox` and `accept_response` are new names. [§15.1](../ARCHITECTURE.md#151-high-level-api) does not list them.

| Flow | Target API | Blocking item |
| --- | --- | --- |
| Inbox | `inspect_capsule(bytes) -> IncomingResult`, `inbox() -> [InboxItem]` | Capsule backend, operation store, contact store |
| Review | `prepare_approval(item) -> PreparedApproval` | Contact store, record of the first approval |
| Decision | `approve(prepared_operation_id, decision) -> CommittedResult` on top of `sign_response`, with the `PlatformKeyProvider` of [§15.2](../ARCHITECTURE.md#152-native-interfaces) as a callback interface | Operation store, capsule seal |
| Result | `accept_response(bytes) -> ApprovalResult` | Pending request store, capsule open |
| Authorization fact of [§16.5](../ARCHITECTURE.md#165-clear-results) | A fact of `ApprovalResult` | The policy field that states the authorization type ([§7.2](../ARCHITECTURE.md#72-request)) |
| Review text of Protected Confirmation | A line of the review that states the extra confirmation screen when this device has an enrolled key ([DESIGN.md §5.2.3](../DESIGN.md#523-system-authorization-prompts), rule 2) | The enrollment state in the review model, and the text |
| Pairing | `PairingSession` that returns the `ComparisonCode` of each step | Pairing transcript and key confirmation |
| Send | `CapsuleRepresentation` (file, QR frames, text) of stored bytes | Capsule backend, representation header |

## Consequences

- The platform UI of the review, the confirmation step, and the result can use the FFI records now, with sample data in previews and tests.
- The name of the contact, the name of its device, its trust state, its member reference, the key data status, and the first-approval fact are inputs until their records exist. The model does not guess them. The model only carries the trust state for the contact header ([DESIGN.md §4](../DESIGN.md#4-components)). Rust takes no review decision from it.
- `ReplyPins::verify` now checks the signatures before the deadline, as [§7.7](../ARCHITECTURE.md#77-response-acceptance-algorithm) orders. A response that fails both checks now gives the signature error.
- A response that fails the size or signature check does not read or consume the deadline. Thus unauthenticated input cannot make a pending request stale.
- No release crate has the flows of the "Open" table. The Stage B crate and the trial path of [ADR-038](0038-candidate-decisions-and-trial-path.md) have candidate forms of them.

## Code

- `crates/pact-protocol/src/review.rs`: `LocalReview`, `SessionBinding`, `PreparedApproval::for_request`.
- `crates/pact-protocol/src/outcome.rs`: `ResponseResult`, `ResultFact`, `Fact`, `FactStatus`, `ResultContext`.
- `crates/pact-protocol/src/signed/response.rs`: `Received`, `ReplyPins::verify_result`, the shared sequence of checks.
- `crates/pact-protocol/src/decision.rs`: `ResponseSigner`, `SignedResponse`, `PreparedApproval::sign_response`.
- `crates/pact-protocol/src/comparison.rs`: `ComparisonCode`, `ComparisonStep`.
- `crates/pact-ffi/src/result.rs`: the FFI records of the result.
- `crates/pact-ffi/src/pairing.rs`: the FFI record of a comparison code.
