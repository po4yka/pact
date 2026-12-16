<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-037: Core models for the review and the result of an approval

- Status: Accepted for the parts in "Decision". The parts in "Open" wait for the project owner.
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

The core gets two models now. They need no open decision. They add no dependency and change no stored format.

### Review

`PreparedApproval::for_request` makes the review model from an `AddressedRequest`. Rust checked the two signatures, the route, the responder, and the policy of that request.

- The caller first looks up the local operation of the request. Thus a duplicate gets no second review ([§7.6](../ARCHITECTURE.md#76-approval-algorithm)).
- The function checks the deadline first. An expired request gets no review.
- The terms, the freshness profile, the deadline, and the permitted decisions come from the signed request. The UI does not format or group a value.
- The model states whether the pinned policy requires a trusted confirmation proof.
- A claim names a payer. The payer MUST be the member reference of the requester ([§15.5](../ARCHITECTURE.md#155-ui-model)). Rust rejects a different payer.
- The token gets three values from the checked request: the request hash as `immutable_payload_hash`, the version of the pinned policy, and the epoch of the responder device of the route. The pinned policy has the version of the request, because the bind check requires it.
- The caller gives the local facts that the request does not contain: the name and the member reference of the requester, the key data status, the number of prompts, the fact of an earlier approval, and the identifiers of the session.

`PreparedApproval::new` stays public for previews and tests. Only `for_request` binds a token to a request.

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

`pact-ffi` exports the records `ApprovalResult`, `ResultFact`, `FactSubject`, `FactStatus`, `ContactLink`, and `IntentKind`. `PreparedApproval` gets `trusted_confirmation_required`. The UI can build its review, confirmation, and result screens and their previews on these records.

No exported call returns a review or a result yet. Such a call needs the contact pins and the operation store. It shows a result only after its durable commit ([§9.2](../ARCHITECTURE.md#92-local-invariants), item 5). Thus `pact-ffi` has no conversion from `ResponseResult` now. The later call converts only a committed result.

## Open

These parts wait for a decision of the project owner. The table gives the target shape. It is not a decision. `inbox` and `accept_response` are new names. [§15.1](../ARCHITECTURE.md#151-high-level-api) does not list them.

| Flow | Target API | Blocking item |
| --- | --- | --- |
| Inbox | `inspect_capsule(bytes) -> IncomingResult`, `inbox() -> [InboxItem]` | Capsule backend, operation store, contact store |
| Review | `prepare_approval(item) -> PreparedApproval` | Contact store, record of the first approval |
| Decision | `approve(prepared_operation_id, decision) -> CommittedResult`. Rust calls the `PlatformKeyProvider` of [§15.2](../ARCHITECTURE.md#152-native-interfaces). Each signing callback gets a token whose `immutable_payload_hash` is the hash of the response `ToBeSigned`, and the exact `ToBeSigned` bytes | Operation store, capsule seal |
| Result | `accept_response(bytes) -> ApprovalResult` | Pending request store, capsule open |
| Authorization fact of [§16.5](../ARCHITECTURE.md#165-clear-results) | A fact of `ApprovalResult` | The policy field that states the authorization type ([§7.2](../ARCHITECTURE.md#72-request)) |
| Pairing | `PairingSession` with the comparison codes of [DESIGN.md §5.4](../DESIGN.md#54-pairing). Rust formats the codes | Pairing transcript and key confirmation |
| Send | `CapsuleRepresentation` (file, QR frames, text) of stored bytes | Capsule backend, representation header |

## Consequences

- The platform UI of the review, the confirmation step, and the result can use the FFI records now, with sample data in previews and tests.
- The name of the contact, its member reference, the key data status, and the first-approval fact are inputs until their records exist. The model does not guess them.
- `ReplyPins::verify` now checks the signatures before the deadline, as [§7.7](../ARCHITECTURE.md#77-response-acceptance-algorithm) orders. A response that fails both checks now gives the signature error.
- A response that fails the size or signature check does not read or consume the deadline. Thus unauthenticated input cannot make a pending request stale.
- The flows of the "Open" table stay in the Stage B crate until the owner decides.

## Code

- `crates/pact-protocol/src/review.rs`: `LocalReview`, `SessionBinding`, `PreparedApproval::for_request`.
- `crates/pact-protocol/src/outcome.rs`: `ResponseResult`, `ResultFact`, `Fact`, `FactStatus`, `ResultContext`.
- `crates/pact-protocol/src/signed/response.rs`: `Received`, `ReplyPins::verify_result`, the shared sequence of checks.
- `crates/pact-ffi/src/result.rs`: the FFI records of the result.
