<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact documentation

Start with the [build comparison](IMPLEMENTATION-STATUS.md#choose-the-build). The main Release apps work locally. The main trial and Stage B use separate test paths. Production exchange is closed. Use test data only.

## Use Pact

| Task | Guide |
| --- | --- |
| Try the app on one phone | [Guide, exercises and payment preview](USER-GUIDE.md#try-pact-without-a-contact) |
| Prepare local storage or share a build report | [Local journal and diagnostics](USER-GUIDE.md#local-journal-and-diagnostics) |
| Connect test phones | [In-person pairing](USER-GUIDE.md#pair-two-phones-in-person) or [remote contact checks](USER-GUIDE.md#add-a-contact-remotely) |
| Send a test request and interpret the result | [Decisions](USER-GUIDE.md#send-a-question-and-check-the-answer), [transfer](USER-GUIDE.md#transfer-a-request-or-reply), [file types](USER-GUIDE.md#identify-a-trial-file) and [troubleshooting](USER-GUIDE.md#if-something-goes-wrong) |
| Plan for a lost phone | [Prepare for loss](USER-GUIDE.md#prepare-for-loss) and [manage several phones](USER-GUIDE.md#manage-more-than-one-phone) |

## Build and check

| Area | Where to start | Related reference |
| --- | --- | --- |
| Rust | [Crates and dependencies](../crates/README.md) | [Bindings and packaging](../tools/packaging/README.md) |
| iOS | [Build, test and choose the framework](../apps/ios/README.md) | [Stage B app](../apps/ios/Exchange/README.md) |
| Android | [Build variants and tests](../apps/android/README.md) | [Platform adapters](../apps/android/core/platform/README.md) |
| Shared behavior | [Native stack](PLATFORM-STACK.md) and [interface rules](DESIGN.md) | [Motion measurements](PERFORMANCE.md) and [user test protocol](research/2026-12-16-user-test-protocol.md) |
| Languages | [Rules and steps to add a language](DESIGN.md#61-languages-and-formats) | [List of the languages](../tools/languages.json) and [catalog merge tool](../tools/README.md#other-tools) |
| Validation | [Project rules](INVARIANTS.md), [tools](../tools/README.md) and [static checks](STATIC-ANALYSIS.md) | [Host compatibility tests](../tools/compatibility/README.md) and [physical test plan](DEVICE-TEST-PLAN.md) |

## Understand the design

- [Architecture](ARCHITECTURE.md) defines the intended system. The [decision register](ARCHITECTURE.md#20-architecture-decision-register) links to individual records. [Decisions for the protocol freeze](adr/0049-protocol-freeze.md) gives the accepted answers and the open work. Two records have number 47. Cite the file for [Android QR decoders](adr/0047-android-qr-decoders.md) or [trust and recovery](adr/0052-trust-and-offline-recovery.md).
- The [protocol index](../protocol/README.md) links to the candidate schemas, profiles, vectors and threat analysis. See the [cryptographic specification](CRYPTOGRAPHY.md), [capsule format](CAPSULE-FORMAT.md) and [recipient key lifecycle](RECIPIENT-KEY-LIFECYCLE.md).
- [Vault and archive](VAULT-AND-ARCHIVE.md) describes local storage and archive candidates. The [local journal](adr/0048-release-journal.md), [trial journal](adr/0039-persistent-requests.md) and [trial archive](adr/0043-trial-data-recovery.md) have separate formats and purposes.

## Assess a change

Use the [roadmap](ROADMAP.md) for the sequence of work and [implementation status](IMPLEMENTATION-STATUS.md) for the current build paths. Use [release readiness](RELEASE-READINESS.md) for open conditions and the [unpublished privacy draft](PRIVACY-POLICY.md) for data flows and store review.

## Read the research notes

Most notes record one study and its conditions. Later code changes do not change the recorded results. The user test protocol is a plan that can change. Repeat the relevant cases on the revision under review. Keep simulator results separate from physical device evidence.

| Date | Note |
| --- | --- |
| 30 November 2026 | [Standards, platform interfaces, libraries and prior art](research/2026-11-30-technology-review.md) |
| 1 December 2026 | [Profiles after the lattice result](research/2026-12-01-lattice-cryptanalysis.md) |
| 2 December 2026 | [Interface design of minimalist applications](research/2026-12-02-minimalist-app-design-review.md) |
| 3 December 2026 | [Open design items](research/2026-12-03-design-open-items.md) |
| 4 December 2026 | [Comparison of the signature backends](research/2026-12-04-signature-backend-spike.md) |
| 8 December 2026 | [Audit of the agent instructions](research/2026-12-08-agent-text-audit.md) and its [preregistration](research/2026-12-08-agent-text-audit-preregistration.md) |
| 16 December 2026 | [Protocol of the user test](research/2026-12-16-user-test-protocol.md). No session is recorded |
| 21 December 2026 | [Checks on simulators and emulators](research/2026-12-21-simulator-checks.md) |
