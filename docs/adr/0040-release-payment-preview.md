<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-040: Local payment preview and production exchange policy

- Status: Local preview implemented. Production exchange remains closed.
- Date: 2026-12-19
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Local preview

The release API accepts a `PaymentDraft` and returns a formatted `PaymentClaim`. Both applications use the same [input rules](../../protocol/schemas/approval-request.md#payment-entry-in-the-trial-applications) as the candidate exchange. The shared parser in `pact-protocol` checks the currency, converts the decimal amount to minor units, and validates the account and both text fields. The [formatting rules](../DESIGN.md#61-languages-and-formats) also apply to the preview.

The preview does not read keys, write a journal, or produce a signed object. A preview has no operation identifier. No application can submit a preview as an approval. The application must clear the preview when the draft changes and must not log the input or output.

## Admission

The Rust function `release_approval_policy` reads the profile registry of the build. Both candidate states block production exchange, including a candidate implemented for local use. The result lists the blocking profiles. It also reports the maximum retention in days for full terms in committed history, from the policy in [ADR-039](0039-persistent-requests.md). This interval does not apply to a draft.

The policy has no input from the application, a file, or a peer. The release API exposes no candidate exchange operation. Enabling the trial feature in a test build cannot change the release policy. A new profile status requires an explicit decision in Rust. Before admission, the implementation must satisfy the [release conditions](../ARCHITECTURE.md#17-security-verification-and-release-conditions) and the [release boundary](0039-persistent-requests.md#release-boundary). The build checks continue to exclude the trial dependencies and symbols from release artifacts.
