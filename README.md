# Pact

Pact helps people verify trusted contacts and confirm specific intents. The verification does not depend on a phone number, a voice, a video call, or a messenger account.

> **Use test data only.** Release builds provide a local encrypted vault, a [local journal](docs/USER-GUIDE.md#local-journal-and-diagnostics), practice exercises and a payment preview. Production exchange is closed. The main apps can exchange signed test requests in Android debug builds and iOS Debug builds with the trial framework.

[Documentation index](docs/README.md) · [User guide](docs/USER-GUIDE.md) · [Features by build](docs/IMPLEMENTATION-STATUS.md) · [Roadmap](docs/ROADMAP.md) · [Release readiness](docs/RELEASE-READINESS.md) · [Remote contact checks](docs/adr/0046-remote-contacts.md)

## Start here

| Goal | First step |
| --- | --- |
| Try Pact on one phone | Open **Settings** → **How Pact works**. [Compare sample codes or read a sample reply](docs/USER-GUIDE.md#try-pact-without-a-contact). |
| Test an exchange | Install matching trial builds on two phones. [Pair in person](docs/USER-GUIDE.md#pair-two-phones-in-person) and send a contact check in each direction. |
| Build or change Pact | Follow the [iOS](apps/ios/README.md) or [Android](apps/android/README.md) instructions. Run `python3 tools/check.py` from the repository root. See the [check options](tools/README.md). |
| Evaluate release readiness | Check the [build matrix](docs/IMPLEMENTATION-STATUS.md), the [device plan](docs/DEVICE-TEST-PLAN.md) and the [open conditions](docs/RELEASE-READINESS.md). |

## What Pact does

In the trial, Pact records which devices you have verified. After two devices are paired in person, a user can ask a specific contact a question and receive a signed answer to exactly that question.

Example: a caller claims to be Boris and asks Anna to transfer money. Anna opens Boris's card, which she verified earlier in Pact. She creates a request: "Do you ask me to transfer 500 GEL to this account with this purpose?" Boris sees the full terms on his own device and approves or declines them. Anna receives a result that is bound to her request, to her device, and to a limited validity period.

This answer is more useful than a shared family password or a shared TOTP code. Each device has its own keys, the answer names the exact action, and the answer is bound to a fresh request.

## What a result means

A successful verification means this:

> "The device whose keys you earlier linked to Boris approved this request. Both signatures are verified. The response refers to your current request and agrees with the available key revocation data."

It does not mean that the person on the phone line is Boris, that Boris acts voluntarily, or that the payment is reasonable. Pact does not claim that fraud is impossible, and it does not claim absolute or "unbreakable" security. Pact also does not replace the simple rule: hang up and call back on a known number.

## How it works

This example uses the [trial exchange](docs/adr/0039-persistent-requests.md) after in-person pairing. The two phones can use different platforms.

```mermaid
sequenceDiagram
    participant A as Anna's device
    participant R as Carrier (untrusted)
    participant B as Boris's device
    Note over A,B: Earlier: pairing in person binds the two key bundles
    A->>A: Build typed intent, challenge, deadline. Sign. Commit as pending.
    A->>R: Encrypted capsule
    R->>B: Encrypted capsule
    B->>B: Verify. Show exact terms. User decides. Sign. Commit.
    B->>R: Encrypted response capsule
    R->>A: Encrypted response capsule
    A->>A: Verify signatures, challenge, request hash, deadline, revocation. Commit result.
```

- **Individual device keys.** No shared family secret exists. One lost phone is revoked without a change of the keys of other members.
- **Typed intents.** The user confirms a structured action with exact terms, not free text from a remote party.
- **Two mandatory signatures.** Each approval carries an ECDSA P-256 signature and an ML-DSA-87 signature. The verifier requires both.
- **End-to-end encrypted capsules.** The candidate profile is HPKE Base with X-Wing (ML-KEM-768 + X25519), HKDF-SHA-256, and AES-256-GCM.
- **No Pact server.** Use animated QR codes to pair. Transfer an encrypted request or reply by animated QR, text, file or foreground Bluetooth LE. A carrier can see metadata. A signed self-revocation is public.
- **Optional alerts.** Either app can show a local alert for a new verified request. Two iPhones with the optional CloudKit build can also use a remote alert. The sender must deliver the request separately.
- **Commit before release.** A result is durably stored before the UI shows it or the transport sends it.

## Core decisions

| Area | Decision |
| --- | --- |
| Platforms | iOS 27+ and Android 17 / API 37+ |
| Infrastructure | No relay, account service, or push service of its own; only optional free services of the Apple and Google platforms |
| Shared core | Rust: protocol state, verification, policies, serialization, cryptographic providers |
| iOS client | Native SwiftUI, CryptoKit, Secure Enclave, Keychain, LocalAuthentication |
| Android client | Native Kotlin and Jetpack Compose, Android Keystore / KeyMint, BiometricPrompt |
| Local storage | A separate random key, AEAD records, system access protection, explicit session lock |
| Offline operation | Verification and transfer of capsules between devices that were paired earlier |
| Recovery | Restore history under a new identity, check the separate self-revocation and pair again in person |
| First version | Small requests and responses; no built-in messenger and no custom ratchet |

The first version does not include messaging with forward secrecy, remote pairing through a short code, group quorum and guardian recovery, an SDK for third-party applications, attachments, or automation of payments. The specification describes their direction only.

## Documentation

| Document | Content |
| --- | --- |
| [User guide](docs/USER-GUIDE.md) | Pair, ask, answer, manage devices and recover after loss |
| [Implementation status](docs/IMPLEMENTATION-STATUS.md) | What Rust and each native app support in trial and release builds |
| [Roadmap](docs/ROADMAP.md) | Merged work, proposed changes and their dependencies |
| [Device test plan](docs/DEVICE-TEST-PLAN.md) | Physical checks, expected results and evidence for each build |
| [Release readiness](docs/RELEASE-READINESS.md) | Current controls and open release conditions |
| [Protocol index](protocol/README.md) | Candidate schemas, profiles and test material |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Product scope, threat model, components, trust model, pairing, the intent approval protocol, state and storage, recovery, the iOS and Android implementations, the FFI boundary, release conditions, and the roadmap |
| [docs/CRYPTOGRAPHY.md](docs/CRYPTOGRAPHY.md) | Cryptographic profiles, keys and their lifecycle, deterministic encoding, signed objects, capsule and vault encryption, forward secrecy limits, library selection, and test vectors |
| [docs/PLATFORM-STACK.md](docs/PLATFORM-STACK.md) | Frameworks, libraries, tools, and versions of the iOS and Android applications: build, UI and design, navigation, dependency injection, tests, module structure, and the excluded technologies |
| [docs/STATIC-ANALYSIS.md](docs/STATIC-ANALYSIS.md) | Formatters, linters, static analyzers, supply-chain checks, local hooks, and CI gates of the Rust core and the two applications |
| [docs/PERFORMANCE.md](docs/PERFORMANCE.md) | Motion acceptance checks and optional frame timing measurements on a device |
| [docs/DESIGN.md](docs/DESIGN.md) | Interface design of the two applications: principles, color, typography, status presentation, components, screen patterns, writing rules, accessibility, and the excluded patterns |
| [docs/research/2026-11-30-technology-review.md](docs/research/2026-11-30-technology-review.md) | Review of the standards, platform interfaces, libraries, carriers, and prior art against primary sources, with proposed changes to the specification |
| [docs/research/2026-12-02-minimalist-app-design-review.md](docs/research/2026-12-02-minimalist-app-design-review.md) | Review of the interface patterns of minimalist and focus applications, and their relevance to Pact |
| [docs/PRIVACY-POLICY.md](docs/PRIVACY-POLICY.md) | Draft of the privacy policy that the App Store and Google Play require, and the store privacy answers of the current release build |
| [docs/INVARIANTS.md](docs/INVARIANTS.md) | The invariants, the rules for claims, the conventions, and the rules that the checks cannot decide |
| [AGENTS.md](AGENTS.md) | The root instructions for coding agents: what Pact is and the command that runs the checks |
| [.claude/settings.json](.claude/settings.json) | Shared Claude Code settings: the hooks that protect the test vectors and profiles and log each subagent |

## Repository layout

```text
crates/      Rust core, optional trial exchange, FFI and shared test cases
apps/
  ios/       Native SwiftUI client: one Xcode project and local Swift packages
  android/   Native Kotlin and Jetpack Compose client: one Gradle build with convention plugins
protocol/    Candidate schemas and the locations for frozen profiles, vectors and threat analysis
tools/       Local checks, packaging, device probes and compatibility tools
docs/        Guides, specification, decisions, research and test plans
fuzz/        Fuzz targets and input corpus
.github/     CI workflows and repository automation
```

See the [iOS](apps/ios/README.md) and [Android](apps/android/README.md) build instructions. [crates/README.md](crates/README.md) gives the content of each crate and the dependency direction. The commands to build, test, and lint each part are in [docs/INVARIANTS.md](docs/INVARIANTS.md#checks).

## Roadmap

The [roadmap](docs/ROADMAP.md) covers the trial exchange, the local journal, recovery and the latest changes to both apps. The [production exchange](docs/RELEASE-READINESS.md) remains closed.

| Architecture stage | Current position |
| --- | --- |
| B. Device experiment | Run the [separate test apps](tools/compatibility/approval-exchange/README.md) on real phones before the freeze. Check the main trial separately. |
| A. Protocol freeze | The schemas and profiles are candidates. The registry, shared vectors, threat analysis and independent review remain open. |
| C. Limited first version | Trial features cover part of this scope. Production storage and exchange still need approval and integration. |
| D. Public release | Independent implementation audit, platform checks, fault injection, supply chain and update review remain open. |

The decisions that must be final before production are in [ARCHITECTURE.md §19](docs/ARCHITECTURE.md#19-decisions-to-finalize-before-production).

## Security

The cryptographic primitives follow published standards. The composition is an application protocol design that is not yet analyzed or audited. Until Stage A is complete, experimental implementations must not exchange production approvals or promise long-term compatibility.

A private channel for vulnerability reports is not defined yet.

## License

The content of this repository is licensed under the [Mozilla Public License 2.0](LICENSE). This includes the specification in `docs/`, this README, Pact's own Rust code, and the native clients. Each source file carries the line `SPDX-License-Identifier: MPL-2.0`. Third-party dependencies keep their own licenses.
