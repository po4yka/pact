# Pact

Pact helps people verify trusted contacts and confirm specific intents. The verification does not depend on a phone number, a voice, a video call, or a messenger account.

> **Status: foundation stage.** Both native applications use the Rust core for an encrypted SQLite vault. The local vault supports device-bound key storage and DEK rotation. Debug and trial builds add [persistent contact checks, payment claims and revocation](docs/adr/0039-persistent-requests.md), [family actions and device proposals](protocol/schemas/approval-request.md#action-approval) and [optional request alerts](docs/adr/0044-request-alerts.md). They also support [offline files, system sharing and Bluetooth LE](docs/adr/0042-offline-carriers.md), [verified links between devices](docs/adr/0041-verified-device-links.md) and [encrypted data recovery](docs/adr/0043-trial-data-recovery.md). The [device workflows](docs/adr/0045-device-continuity.md) add deferred checks and claims, introductions, revocation forwarding, receive key changes and guided replacement. Release builds support [local payment previews](docs/adr/0040-release-payment-preview.md). The contact and intent protocols are still candidates. Use test data only.

## What Pact does

Pact creates verifiable trust links between people. After two devices are paired in person, a user can ask a specific contact a question and receive a signed answer to exactly that question.

Example: a caller claims to be Boris and asks Anna to transfer money. Anna opens Boris's card, which she verified earlier in Pact. She creates a request: "Do you ask me to transfer 500 GEL to this account with this purpose?" Boris sees the full terms on his own device and approves or declines them. Anna receives a result that is bound to her request, to her device, and to a limited validity period.

This answer is more useful than a shared family password or a shared TOTP code. Each device has its own keys, the answer names the exact action, and the answer is bound to a fresh request.

## What a result means

A successful verification means this:

> "The device whose keys you earlier linked to Boris approved this request. Both signatures are verified. The response refers to your current request and agrees with the available key revocation data."

It does not mean that the person on the phone line is Boris, that Boris acts voluntarily, or that the payment is reasonable. Pact does not claim that fraud is impossible, and it does not claim absolute or "unbreakable" security. Pact also does not replace the simple rule: hang up and call back on a known number.

## How it works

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
- **Local devices only.** Pact is two mobile applications and no server, in this version and in later versions. Capsules go through channels that Pact does not operate: QR codes, Bluetooth LE, files, or a third-party messenger. A carrier sees ciphertext only and cannot change a trusted key bundle. Pact can use a free service of the Apple or Google platform, for example for notifications, but no function depends on it. Between two iOS devices, the users can turn on a push through CloudKit. In each other case, a third-party app that carries a capsule shows its own notification.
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
| Recovery | New device keys, and a separate confirmation that links them to the earlier contact |
| First version | Small requests and responses; no built-in messenger and no custom ratchet |

The first version does not include messaging with forward secrecy, remote pairing through a short code, group quorum and guardian recovery, an SDK for third-party applications, attachments, or automation of payments. The specification describes their direction only.

## Documentation

| Document | Content |
| --- | --- |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Product scope, threat model, components, trust model, pairing, the intent approval protocol, state and storage, recovery, the iOS and Android implementations, the FFI boundary, release conditions, and the roadmap |
| [docs/CRYPTOGRAPHY.md](docs/CRYPTOGRAPHY.md) | Cryptographic profiles, keys and their lifecycle, deterministic encoding, signed objects, capsule and vault encryption, forward secrecy limits, library selection, and test vectors |
| [docs/PLATFORM-STACK.md](docs/PLATFORM-STACK.md) | Frameworks, libraries, tools, and versions of the iOS and Android applications: build, UI and design, navigation, dependency injection, tests, module structure, and the excluded technologies |
| [docs/STATIC-ANALYSIS.md](docs/STATIC-ANALYSIS.md) | Formatters, linters, static analyzers, supply-chain checks, local hooks, and CI gates of the Rust core and the two applications |
| [docs/PERFORMANCE.md](docs/PERFORMANCE.md) | Motion acceptance checks and optional frame timing measurements on a device |
| [docs/DESIGN.md](docs/DESIGN.md) | Interface design of the two applications: principles, color, typography, status presentation, components, screen patterns, writing rules, accessibility, and the excluded patterns |
| [docs/research/2026-11-30-technology-review.md](docs/research/2026-11-30-technology-review.md) | Review of the standards, platform interfaces, libraries, carriers, and prior art against primary sources, with proposed changes to the specification |
| [docs/research/2026-12-02-minimalist-app-design-review.md](docs/research/2026-12-02-minimalist-app-design-review.md) | Review of the interface patterns of minimalist and focus applications, and their relevance to Pact |
| [docs/INVARIANTS.md](docs/INVARIANTS.md) | The invariants, the rules for claims, the conventions, and the rules that the checks cannot decide |
| [AGENTS.md](AGENTS.md) | The root instructions for coding agents: what Pact is and the command that runs the checks |
| [.claude/settings.json](.claude/settings.json) | Shared Claude Code settings: the hooks that protect the test vectors and profiles and log each subagent |

## Repository layout

```text
crates/      Rust core: types, codec, crypto, protocol, policy, trust, vault, transport, ffi, test vectors
apps/
  ios/       Native SwiftUI client: one Xcode project and local Swift packages
  android/   Native Kotlin and Jetpack Compose client: one Gradle build with convention plugins
protocol/    Schemas, profiles, test vectors, threat model (empty until the protocol is frozen)
tools/       Packaging and compatibility tools
docs/        Specification
```

Each directory exists. [crates/README.md](crates/README.md) gives the content of each crate and the dependency direction. The commands to build, test, and lint each part are in [docs/INVARIANTS.md](docs/INVARIANTS.md#checks).

## Roadmap

| Stage | Result |
| --- | --- |
| A. Freeze the protocol | Message schemas, the signed object, bundle hashes, key confirmation, frozen profiles, test vectors, and an initial independent review |
| B. One vertical scenario | On two real devices: pairing in person → request → native screen → hardware authorization → both signatures → response verification |
| C. Limited first version | Bluetooth LE channel, capsule as a file, a QR image, and text, encrypted state, revocation, multiple devices, data export |
| D. Public release readiness | Independent audit, platform checks, fault injection, supply chain and update process review |

The decisions that must be final before production are in [ARCHITECTURE.md §19](docs/ARCHITECTURE.md#19-decisions-to-finalize-before-production).

## Security

The cryptographic primitives follow published standards. The composition is an application protocol design that is not yet analyzed or audited. Until Stage A is complete, experimental implementations must not exchange production approvals or promise long-term compatibility.

A private channel for vulnerability reports is not defined yet.

## License

The content of this repository is licensed under the [Mozilla Public License 2.0](LICENSE). This includes the specification in `docs/`, this README, Pact's own Rust code, and the native clients. Each source file carries the line `SPDX-License-Identifier: MPL-2.0`. Third-party dependencies keep their own licenses.
