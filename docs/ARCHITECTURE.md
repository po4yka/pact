<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: Architecture, Protocols, and Security Model

- **Document version:** 0.4
- **Date:** 1 December 2026 for the check of the external sources. Later decisions have their own dates.
- **Status:** detailed draft of the technical specification; the basis for implementation and independent analysis
- **Platforms:** iOS 26.0+ and Android 17 / API 37+
- **Shared core:** Rust
- **User interface:** SwiftUI on iOS; Kotlin and Jetpack Compose on Android

> **Purpose of Pact:** to help people verify trusted contacts and confirm specific intents. The verification does not depend on a phone number, a voice, a video call, or a messenger account.
>
> The cryptographic primitives follow published standards. The Pact composition in this document is an application protocol design. The candidate code has automated tests. Formal analysis, independent audit and device acceptance remain open. The document explicitly marks the decisions that must be final before the release of a compatible wire format.

This document describes the system: components, trust model, protocols, state, storage, platforms, and release conditions. The companion document [CRYPTOGRAPHY.md](CRYPTOGRAPHY.md) describes the algorithms, keys, encodings, and the objects that Pact signs and encrypts.

See [implementation status](IMPLEMENTATION-STATUS.md) for the build matrix, including the local journal, recovery and current mobile flows. The [roadmap](ROADMAP.md) separates the proposed engineering work from the [release conditions](RELEASE-READINESS.md). Use the [device test plan](DEVICE-TEST-PLAN.md) for the checks that need hardware.

## How to read this document

- A **platform or standard fact** has a link to a primary source.
- A **Pact decision** defines the proposed behavior of the application.
- A **release condition** is a check. Without it, Pact cannot claim the related property to the user.
- A **research direction** is not part of the guarantees of the first version.

The words **MUST**, **MUST NOT**, and **SHOULD** state requirements for the future Pact implementation. They do not mean that an implementation exists or that it passed a check.

The pseudocode, profile names, and data structures explain the design. They are not a finished cryptographic library and not the final binary specification. The [candidate registries](../protocol/schemas/README.md) have the field numbers and the message types, and the [vectors](../protocol/vectors/README.md) have the bytes. They stay candidates until the protocol freeze. The storage schema and its migration are not part of the wire protocol and do not block the freeze ([ADR-049](adr/0049-protocol-freeze.md#decisions)).

## Contents

1. [Product summary and decisions](#1-product-summary-and-decisions)
2. [Scope of the first version](#2-scope-of-the-first-version)
3. [Threat model](#3-threat-model)
4. [System architecture](#4-system-architecture)
5. [Identity and trust model](#5-identity-and-trust-model)
6. [Device pairing](#6-device-pairing)
7. [Intent approval protocol](#7-intent-approval-protocol)
8. [Capsules and transport](#8-capsules-and-transport)
9. [State, time, redelivery, and failures](#9-state-time-redelivery-and-failures)
10. [Local storage](#10-local-storage)
11. [Devices, revocation, and recovery](#11-devices-revocation-and-recovery)
12. [Family circles and joint approval](#12-family-circles-and-joint-approval)
13. [iOS: native implementation](#13-ios-native-implementation)
14. [Android 17: native implementation](#14-android-17-native-implementation)
15. [The Rust, Swift, and Kotlin boundary](#15-the-rust-swift-and-kotlin-boundary)
16. [Carriers, privacy, and user interface](#16-carriers-privacy-and-user-interface)
17. [Security verification and release conditions](#17-security-verification-and-release-conditions)
18. [Implementation sequence](#18-implementation-sequence)
19. [Decisions to finalize before production](#19-decisions-to-finalize-before-production)
20. [Architecture decision register](#20-architecture-decision-register)
21. [Glossary](#21-glossary)
22. [Primary sources and context](#22-primary-sources-and-context)

## 1. Product summary and decisions

Pact creates verifiable trust links between people. After two devices are paired, the application lets a user ask a specific contact a question and receive a signed answer to exactly that question.

Example: a caller claims to be Boris and asks Anna to transfer money. Anna opens Boris's card, which she verified earlier in Pact. She creates a request: "Do you ask me to transfer 500 GEL to this account with this purpose?" Boris sees the full terms and approves or declines them. Anna receives a result that is bound to the original request, to her device, and to a limited validity period.

This answer is more useful than a shared family password. It contains individual key ownership, the exact action, and a fresh request. But it does not prove that the person on the phone line is Boris, that Boris acts voluntarily, or that the payment is reasonable.

### 1.1. Core decisions

| Area | Decision |
| --- | --- |
| Name | **Pact** |
| User task | Verify a contact and confirm a specific intent |
| Primary trust model | Verified contacts and separate keys for each device |
| Shared implementation | Rust: protocol state, verification, policies, serialization, cryptographic providers |
| iOS | Native SwiftUI, CryptoKit, Secure Enclave, Keychain, LocalAuthentication |
| Android | Native Compose, Android Keystore / KeyMint, BiometricPrompt, available hardware mechanisms |
| Action signature | ECDSA P-256/SHA-256 **and** ML-DSA-87; verification of both is mandatory; analysis of the frozen profile before release ([§17.7](#177-external-review)) |
| Capsule encryption | Candidate: HPKE Base + X-Wing + HKDF-SHA-256 + AES-256-GCM |
| Local storage | SQLite with XChaCha20-Poly1305 records and an authenticated manifest; a separate random key that opens only with user presence; explicit session lock |
| Infrastructure | No backend of its own, in this version and in later versions; capsules go through channels that Pact does not operate; only optional free services of the Apple and Google platforms |
| Offline operation | Verification and transfer of capsules between devices that were paired earlier |
| Recovery | A new identity, a restore of the data archive, and a new pairing with each contact, in person or remote; no continuity of trust is claimed ([§11.5](#115-four-different-kinds-of-recovery)) |
| First version | Small requests and responses; no built-in messenger and no custom ratchet |
| Absolute guarantees | Not claimed; the information-theoretic mode is a separate research topic |

### 1.2. Relation to the original family TOTP idea

The original idea of a shared family code is useful as a habit: verify unusual requests one more time. But a shared secret lets each member impersonate the others, and a code does not describe the action that it confirms. A middleman can also relay a real code. Pact develops the idea toward individual keys, addressed requests, and explicit confirmation of terms. The original article is listed in the [context sources](#225-original-discussion-links). It is not the Pact protocol specification.

The first version of Pact does not use a shared TOTP as the basis of identity, recovery, or authorization of important actions.

The FBI recommends a family secret word against voice-clone fraud. A call back to a known number, or a delay until the next day, is the usual advice against impersonation, and it needs no application. Pact does not replace this advice. It adds value in two cases: the known channel to the contact is compromised or not available, and the exact terms of a request must be confirmed and recorded. The discussion of the original article names limits that stay: a lost or dead phone, and relatives who do not use such tools. [FBI IC3][s-fbi-psa], [discussion](https://news.ycombinator.com/item?id=50687538).

### 1.3. What a successful verification means

Correct wording of the result:

> "The device whose keys you earlier linked to Boris approved this request. Both signatures are verified. The response refers to your current request and agrees with the available key revocation data."

Wording that is not acceptable:

- "This is definitely Boris, and he is safe."
- "Fraud is impossible."
- "The transfer is safe."
- "A break-in is impossible."
- "All components are protected against all future quantum and mathematical attacks."

### 1.4. Autonomy: no backend of its own

Pact consists only of the applications on iOS and Android. This rule applies to the first version and to each later version. Pact operates no relay, no account service, no push service, and no directory. The reasons:

- **A server can be blocked.** Some networks permit only a list of approved domestic services during a shutdown, for example the shutdowns in Russia and Iran in 2026. A relay outside that list does not work at the moment when a user needs it. [Human Rights Watch][s-hrw-shutdowns], [Filterwatch][s-filterwatch-iran].
- **A server can be seized or compelled.** It also collects the metadata of all users in one place.
- **The protocol does not need a server for trust.** The keys are pinned in person, and each capsule is signed and encrypted end to end.

**Platform services.** Pact MAY use a service that the Apple or Google platform gives, for example a notification service, only when all these conditions are true:

- The service is free. It needs no paid plan and no billing account in addition to the developer accounts that store distribution needs.
- Pact operates no server for the service. A service that needs a server of the developer to send a message does not satisfy this condition.
- The service is optional. No protocol step and no function depends on it, because a platform service can also be blocked or can stop.
- The service is untrusted for content and identity, the same as a carrier ([§8.2](#82-carriers)). It gets no capsule content and no request details ([§16.3](#163-notifications-widgets-and-shortcuts)).

The consequences are explicit. Remote delivery uses channels that Pact does not operate ([§8.2](#82-carriers)). A remote push exists only between two iOS devices whose users turn on CloudKit notifications ([§16.3](#163-notifications-widgets-and-shortcuts)). In each other case, a response can take hours ([§9.3](#93-time-and-freshness)). A revocation moves more slowly ([§11.4](#114-limit-of-offline-revocation)). A carrier can see that two people exchange Pact data ([§16.2](#162-metadata)).

## 2. Scope of the first version

### 2.1. Primary scenarios

These are the goals for the first version. In the main trial, users can pair in person by animated QR. For requests and replies they can use animated QR, text, files or Bluetooth LE.

1. Create a local profile and device keys.
2. Add a trusted contact in person, or remotely with [fewer permitted requests](adr/0053-new-request-types.md#remote-contacts). The remote path needs its [own specification](adr/0053-new-request-types.md#remote-pairing-in-version-1) before the protocol freeze.
3. Request a contact check from a known contact.
4. Confirm a specific claim or intent.
5. Decline a request, cancel a pending request, and handle expiry.
6. Transfer an encrypted capsule through the local channel, a file, a QR image, or text in a third-party app.
7. Add a second device with an explicit change of the trusted set.
8. Revoke a lost device.
9. Export user data and restore it on a new device.
10. Show a clear history of approvals and trust status.

For the first version, it is reasonable to limit the intent types to these: contact check, confirmation of a payment request, approval of a family action that was described in advance, and admission or revocation of a device. On 26 December 2026 the owner added three types: a call check, a confirmation of new details and an opinion about a payment ([ADR-053](adr/0053-new-request-types.md#proposed-types)). Each type has its own schema and action text.

### 2.2. Functions that need a separate specification

- Full messaging with forward secrecy and post-compromise security.
- Group governance with quorum and guardian recovery.
- Information-theoretic one-time materials.
- Approval of actions of third-party applications through an SDK.
- Attachments, voice, video, and large files.
- Automation of payments or other external actions.
- A voice code mode for networks where only calls and SMS work: a feature for version 2, with its own specification and analysis ([CRYPTOGRAPHY.md §13](CRYPTOGRAPHY.md#13-research-voice-code-mode)).
- A duress signal: not in the first version; version 2 gets a research section and a threat analysis.

This document describes the direction of these functions so that the architecture takes them into account. Their presence in the document does not make them a commitment of the first version.

### 2.3. Automation limit

Pact issues a verifiable approval result. It MUST NOT automatically execute a bank transfer, change payment details, or authorize an action of a different application.

If an integration appears later, the recipient of the result MUST verify the audience, the scope, the exact action parameters, the validity period, and single use. An identity confirmation does not become a payment authorization.

## 3. Threat model

### 3.1. Assets

| Asset | Why it is important |
| --- | --- |
| Private signing keys | They issue approvals and trust-governance events |
| Private decryption keys | They open capsules that are addressed to the device |
| Trust map | It links keys to people, devices, and permissions |
| Request state | It prevents reuse of an old approval |
| Revocation and version state | It prevents acceptance of a known outdated key |
| User intent | It defines what the person agreed to confirm |
| History and contacts | They contain private data about relations and actions |
| Backups | They can disclose history or bring back a dangerously old state |
| Build and updates | They define which code gets access to keys and to the screen |

### 3.2. Adversaries and protection limits

| Adversary / situation | Designed protection | Remaining limit |
| --- | --- | --- |
| Network interception | End-to-end encryption and signatures | Some metadata is visible; delivery can be blocked |
| Hostile or substituted carrier | Verified keys, signed events, no silent replacement, encrypted content | The carrier sees who exchanges Pact data, and it can delay, block, or hide messages and revocations |
| Network shutdown, or a list of permitted services | No server of its own to block; local channels between devices; each carrier that still works | When no carrier works, only devices that are near each other can exchange data |
| Removal of the application from a store | No protection in the protocol | The first version uses only the App Store and Google Play ([§16.8](#168-distribution-of-the-application)) |
| Traffic recording for future analysis | A PQ component in the key agreement | The strength of the algorithm and of the implementation stays an assumption |
| Replay of an old response | Random challenge, local pending record, atomic completion, the vault rollback anchor | A rollback of local state together with the platform key store needs additional measures |
| Theft of a locked phone | System protection, hardware keys, ACLs, closed vault | Dependence on the device, the passcode, and platform vulnerabilities |
| Control of the unlocked application | Typed operations, key authorization, parser isolation | A compromised process can see plaintext and try to use permitted keys |
| Compromise of the OS or hardware | Risk reduction through hardware boundaries and integrity signals | An application has no full protection from its own compromised base |
| Malicious trusted contact | Individual keys and limited permissions | A trusted person can lie and sign harmful requests |
| A middleman relays a real request | Binding to specific parties and to the meaning of the action | Cryptography alone cannot exclude a social relay |
| Coercion | Explicit UX, the option to decline, separate organizational measures | A signature does not prove free will; the first version has no duress signal ([§2.2](#22-functions-that-need-a-separate-specification)) |
| Habituation of the approver | Typed intent, full terms on the screen, no approval by a timer, few confirmation steps | A person who approves often reads the terms with less attention |
| Phishing with a QR code that links a device | The admission screen names the device and the consequences; a scan alone admits no device | A user who confirms the admission gives the attacker a permitted device |
| Deception of a guardian | A quorum of independent guardians | Each guardian can be deceived in the same way as a different contact |
| Malicious backup | AEAD, new device identity, a check that the state is current | Encryption alone does not make an old correct state new |
| Developer or dependency error | Rust, limited `unsafe`, protocol tests, audit, build control | Memory safety is not logic or cryptography correctness |

### 3.3. Assumptions

For the normal mode, Pact assumes that:

- a correct system CSPRNG generated the secrets;
- the selected primitives keep their claimed computational properties;
- the user verified the initial mapping between the person and the keys;
- the application code and the required hardware boundary enforce the claimed policy;
- the critical screen shows the correct intent;
- deletion of secrets and locking decrease the access window, but they do not erase copies that an attacker already made.

The phrase "post-quantum encryption is used" cannot replace any of these items.

## 4. System architecture

### 4.1. Components

```mermaid
flowchart TD
    UI["Native UI"]
    CORE["Rust: protocol and policies"]
    NATIVE["Native security adapters"]
    HW["Secure Enclave / Keystore"]
    VAULT["Encrypted state"]
    PARSER["Isolated parser"]
    TRANSPORT["Capsule transport"]
    CARRIER["Untrusted carriers"]
    UI --> CORE
    CORE --> NATIVE
    NATIVE --> HW
    CORE --> VAULT
    TRANSPORT --> PARSER
    PARSER --> CORE
    CORE --> TRANSPORT
    TRANSPORT <--> CARRIER
```

The diagram shows roles. It does not mean that each component must be a separate process. Platform mechanisms create the real parser isolation. A split of Rust into crates does not create a security boundary by itself.

### 4.2. What Rust owns

Rust is the single source of decisions about protocol transitions:

- message schemas and deterministic serialization;
- identifiers, key binding, and signature purposes;
- verification of signatures and of request semantics;
- management of the pending, completed, revoked, and uncertain states;
- selection of the permitted cryptographic profile;
- checks of freshness, idempotency, and policy version;
- recovery and quorum logic;
- encryption of portable data;
- private state models and preparation of safe display models;
- portable cryptographic operations that do not need a system key.

Swift and Kotlin do not contain parallel, slightly different implementations of the trust policy.

### 4.3. What the native platform owns

| Capability | Reason for a native implementation |
| --- | --- |
| Creation of non-exportable keys | Hardware and system API |
| Signature / decapsulation with a hardware key | The key material MUST NOT be exported for Rust |
| Biometric prompt and passcode | System user authorization |
| Protected Confirmation | Trusted UI of supported Android devices |
| Keychain / Keystore | Access restrictions, device binding |
| Lock, lifecycle, protected data | Platform semantics of availability |
| Background execution | System restrictions of iOS and Android |
| Bluetooth LE, share sheet, file type association | System interfaces of the carriers |
| Camera, QR, system file picker | Permissions and native interaction |
| Screen protection and app-switcher preview | Capabilities of the specific OS |
| App Attest / key attestation | Platform services and verifiable evidence |

**Boundary:** an opaque handle represents a private hardware key. But the KEM result, the key of the open vault, plaintext, and other derived secrets can be in application memory and can cross the FFI. "The key is not exportable" does not mean "no secret leaves the hardware module".

### 4.4. Proposed Rust modules

This table states the design. See the [crate inventory](../crates/README.md) for the current split. The optional `pact-trial` crate owns the candidate exchange and the persistent trial journal. Production builds exclude it.

| Module | Responsibility |
| --- | --- |
| `pact-types` | Identifiers, bounded types, validated models |
| `pact-codec` | Schemas, deterministic CBOR, limits |
| `pact-crypto` | Provider interfaces and verified compositions |
| `pact-protocol` | States of pairing, requests, responses, and events |
| `pact-policy` | Permissions, key requirements, freshness requirements |
| `pact-trust` | Contacts, device sets, versions, revocations |
| `pact-vault` | AEAD records, transactions, journal, export |
| `pact-transport` | Capsules, outbox, inbox, redelivery |
| `pact-ffi` | Narrow application interface and callbacks |
| `pact-test-vectors` | Shared positive and negative vectors |

The domain model MUST NOT use arbitrary strings in place of identifiers. `RequestId`, `DeviceId`, `KeyBundleHash`, and `OperationId` are different types.

### 4.5. Native projects and build

Recommended repository structure:

```text
crates/
  pact-types/
  pact-codec/
  pact-crypto/
  pact-protocol/
  pact-policy/
  pact-trust/
  pact-vault/
  pact-transport/
  pact-ffi/
  pact-trial/
  pact-test-vectors/
apps/
  ios/
  android/
protocol/
  schemas/
  profiles/
  vectors/
  threat-model/
  models/
tools/
  packaging/
  compatibility/
docs/
  adr/
  research/
fuzz/
```

iOS receives the Rust library and the generated bindings in a verifiable XCFramework / Swift Package. Android receives the native libraries for the necessary ABIs and the Kotlin bindings in an AAR. Simulator builds and hardware builds are separate. Debug keys and test cryptographic profiles are not included in production.

[PLATFORM-STACK.md](PLATFORM-STACK.md) selects the frameworks, libraries, tools, and versions of the two applications: the build systems, the UI frameworks, navigation, dependency injection, tests, and the module structure. [STATIC-ANALYSIS.md](STATIC-ANALYSIS.md) selects the formatters, linters, static analyzers, supply-chain checks, and CI gates of the Rust core and the two applications. [DESIGN.md](DESIGN.md) defines the interface design of the two applications: the principles, the status presentation, the components, the screen patterns, and the writing rules.

## 5. Identity and trust model

### 5.1. Person, device, and key are different entities

**Person** is a local record about a known person. Pact does not give it a legal or state identity.

**Device** is a specific installation on a specific device with its own key set and admission history.

**Key bundle** is an immutable set of public keys, purposes, and parameters that are registered together.

**Relationship** is a verified link between two parties. It contains the trust history and the restrictions.

**Trust policy** is the set of rules that defines which devices and which proofs are sufficient for a specific action.

A phone number, an email address, an avatar, and a name are hints. They do not replace the binding of trusted keys. The user selects the name locally. A remote party cannot silently rename itself to a different known contact.

### 5.2. Minimal entities

| Entity | Primary fields |
| --- | --- |
| `PersonRecord` | Local ID, name, source of acquaintance, list of relationships |
| `DeviceRecord` | Device ID, epoch, bundle hash, admissions, known restrictions |
| `RelationshipRecord` | Relationship ID, parties, trust state, current policy version |
| `TrustEvent` | Event type, previous hash, version, new permissions, signatures |
| `ApprovalRequest` | Author, addressee, challenge, intent, deadline, policy binding |
| `ApprovalResponse` | Request hash, decision, responding device, proofs |
| `OperationRecord` | Local state, generation, deadline, commit result |
| `CapabilityRecord` | Operation, provider, confirmed properties, source of proof |

### 5.3. No shared family private key

Each member and each device has its own keys. A family circle is a list of relationships and policies. It is not one secret that all members know.

This lets Pact revoke one phone and tell the mother's approval from the brother's approval. An ordinary device loss does not make it necessary to change the keys of all members. If a specific relationship or a shared policy is compromised, a wider trust update can be necessary.

### 5.4. Public key bundle

A device publishes its public keys as an immutable **key bundle**. The bundle contains two composite signing bundles (device management and approval), one encryption key, an optional trusted confirmation key, the supported protocol profiles, and the authorization policy version. The structure and the hash definitions are in [CRYPTOGRAPHY.md §6](CRYPTOGRAPHY.md#6-key-bundle).

Rules that the trust model depends on:

- Device management keys and approval keys SHOULD be separate. A key that is permitted to sign transport data does not get the right to change trusted guardians.
- The two parts of a composite signing bundle are pinned together. A P-256 key of one device and an ML-DSA key of a different device are not a verified combination.
- The verifier calculates each bundle hash itself.

### 5.5. Trust states

| State | Meaning |
| --- | --- |
| `Unverified` | The contact is received, but its binding to a person is not verified |
| `Verified` | The selected pairing procedure is complete |
| `ChangePending` | New keys or permissions are proposed |
| `Stale` | It is not confirmed that the available state is current |
| `Suspended` | The local policy temporarily prohibits use |
| `Revoked` | A valid revocation event is known |
| `RecoveryPending` | New keys are in verification after loss of access |

An unknown contact and a revoked contact are different cases. A missing network also does not mean that a signature is incorrect. It can mean that fresh data is not available.

## 6. Device pairing

### 6.1. Primary path: verification in person

1. Anna opens "Add contact" and selects pairing in person.
2. Her device creates a random pairing ID, a nonce, and a commitment to her full current bundle.
3. The screen shows a QR code with the version, the pairing ID, and the full commitment.
4. Boris scans the QR code directly from Anna's device.
5. The full bundle arrives through the local channel or a series of QR codes.
6. Boris's device verifies the commitment, the schema, and the profile.
7. The devices do the same verification in the opposite direction.
8. Each user confirms who they add and with which permissions. The name of the other phone must be the name of the person in front of the user ([check of the name](../protocol/schemas/pairing.md#check-of-the-name)).
9. Signed confirmations bind the two bundles, the two nonces, the roles, and the selected policy. They carry the proofs of possession for the signing keys.
10. The application stores the trusted link before it shows successful completion.

The QR code with the commitment does not need to be secret. Its value is the verified channel: the user gets it directly from the correct person. A photo of a QR code that an unverified person forwarded does not give this guarantee.

### 6.2. Transcript binding

The [pairing registry](../protocol/schemas/pairing.md) has the exact form, which also contains the member references and the device names. Data of the pairing confirmation:

```text
PairingConfirmation {
    pairing_id
    initiator_nonce
    responder_nonce
    initiator_bundle_hash
    responder_bundle_hash
    relationship_id
    route_to_initiator: Bytes32
    route_to_responder: Bytes32
    agreed_protocol_profiles
    initial_trust_policy_hash
    role
}
```

Each party checks both directional routing references against its pairing exchange and signs the full object with its management bundle. A swapped or substituted reference MUST fail transcript verification. The role context prevents the use of a reflected own message as the response of the other party.

A signature of the management bundle does not prove possession of the approval keys or of the encryption key. Each key purpose has its own proof, and Pact reports possession of a key only after that proof is verified. The approval bundle signs a separate possession statement. The list of proofs is in [CRYPTOGRAPHY.md §4.5](CRYPTOGRAPHY.md#45-proof-of-possession-by-key-purpose).

A check of access to the encryption key needs a separate **key confirmation**. Each party generates a fresh random secret challenge. It sends the challenge only inside an HPKE capsule to the already pinned key of the other party. The challenge is not published earlier in the QR code or in an open routing payload.

The recipient returns a signed and encrypted acknowledgment. The acknowledgment contains the pairing ID, the hash of the full transcript, the two bundle hashes, the role of the recipient, and the received challenge. The other party compares it with the locally pending value. Pact can claim a check of access to the two encryption keys only after two matching confirmations.

Receipt of an HPKE Base ciphertext proves nothing about ownership of the private key of the sender: any party can encrypt to a public key. The final design of the key-confirmation handshake and its transcript are a release condition. The pairing transcript and the key confirmation MUST be modeled in Tamarin before the protocol freeze ([§17.2](#172-protocol-attacks)).

If one party loses the last confirmation, the state "waiting for completion" is permitted. Redelivery is idempotent. The application does not show a two-sided completion that does not exist.

The crates `pact-trust` and `pact-protocol` have the codecs and the checks of the registry. The debug and trial applications run its sequence with trial labels ([ADR-038](adr/0038-candidate-decisions-and-trial-path.md#pairing-sequence)). The journal keeps an unfinished pairing, so a lost message, a lock or a restart does not lose the step. No release build has a pairing screen.

### 6.3. Short codes

A short number or some words can help people find the same operation on two screens. They do not replace the full commitment and the cryptographic verification.

The scheme "compare six digits of the public key hash" is not accepted as a safe pairing by itself. An active adversary can try to search for keys or a transcript that match the short value. A remote SAS needs a separate verified protocol with commitment to contributions, reveal, a limit on attempts, and a channel check. On 26 December 2026 the owner included a remote pairing in the first version. It sends the full commitment through a chat that both people verified before, and it has no short code ([remote pairing registry](../protocol/schemas/remote-pairing.md), [ADR-053](adr/0053-new-request-types.md#remote-pairing-in-version-1)). This decision replaces the earlier plan of a pairing that is based on CPace.

### 6.4. Remote invitation

[ADR-046](adr/0046-remote-contacts.md) describes the debug and trial implementation. It allows contact checks after two independent channel checks or a signed introduction by a mutual in-person contact. Payment claims, confirmations of new details and opinions on a payment open 24 hours after the acceptance of such a contact ([wait rules](adr/0053-new-request-types.md#remote-contacts)). Both routes require a signed confirmation from each device. The release does not have this procedure. The remote pairing of the first version gets its own specification ([ADR-053](adr/0053-new-request-types.md#remote-pairing-in-version-1)).

A contact that arrives through a link first has the `Unverified` status. A match of the name, number, avatar, email address, or a message from a known messenger does not change it to `Verified`.

Permitted next paths: a later verification in person, an independent channel that was verified in advance, or a separate explicitly approved policy of confirmation by members that are already trusted. The last option is delegated trust. It MUST be visible to the user.

## 7. Intent approval protocol

### 7.1. Roles and semantics

- **Request initiator A** wants to verify a claim or get a specific approval.
- **Addressee B** approves or declines the exact object.
- **Result recipient** in the first version is the original device of A.

The intent types are different:

| Type | What it confirms |
| --- | --- |
| `contact_check` | A response of a trusted device to a fresh request |
| `claim_confirmation` | "I did make this request / claim" |
| `action_approval` | "I approve exactly this action in the given scope" |
| `device_admission` | Admission of a specific new bundle |
| `device_revocation` | Revocation of the given device |
| `recovery_approval` | Approval of a specific recovery proposal |
| `call_check` | "I am in a call of this kind with the requester" |
| `details_confirmation` | "This number or account is mine" |
| `payment_opinion` | "I read these terms and do not object to this transfer" |

An approval of a `payment_opinion` is an opinion. It is not a success and not a permission to pay. A signature for a `payment_opinion` or a `details_confirmation` cannot pass as a `claim_confirmation`.

A `contact_check` signature cannot be presented as an `action_approval`. A confirmation of a payment request is not the fact of a completed payment.

### 7.2. Request

```text
ApprovalRequest {
    protocol_version
    request_id: Bytes32
    challenge: Bytes32
    initiator_device_id
    initiator_device_epoch
    intended_responder
    permitted_responder_set_hash
    relationship_id

    intent_type
    intent_schema_version
    structured_intent
    allowed_decisions

    issued_at_utc
    expires_at_utc
    freshness_policy_id
    request_policy_version
    request_policy_hash
    required_signature_profile
    required_encryption_profile
}
```

`intended_responder` is a verified reference to the expected member. The request and the local policy pin the permitted devices. A carrier cannot replace the addressee.

The candidate field registry of this payload is in [protocol/schemas/approval-request.md](../protocol/schemas/approval-request.md). The crate `pact-protocol` decodes and encodes it. The decoder rejects each field that is missing, unknown, out of order, or outside its table, and each encoding that is not the single permitted one. It supports the intents `contact_check`, `claim_confirmation`, `action_approval`, `device_admission` and `device_revocation`. It rejects `recovery_approval` as an unsupported capability. A signed response to a device proposal records consent only. It changes no trust state. The decoder does not decrypt and does not verify signatures. The signed object of a request has its own [candidate registry](../protocol/schemas/signed-object.md). `SignedRequest::verify` decodes it, checks the pinned signing bundle and its device, and verifies both signatures. `VerifiedRequest::bind` checks the authenticated route, the local responder pin and the initial deadline before it exposes the request or its trust head. The request retains its profile pair and the hash of the exact signing input. `AddressedRequest::check_response` compares the authenticated response and capsule fields, including any confirmation bindings. `check_release` also requires an unchanged outbound route. A failed deadline check permanently closes the window. These binding checks alone do not authenticate the response or the Android key and do not perform a transport handoff. No export of a release build uses them. In debug and trial builds, the separate interface of `pact-trial` uses them ([ADR-038](adr/0038-candidate-decisions-and-trial-path.md#trial-path)).

The request policy contains real requirements, not an arbitrary version string: permitted keys, authorization type, requirements for how current the revocation data is, and additional proofs. The receiving party can apply stricter local restrictions.

### 7.3. Intent example

An illustration of domain data, not a JSON wire format:

```json
{
  "intent_type": "claim_confirmation",
  "claim": {
    "speaker": "trusted-contact-reference",
    "statement": "I requested this transfer",
    "payer": "request-initiator-reference",
    "amount_minor": 50000,
    "currency": "GEL",
    "beneficiary": {
      "kind": "bank_account",
      "account": "<full account details from the request>",
      "display_name": "<beneficiary name>"
    },
    "purpose": "<exact purpose>"
  }
}
```

The UI generates a clear sentence from this structure. Arbitrary remote HTML, Markdown, or button text does not control the confirmation screen. The rules for amounts, payment details, and text are in [CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money).

### 7.4. Response

```text
ApprovalResponse {
    protocol_version
    request_id
    challenge
    request_hash_sha512: Bytes64
    initiator_device_id
    initiator_device_epoch
    responder_device_id
    responder_device_epoch
    relationship_id
    decision
    request_policy_hash
    responder_policy_version
    optional_confirmation_proof_hash
}
```

The [candidate response schema](../protocol/schemas/approval-response.md) defines the signed fields and the optional proof. The response gets two signatures and is encrypted for the permitted device of A. In version 1, one request permits exactly one responder device ([additional decision 1](adr/0049-protocol-freeze.md#additional-decisions)). If a person has more than one phone, the user selects one phone for each request. Pact accepts the response only from that device, with valid permissions.

### 7.5. Request creation algorithm

```text
prepare_request(contact, typed_intent):
    require_unlocked_session()
    require_allowed_contact_state(contact)
    validate_intent_schema_and_permissions()
    freeze_current_trust_and_policy_references()
    generate_request_id_and_challenge()
    construct_immutable_request()
    start_local_deadline_of_freshness_profile()
    sign_request_under_correct_key_usage()
    create_encrypted_capsule()
    atomically_commit_pending_and_outbox()
    release_capsule_to_transport()
```

It is not permitted to send a request whose state is not stored yet. An error of the CSPRNG, the key, the policy, or the durable commit stops the operation.

### 7.6. Approval algorithm

```text
approve_request(received_capsule):
    parse_with_limits()
    decrypt_and_authenticate_container()
    verify_sender_bundle_and_both_signatures()
    match_signed_request_to_route_and_permitted_responder()
    verify_intent_schema_policy_and_freshness()
    evaluate_sender_trust_head()
    load_local_operation_by_authenticated_scope_and_request_hash()
    reject_conflicting_reuse_of_request_id()
    if operation_is_completed():
        return_release_checked_stored_response_without_new_review()
    if operation_is_in_progress():
        continue_existing_operation_without_second_review()
    construct_immutable_review_model()
    display_in_native_ui()
    obtain_explicit_decision()
    obtain_trusted_confirmation_proof_if_policy_requires()
    construct_immutable_response_with_decision()
    authorize_required_native_key_operations()
    recheck_operation_generation_key_epoch_and_policy()
    create_and_locally_verify_both_response_signatures()
    encrypt_response_for_exact_initiator()
    durably_commit_decision_and_response_outbox()
    release_committed_response()
```

Before any trust update or operation lookup, Rust MUST check the signed initiator device and epoch, responder member, permitted device set, relationship and roles against the authenticated route and local pins. It MUST check the schema, policy and freshness even for a duplicate. A mismatch stops processing without a trust update, review or release.

The lookup of the local operation comes before the review. The same request can arrive first through Bluetooth LE and then as a file. The second arrival finds the operation by the authenticated scope from [§9.2](#92-local-invariants) and by the request hash:

- For a completed operation, Pact returns the stored response capsule only if the release checks below pass. It opens no review screen and no authorization prompt.
- For an operation that is in review, in authorization, or in commit, Pact continues that operation. It does not start a second one.
- For an `Uncertain` operation, Pact first resolves the stored state. It does not open a new review.
- A request ID with a different hash stays a conflict.

At each transport handoff, including a retry after restart, Rust MUST check [profile permissions](#1121-profile-changes) and the [current outbound route](RECIPIENT-KEY-LIFECYCLE.md). Serialize this check and handoff with key cutover and closure. The committed reference, recipient bundle, key generation, profile, relationship and endpoints MUST still match. Suppress delivery on mismatch, withdrawal or a receive-only route. Keep the committed decision. Do not reseal the response, switch routes or start another review.

The user selects the decision after the review of the immutable terms. Rust puts the decision into the immutable response before a key operation starts. When the policy requires a trusted confirmation proof, the device creates it after the decision and before the response, because the response contains the hash of the proof ([§14.4](#144-protected-confirmation)).

One immutable operation ID and one hash bind the data on the screen to the signed object. A change of the amount, the addressee, or the policy version destroys the prepared operation and makes a new review necessary.

System authorization does not replace the semantic screen. A non-extractable key can sign an incorrect text if the application gave it an incorrect text.

### 7.7. Response acceptance algorithm

```text
verify_response(capsule):
    enforce_container_limits_and_profile()
    decrypt_and_verify_aead()
    parse_signed_response_strictly()
    verify_registered_composite_bundle_and_both_signatures()
    match_signed_response_endpoints_relationship_and_roles_to_route()
    load_local_operation_by_authenticated_scope()
    require_operation_exists()
    require_signature_and_capsule_profiles_pinned_by_original_request()
    require_exact_challenge_and_request_hash_match()
    require_expected_initiator_responder_relationship_and_epochs()
    require_allowed_decision_and_scope()
    verify_required_optional_evidence()
    evaluate_sender_trust_head()
    if operation_is_completed():
        require_same_accepted_response_object()
        return_previously_persisted_historical_result()
    require_operation_is_pending()
    require_current_key_permissions_and_trust()
    check_revocation_policy_and_local_deadline()
    atomically_recheck_and_transition_pending_to_terminal()
    return_persisted_result_with_explicit_assurance_details()
```

The final check is a conjunction. A valid cryptographic signature does not override an incorrect addressee, an expired deadline, or the absence of a locally pending request.

The `Completed` branch returns the stored historical result, not a new authorization. A changed decision or a different canonical response object is a conflict, even with a correct signature. The `Cancelled`, `Expired`, and `Uncertain` states do not accept a response as a new approval. After a key revocation, the historical record can stay visible with a new trust status.

The signature profile of the signed response MUST equal `required_signature_profile` of the stored request. The authenticated capsule profile MUST equal its `required_encryption_profile`. Permission to use another profile does not satisfy either check. Apply both checks before trust updates and duplicate handling.

### 7.8. Decline and cancel

A decline is a separate signed decision. It cannot be interpreted as an approval. A cancel by the initiator closes the local pending record: an approval that arrives later does not change the record to accepted.

A cancel message to the addressee is useful, but the network can lose it. The addressee can sign a response before it knows about the cancel. The initiator MUST reject that response on the basis of local state.

If the other party already accepted a valid approval, a later "Cancel" button does not erase that fact. A change of the decision needs a new explicitly linked event and rules of the recipient.

### 7.9. What the protocol does not do

Pact does not automatically detect that an attacker forwarded a real request to the real person and persuaded that person to approve. For this reason, the screen needs the specific initiator, recipient, action, and consequences.

After a suspicious call, the user starts the check from the card that was verified earlier in Pact. A link that the caller sent does not become a source of trust.

## 8. Capsules and transport

### 8.1. Capsule

A **capsule** is the encrypted container that carries one signed payload or one trust event envelope to one recipient device. The profile is `Pact-Seal-2` (a candidate until the freeze): HPKE Base with X-Wing, one new HPKE context for each capsule. The construction, the context, the AAD, and the nonce rules are in [CRYPTOGRAPHY.md §8](CRYPTOGRAPHY.md#8-pact-seal-2-capsule-encryption).

Rules that the architecture depends on:

- Signatures inside the ciphertext authenticate the author. A successful decryption does not prove the identity of the sender.
- The outer header does not contain the contact name, the intent text, or the amount.
- A redelivery sends **the same stored capsule bytes**.
- Each failure to open a capsule gives one general error. A network response MUST NOT give a detailed oracle about which internal cryptographic check failed.

### 8.2. Carriers

Pact operates no relay and no other server ([§1.4](#14-autonomy-no-backend-of-its-own)). A **carrier** is a channel that moves capsule bytes. Pact trusts no carrier with content or identity.

| Carrier | Purpose | Assumption |
| --- | --- | --- |
| QR code from screen to camera | Start of pairing; small capsules between devices that are near each other | Framing, limits, and frame assembly need verification |
| Bluetooth LE | Primary radio channel between devices that are near each other, also between iOS and Android | By itself, it does not replace cryptographic authentication |
| Share sheet to a third-party app | Remote delivery through a messenger or a mail service that works for the two users | The operator sees who sends Pact data to whom, and it can delay or block the data |
| `.pact` file | Transfer through removable media or a file channel | The file is untrusted until the full verification |

Each carrier is replaceable. No protocol step depends on one specific carrier, and the same capsule can go through several carriers ([§9.5](#95-retries-and-reordering)).

SMS is not a capsule carrier. The two signatures and the X-Wing ciphertext alone are 5811 bytes ([CRYPTOGRAPHY.md §3.5](CRYPTOGRAPHY.md#35-sizes-that-have-an-effect-on-the-product)), which is too large for a practical SMS exchange. A separate research direction covers networks where only calls and SMS work ([CRYPTOGRAPHY.md §13](CRYPTOGRAPHY.md#13-research-voice-code-mode)).

### 8.3. Capsule representations

One capsule has three representations. Each one decodes to the same capsule bytes:

- a `.pact` file;
- an image with one or more QR codes, which Pact reads from the camera or from the photo library;
- text in an armored encoding, which the user can paste into a message. In the trial, a short note before the text tells the reader how to open it ([ADR-051](adr/0051-delivery-hints.md)).

A capsule is larger than the capacity of one QR code, so the image representation uses several codes. The largest QR symbol (version 40, error correction level L) holds 2,953 bytes. A capsule of 7,000 bytes needs three such symbols, and more symbols at smaller versions. The image representation uses Multipart UR with fountain-coded frames, also as an animated QR code. The text representation uses base64url with a short header. [QR code capacity][s-qr-capacity], [Multipart UR][s-multipart-ur]. The image and the text exist for carriers that filter or damage file attachments. They do not hide the format: a carrier that looks for Pact data can recognize it.

A representation adds no meaning. Each import is untrusted input: the bounded parser and the full verification apply before a result is shown. In the trial, Rust compares the routing reference in the clear header with the routes of the saved contacts and suggests the contact that matches ([ADR-051](adr/0051-delivery-hints.md#contact-lookup)). The suggestion is a hint. It opens no key and proves nothing about the sender. The user starts the check.

A trust event envelope has the same three representations. It can go inside a capsule, or as an open signed object without a capsule. An open envelope contains bundle hashes, permissions, and signatures. It is not confidential ([§16.2](#162-metadata)). Pact accepts it only if its endorsements verify against a pinned bundle and against the policy that was in force before the event ([§11.2](#112-governing-events)).

The design opens a capsule through the file type association and through a URL scheme of Pact. At this time, debug and trial builds register the file types, and both debug builds also accept shared text, on iOS through a [share extension](adr/0056-ios-share-extension.md). No build registers a URL scheme ([ADR-051](adr/0051-delivery-hints.md#not-included)), and a release build registers no file type. Universal Links and App Links are not required, because they need a domain, and a domain can be blocked. This has a platform risk: iOS 27 deprecates `canOpenURL:` and recommends universal links in place of custom URL schemes. The scheme itself is not deprecated. [iOS 27 release notes][s-apple-ios27]. Long base64 payloads in URLs are not recommended: a URL can go into history, analytics, the clipboard, and logs. A link is used for a limited invitation, with a mandatory check of the addressee and the content.

### 8.4. Local channel

The local channel connects two devices that are near each other, also an iOS device and an Android device. The decision is Bluetooth LE with GATT and a large MTU:

1. A QR code starts the exchange, with the two applications in the foreground. The QR code carries the pairing commitment or the session parameters, and a fresh value that binds the radio session to this QR exchange.
2. Bluetooth LE carries the larger data: the full key bundle, capsules, and trust events. In a link between iOS and Android, the iOS device is the central.
3. The security of the protocol does not depend on the security of the Bluetooth LE link. Each object is verified in the same way as an object from a different carrier.

The roles in the Bluetooth LE link have a platform limit. An iOS application in the background that advertises as a peripheral puts its service identifiers into an overflow area, and only an iOS device that scans for that service finds it. An Android central does not find it. Thus an exchange between iOS and Android needs the iOS device as the central and the Android device as the advertiser, with the two applications in the foreground. An exchange that starts with a QR code has the two applications in the foreground. [Core Bluetooth background processing][s-apple-ble-background].

Channels that are not part of the first version:

- **Wi-Fi Aware.** iOS 26 supports it. One developer forum thread reports that the data path between iOS and Android does not work reliably. This is an observation on the date of this document, and it needs a new check. [Developer reports][s-apple-wifiaware].
- **Same local network.** A background exchange of trust events between devices on one network is a possible later channel.
- **AirDrop and Quick Share.** They are available only as targets of the share sheet. Their interoperability covers a limited list of Android models. [Quick Share with iPhone][s-android-quickshare].

The GATT service layout, the MTU values, the background behavior on the two platforms, and the binding of the session to the QR exchange need device tests in the Stage B spike ([§19](#19-decisions-to-finalize-before-production)).

### 8.5. TLS of a carrier

A carrier can protect its own connections with TLS. This protects the connection to the carrier, not the capsule from the carrier. Pact encryption stays a separate end-to-end layer.

Cloudflare Radar shows the share of HTTPS requests with a post-quantum key exchange and, separately, the readiness of origin servers. These numbers do not prove E2EE in an application and do not confirm that all signatures of the TLS chain are post-quantum. Do not apply a number from a public chart to a specific user connection. [Cloudflare Radar][s-cloudflare].

## 9. State, time, redelivery, and failures

### 9.1. Operation state

```mermaid
stateDiagram-v2
    [*] --> Draft
    Draft --> Pending: request stored
    Pending --> Reviewing: valid request received
    Reviewing --> Authorizing: decision selected
    Authorizing --> Committing: signatures received
    Committing --> Completed: result stored
    Pending --> Expired: deadline passed
    Pending --> Cancelled: cancel
    Reviewing --> Cancelled: cancel
    Authorizing --> Cancelled: operation invalidated
    Committing --> Uncertain: write result unclear
    Uncertain --> Completed: full commit found
    Uncertain --> Cancelled: result not confirmed
```

This is a general diagram. The implementation has separate states for the sender, the responder, and the transport. `Delivered` is not the same as `Approved`, and `Signed` is not the same as `Committed`.

### 9.2. Local invariants

1. In one authenticated request ID space, one immutable intent is permitted.
2. One request ID with a different hash is a conflict, not an update.
3. A terminal decision cannot change silently.
4. Network input cannot create a local pending record after the fact and accept a response immediately.
5. Before the durable commit, the result is not shown to the UI as complete and is not given to the transport.
6. A redelivery returns the earlier result. It does not cause a new action.
7. After a change of the epoch, the key, or the policy, an outdated callback does not complete the operation.
8. Uncertainty after a failure is not a successful approval.

The record space is at minimum `(authenticated_initiator_device_id, initiator_device_epoch, relationship_id, request_id)`. An unverified external `capsule_id` does not go into the final replay set. If it did, an attacker could occupy an ID in advance or push out the real operation. The bounded transport cache is separate from the authenticated protocol state.

### 9.3. Time and freshness

The 32-byte challenge gives a practically unique request when the RNG is correct. It does not define time. A timestamp sets a deadline, but it does not prevent a replay by itself.

A remote push is optional and exists only between two iOS devices ([§16.3](#163-notifications-widgets-and-shortcuts)). For this reason, it has two freshness profiles. The request names its profile in `freshness_policy_id`. One profile MUST NOT silently replace the other.

**Interactive profile.** The two users are in contact at the same time, for example on a call, and the carrier delivers at once. The wait period is five minutes, with policy-permitted variants for accessibility. This is a product setting, not a cryptographic constant. The initiator measures the deadline with a monotonic clock that continues during sleep, and it stores a boot identifier with the pending request. A process restart in the same boot does not close the request: the user often leaves Pact to send the capsule through a different app, and the system can stop the process. After a reboot, or when Pact cannot confirm the boot identifier, it closes the request as `Expired`, and the user creates a new request. This is simpler than an attempt to restore proven freshness from a wall clock that can change. A session lock ([§10.3](#103-vault-lock)) does not close a pending request, but Pact accepts a response only in an unlocked session.

**Deferred profile.** The addressee learns about a request only when the carrier app notifies them or when they open Pact. A response can take hours. For this profile:

- the pending request is stored durably and stays valid after a restart;
- the deadline is a UTC time on the wall clock; the maximum period is 24 hours, which is a product setting;
- after a restart, the initiator has no monotonic measurement of the elapsed time, so the result states that its freshness depends on the wall clock;
- the result shows the delay: the time between the request and the response;
- only the intent types `contact_check`, `claim_confirmation`, `details_confirmation` and `payment_opinion` permit this profile. The types `call_check`, `action_approval`, `device_admission`, `device_revocation`, and `recovery_approval` need the interactive profile. A policy can also refuse this profile for a permitted type.

The guarantees of the deferred profile are explicitly weaker. The challenge still binds the response to one request, and Pact still accepts a response only for a locally pending request.

On the device of the addressee, a restart or a session lock ends an operation that is in review or in authorization. The stored request capsule stays in the inbox, and the user can start a new review while the deadline is valid.

At first issue or receipt, reject an empty interval, a duration above the profile limit, a future issue time or a reached deadline. Preserve the first local observation across retries. Check time again after each prompt, before acceptance and at every handoff. The deadline is exclusive. Never reopen an expired operation. Within a known boot, monotonic elapsed time including sleep reduces the remaining interval even when UTC stops. A backward reading closes the operation.

The addressee also checks the maximum duration and the plausibility of the UTC timestamps. With unreliable clocks, the application does not show high confidence in freshness and does not accept a critical action on the basis of one remote date.

### 9.4. Transactional release of the result

The storage uses a transaction:

```text
BEGIN
    compare_expected_operation_state_and_generation()
    require_current_key_epoch_and_key_usage()
    require_compatible_current_trust_and_policy()
    require_current_revocation_policy_satisfied()
    require_deadline_still_valid()
    write_terminal_decision()
    write_immutable_response_bytes()
    append_minimal_audit_event()
    update_outbox()
COMMIT_DURABLY
release_result()
```

If the application crashes after the commit, the resend uses the stored bytes if the current policy still permits release. Rust checks release permission at each handoff to a carrier, including background delivery. If the application crashes before the commit, no completed result is announced.

A successful `write()` is not a durable commit. Verify the real durability of the selected database and its behavior on low disk space, power loss, WAL recovery, and hardware errors.

Local single use does not give a distributed exactly-once guarantee for an external bank action. Such an action needs a separate idempotency contract with its executor.

Lock, revocation, and policy change are serialized with this final compare-and-swap. Checks only before the asynchronous signature leave a TOCTOU window. If the signature is already calculated but the operation is invalidated before the commit, the result is not released to the transport. A completed cryptographic operation cannot be undone after the fact.

### 9.5. Retries and reordering

Each delivery has an independent transport state. A signed response can arrive two times, through two channels, or after a network error notification. This is normal.

The check uses the request ID, the hash, the local state, and the permitted key version. One global increasing counter MUST NOT break all late correct messages.

An additional counter window is permitted for a future session protocol, but it does not replace the identity of a specific action.

### 9.6. Rollback

AEAD detects changes of an encrypted record. A hash chain helps to verify the event sequence. But an old correct database together with an old correct chain can stay cryptographically valid.

Pact measures:

- non-portable device keys and exclusion of sensitive state from ordinary backups;
- new keys and a new device identity on restore;
- the last epochs and policy versions that other contacts know;
- fresh challenges for new actions;
- the explicit `Stale` / `Uncertain` state;
- the trust head in each signed message, which shows a contact that a newer state exists or that two states conflict ([§11.4](#114-limit-of-offline-revocation)).

Pact cannot promise a universal hardware monotonic counter for an arbitrary application database on all supported phones. Two offline devices that are rolled back at the same time to a consistent old state stay an important limit of the model.

## 10. Local storage

The main apps create a [schema 2 vault](VAULT-AND-ARCHIVE.md#local-schema-version-2). The user can explicitly prepare the [schema 3 journal](VAULT-AND-ARCHIVE.md#local-schema-version-3). The release interface exposes preparation, inspection and cleanup. It has no action that submits a production contact or decision. The [trial directory](adr/0039-persistent-requests.md) has separate storage and a separate lock. See [ADR-048](adr/0048-release-journal.md) for the migration and recovery rules.

### 10.1. Separation of storage areas

| Storage area | Content | Background access |
| --- | --- | --- |
| Private vault | Contacts, key references, policies, requests, history | Closed while the session is locked |
| Ciphertext inbox | Unverified encrypted capsules and minimal routing hints | Permitted by system rules |
| Committed outbox | Ready ciphertext for redelivery | Permitted without a new signature |
| Key container | Hardware handles and system-protected secrets | Only by purpose and ACL |
| Diagnostic buffer | Bounded anonymized error codes | No payload, names, or keys |

Background components do not get the permission to approve a request, open the full vault, or bypass user authorization for the sake of delivery.

### 10.2. Vault design

The [candidate record and manifest format](VAULT-AND-ARCHIVE.md#vault-records) defines the authenticated fields and the checks for a changed row, an old row, and a complete old snapshot.

The vault is a transactional store that encrypts sensitive values before the write to SQLite. The engine is SQLite, which is bundled in the application through the `rusqlite` crate with the bundled-SQLite feature. The owner selected version 0.44.0 with the bundled SQLite feature. The journal mode is WAL with full synchronous writes. SQLite stores opaque IDs and AEAD records (XChaCha20-Poly1305). Private search indexes MUST NOT accidentally store plaintext. The record format `Pact-Vault-1` and its key derivation are in [CRYPTOGRAPHY.md §9](CRYPTOGRAPHY.md#9-pact-vault-1-local-storage-encryption).

The [Stage B trial](RECIPIENT-KEY-LIFECYCLE.md#stage-b-remote-update) exchanges signed updates with a contact from the current session. The release app has no authority to accept these updates. The main trial supports [a change for one relationship](adr/0045-device-continuity.md#change-a-receive-key) and [a change for all contacts](adr/0052-trust-and-offline-recovery.md#change-the-receive-key-on-the-device). A planned device change uses one cutoff from staging. Each contact must confirm its route separately.

The vault can rotate its X-Wing key independently of the DEK. The [recipient index](VAULT-AND-ARCHIVE.md#recipient-index) persists the local generations, cutoff and confirmed routes. The native clock supplies boot evidence and elapsed time only. Rust decides whether the previous key is usable. A missing reading closes the overlap. The apps expose the generation numbers and require explicit confirmation before rotation. No private key or route crosses this interface.

The [DEK rotation procedure](VAULT-AND-ARCHIVE.md#dek-rotation-and-restart) keeps the old generation recoverable until the successor snapshot commits. The [recipient seed storage rules](RECIPIENT-KEY-LIFECYCLE.md#seed-storage-and-session-access) use separate slots.

The vault DEK opens only with the presence of the user, at each open: the biometrics or the device passcode. This is the same policy as for the approval keys and the management keys ([§13.3](#133-keychain-and-biometrics), [§14.3](#143-authorization-of-each-operation)).

The record format binds a ciphertext to its location and purpose. It does not make an old correct version fresh; the protocol state solves that separately.

AEAD of separate records also does not prove the completeness and consistency of the full database. The critical state MUST have an authenticated **manifest/root**. The manifest covers the mandatory record IDs, their versions and hashes, the active policy, the roots of the trust history, and the replay state. The manifest uses a separate derived key and its own domain separation.

The manifest is updated in one transaction with the records and is verified before the state is used. A missing revocation, an old version of a single record, or an inconsistent root gives `Uncertain` or a refusal to open the critical state. It is prohibited to substitute safe-looking default values for critical records that disappeared.

A full old manifest together with the matching correct snapshot can still be a rollback. Consistency protection does not prove that the state is current. The [rollback anchor](VAULT-AND-ARCHIVE.md#rollback-anchor) in the platform secure storage records the newest committed manifest version, and an open rejects an older snapshot. It does not detect a rollback of the database together with the platform key store. [VAULT-AND-ARCHIVE.md](VAULT-AND-ARCHIVE.md#local-schema-version-2) has the manifest format and its update algorithm. Their review and the device acceptance are release conditions.

If the system key container is still there but the database or the manifest is gone, the application does not silently create a new "clean" replay state with the earlier device identity. This situation is a loss of state. It needs a separate recovery or the issue of a new device. On iOS, the Keychain can keep the keys after the user deletes the application. If no database and no setup file exist, the iOS application offers the deletion of the old keys. After the user confirms, Rust checks the state again, deletes all six slots, and permits a new vault ([first setup and recovery](VAULT-AND-ARCHIVE.md#first-setup-and-recovery)). The Android application reports a storage failure for this state.

The transactions and the manifest format are specified in [VAULT-AND-ARCHIVE.md](VAULT-AND-ARCHIVE.md) and implemented in `pact-vault`. It is not permitted to maintain two diverging models of the critical state at the same time.

### 10.3. Vault lock

```text
lock_session(reason):
    increment_session_generation()
    invalidate_prepared_operations()
    cancel_or_detach_native_authorization_requests()
    close_private_database_handles()
    zeroize_live_vault_keys_and_sensitive_buffers()
    clear_sensitive_native_view_models()
    show_locked_or_redacted_ui()
```

Memory is cleared explicitly, not only through destructors. Pact cannot guarantee the erasure of all earlier copies, register spills, and data that a different process already read. `zeroize` is useful as controlled zeroing of specific buffers, not as proof that all secrets are gone. [zeroize][s-zeroize].

### 10.4. Service files

The WAL, journals, temporary files, migrations, thumbnails, and error reports are part of the storage model. Encryption of the primary database file does not automatically make the other files safe.

Secret fields SHOULD NOT go into file names, SQL parameters of diagnostic logging, analytics events, or system UI restoration.

## 11. Devices, revocation, and recovery

### 11.1. Adding a second device

The new device creates its own keys. The old device does not copy its hardware private keys to it.

The [admission registry](../protocol/schemas/admission.md) has the exact messages. Process:

1. The new device generates a bundle and gives the proof of possession for each key purpose ([CRYPTOGRAPHY.md §4.5](CRYPTOGRAPHY.md#45-proof-of-possession-by-key-purpose)).
2. The user verifies the link between the old device and the new device.
3. The permitted devices endorse a `DeviceAdmission` with the full hash of the new bundle and the restrictions. The preceding policy sets the quorum (§11.2).
4. The event gets a new trust state version and the hash of the previous state.
5. Contacts verify the event against the policy that they already accepted.
6. Each contact enforces the restrictions and any separate confirmation required by the relationship policy. Admission alone creates no route to the new device.
7. In version 1, the new device and each contact pair in person with the action "[Add a device](../protocol/schemas/pairing.md#offer)". A remote contact can add the device [remotely](../protocol/schemas/remote-pairing.md#existing-contacts). Not in version 1 ([decision 8](adr/0049-protocol-freeze.md#decisions)): for a selected contact, an authorized existing device sends an addressed [RouteIntroduction](RECIPIENT-KEY-LIFECYCLE.md#second-device-introduction) on its confirmed route. The new device and the contact use their own provisional routes for direct key confirmation (§6.2). Each stores the result before it enables ordinary traffic.

The main trial supports a [signed device link](adr/0041-verified-device-links.md) and a [separate introduction with consent](adr/0045-device-continuity.md#introduce-one-linked-phone). The [primary can issue restrictions or a revocation](adr/0052-trust-and-offline-recovery.md) for a linked phone. A signed device proposal only records consent. It cannot change the trusted set.

The separate [Stage B apps](../tools/compatibility/approval-exchange/ADMISSION.md) implement this path with a one-of-one preceding policy and one selected contact. A process restart can resume the original admission after the local user opens its vault.

Automatic acceptance of a new phone only on the basis of a sign-in to an Apple ID, a Google Account, or an account of a carrier is prohibited.

A QR code that links a device is a phishing target: attackers have used malicious device-linking QR codes against a messenger. The admission screen names the new device and the consequences, and the scan of a QR code alone does not admit a device. [Google Threat Intelligence Group][s-gtig-linking].

### 11.2. Governing events

```text
TrustEventBody {
    event_type
    relationship_or_identity_scope
    previous_state_hash
    next_state_version
    event_id: Bytes32
    affected_device_or_bundle_hash
    new_permissions
    policy_hash
    evidence_binding: null or SHA512(exact canonical evidence bytes)
}

TrustEventEnvelope {
    body: TrustEventBody
    endorsements
    optional_bounded_evidence
}
```

Acceptance needs the permissions that were in force **before** the event. A new policy cannot authorize its own installation.

Each endorsement signs the same event hash and its own signer binding. Both component signatures MUST verify for an authorized device. The receiver counts distinct devices against the preceding policy and rejects duplicate device votes. In version 1, the threshold is exactly one device with management permission, and no event can change the policy ([decision 13](adr/0049-protocol-freeze.md#decisions)). Thus one stolen management device can admit or revoke devices alone. The owner accepted this risk. The [capsule format](CAPSULE-FORMAT.md#encoding) defines the signed evidence binding and the envelope used for open and encrypted delivery. The signatures are not part of the body or of the event hash:

```text
event_hash = SHA512(C(["Pact/TrustEvent/1", TrustEventBody]))
state_hash = SHA512(C(["Pact/TrustState/1", CanonicalTrustState]))
```

`C(x)` is the deterministic serialization from [CRYPTOGRAPHY.md §5.1](CRYPTOGRAPHY.md#51-deterministic-serialization). `previous_state_hash` is the hash of the preceding canonical trust state. It is not an arbitrarily selected hash of the previous event. The `CanonicalTrustState` schema pins the device set, the permissions, the policy hash, and the version. It does not contain its own state hash. The [trust registry](../protocol/schemas/trust.md#canonical-trust-state) has its candidate encoding ([decision 6](adr/0049-protocol-freeze.md#decisions)). Stage A freezes it.

The first canonical trust state of an identity scope has version 1. Each accepted event sets `next_state_version` to the version of the preceding state plus 1. No state has version 0, and a decoder MUST reject version 0 as malformed.

Conflicting events with the same previous version are not merged by the rule "the last date wins". The state changes to conflict, and sensitive actions are suspended until resolution by the defined policy.

The [Stage B quorum trial](../tools/compatibility/approval-exchange/QUORUM.md) implements a two-device permission change and contact forwarding. The candidate state and addressing rules apply only to that trial.

#### 11.2.1. Profile changes

**Candidate for Stage A.** These rules apply to the signature and capsule profiles of a relationship. Rust permits an operation only when both the local application policy and the committed relationship policy permit each profile for its purpose. Installing support for a successor does not give it authority over an existing contact.

**Planned change.** Not in version 1, which has no event for a relationship ([additional decision 3](adr/0049-protocol-freeze.md#additional-decisions)). While the current management signatures are still trusted, the devices use the governing event in §11.2. The endorsements required by the preceding policy MUST bind the relationship, preceding state hash, next version, old and new profiles by purpose, and the affected bundle hashes. Each device verifies the required proofs of possession for replacement keys under [§6.2](#62-transcript-binding). After it verifies the proposal, each device can issue its own confirmation without waiting for the peer's confirmation. It stores its confirmation before release. It commits the successor only after it verifies the peer's confirmation of the same change. Proofs under a proposed profile are valid only for this transition until commit. They cannot authorize an intent.

A lost confirmation leaves the device that lacks it waiting. An exact duplicate resumes the same transition. After restart, a device can resend its stored confirmation under the agreed successor profiles for this transition while local policy still permits them. Ordinary operations use only the locally committed profiles while local policy still permits them. Once the change commits, an unfinished request bound to a retired profile cannot complete. A user who still wants the action starts a new request with a fresh challenge and a new review. A peer that supports only the retired profile must update before the affected operation can continue.

**Emergency withdrawal.** Only a policy shipped in an authenticated application update can withdraw a profile device-wide. The device applies the restriction before it accepts work or releases queued bytes. It does not wait for agreement from a contact. A carrier message, a claimed newer version, or the affected profile's own signature cannot impose or lift this device-wide decision. An offline peer can still use its last known policy. A device MUST NOT claim that a peer has applied the withdrawal without evidence.

| Profile withdrawn locally | Effect on the device |
| --- | --- |
| Capsule encryption | Stop sealing, opening incoming capsules, and releasing stored capsules under that profile. A still-trusted management authority can authorize a replacement. The transfer of public bundles follows the disclosure rules in [§16.2](#162-metadata). The key-confirmation challenge stays confidential under the permitted successor as required by §6.2. Rotation cannot protect a copy already held by a carrier or observer. |
| Signature | Stop signing and accepting new requests, responses, or governing endorsements under that profile. Block delivery of queued objects that depend on it. A peer timestamp cannot establish that an object was trusted before withdrawal. |
| Both | Apply both restrictions. Keep affected operations suspended until a permitted trust path and both successor profiles are available. |

When the former management authority can no longer authenticate the change, Rust MUST reject a transition endorsed solely by that authority, even if the proposed keys pass their possession checks. Version 1 restores access through a new identity and a new in-person pairing as specified in [§11.5](#115-four-different-kinds-of-recovery). The users must pair again under [§6.1](#61-primary-path-verification-in-person) with permitted profiles. They verify the new bundles and grant permissions again. The old history gives the new binding no permissions.

At local cutover, Rust invalidates affected operation tokens and checks pending operations at commit. It also checks the stored object's signature and capsule profiles at release. The check and the handoff are ordered with the policy change. If the new policy prohibits release, the bytes stay out of the carrier even if the outbox entry was committed earlier. If Rust cannot establish the current policy while locked or after a crash, delivery waits. Data already handed to a carrier cannot be recalled. After vault unlock, the full historical record can show its original policy and current trust status only while [§16.4](#164-history-and-transferability-of-proofs) permits full terms. After that period only the minimal journal fields remain. A new arrival cannot recreate that decision or authorize another action.

### 11.3. Device revocation

A revocation is signed by a different device that was permitted in advance, by a separate recovery authority, or by a quorum under a policy that was accepted in advance. A fourth path is a self-revocation event that the earlier policy permits ([§11.9](#119-self-revocation-for-a-user-with-one-device)).

After receipt of a valid revocation, the contact:

- stops acceptance of new approvals from the given device;
- does not encrypt new messages to its recipient key;
- invalidates incomplete requests that depended on it;
- stores the event for later verification of history;
- informs the user about the important change.

A local block is not a revocation: it applies only to this installation. In the trial, the user can remove a saved device or a local block. The removal gives no trust back, and only a new pairing adds the device again. Rust refuses the removal of a device with a signed revocation, of a device that a device link names, and of a block from a journal with production labels ([ADR-050](adr/0050-remove-saved-devices.md)).

A signed timestamp is not a trusted time mark. If a key is compromised, the attacker can sign new messages with an old date. Historical trust MUST use locally stored facts of acceptance and the known event sequence, not only the `issued_at` field.

### 11.4. Limit of offline revocation

An offline contact cannot know an event that it has not received. For this reason, Pact shows the available trust history and how current it is.

No server distributes revocations. These mechanisms move a revocation to the contacts:

- **One event for all contacts.** A device revocation is an identity-scope trust event. Its endorsements are not addressed to one contact, so the same signed event is valid for each contact ([CRYPTOGRAPHY.md §7.3](CRYPTOGRAPHY.md#73-signing-in-the-application-flow)). The user sends it through each carrier that works, inside a capsule or as an open signed object ([§8.3](#83-capsule-representations)).
- **Forwarding by contacts.** Before forwarding an accepted identity-scope event, the sending device MUST use its local trust state to check that the affected identity, the forwarder and the selected contact share a circle. If membership is unknown or the check fails, the device MUST refuse the transfer. It forwards the exact signed envelope bytes. It can seal those bytes in a new capsule for the selected device. This outbound privacy rule limits disclosure of the relationship. On receipt, the verifier checks the signed scope, preceding state and original endorsements. The carrier and the incoming route give no evidence of the forwarder’s identity or circle membership. The forwarder contributes no approval.
- **Local exchange.** Not in version 1, where the user transfers the files ([decision 9](adr/0049-protocol-freeze.md#decisions)). Devices of contacts that are near each other exchange the trust events that one of them does not have ([§8.4](#84-local-channel)). This exchange has the role limits of the Bluetooth LE link: between iOS and Android, it needs the two applications in the foreground.
- **Trust head.** Each signed message carries the trust head of its sender: the version and the hash of the sender's trust state in the identity scope ([CRYPTOGRAPHY.md §7.1](CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object)).

The trust head works through honest devices. After a revocation, each message from a different device of the same person shows the contact that a newer state exists. A revoked or stolen device continues to send its old head. Thus the head alone does not reveal the revocation of the device that sends it.

The [trust circle](adr/0045-device-continuity.md#exchange-evidence-in-a-trust-circle) can forward a signed self-revocation. The [linked device history](adr/0052-trust-and-offline-recovery.md) adds signed restrictions and revocation. The two linked phones use the updated head after a change. A third party needs the signed files from the owner. The trial has no recipient check for forwarding a linked device policy. It withholds the original bytes from the history of third parties. The trial does not automatically synchronize missing events.

Reaction of the recipient ([decision 9](adr/0049-protocol-freeze.md#decisions)):

| Head in the message | Reaction |
| --- | --- |
| The version and the hash that the recipient knows | No change |
| A newer version | The relationship changes to `Stale`. The user asks the contact for the missing events, and the contact sends the event files. A policy that needs a fresh trust state refuses until the events arrive |
| An older version | The recipient evaluates the message against the newer state that it knows. If that state revokes the sending device, the message is rejected |
| The same version with a different hash | A conflict, as in [§11.2](#112-governing-events). Sensitive actions are suspended |
| Older than a head that the same device sent earlier | A possible rollback of that device. The relationship changes to `Stale`, and the user sees the reason |

A device that can still sign can claim a newer version and put its contacts into `Stale`. Only a device of that person can do this, and `Stale` stops only the policies that need a fresh trust state. Version 1 has no message that asks for missing events: a contact transfers them manually.

For critical operations, the policy can require a recent state check or a second approver. In that case, a missing network means "confirmation that the state is current is missing", not "the signature is incorrect".

A carrier can hide a revocation. Several independent carriers and trust heads that contacts can cross-check decrease this risk, but they do not make delivery certain.

### 11.5. Four different kinds of recovery

| Task | Mechanism |
| --- | --- |
| Get back names, settings, and history | Decrypt the user archive |
| Create a working new device | Generate new local keys |
| Keep the link to the earlier person | Do the recovery process that was defined in advance (not in the first version) |
| Persuade a contact to accept new keys | Pair again; a recovery event comes in a later version |

A decrypted archive alone does not give the right to issue approvals from the earlier device.

**Recovery in the first version.** The user creates a new identity, restores the archive ([§11.6](#116-data-archive)), and pairs again with each contact, in person or with the [remote pairing](../protocol/schemas/remote-pairing.md#existing-contacts). With the remote pairing, the user becomes a new [remote contact](adr/0053-new-request-types.md#remote-contacts) with a new wait. It does not change a contact from a pairing in person, and only a meeting gives that kind of relationship again. Pact claims no continuity of trust. Thus the first version has no process that keeps the link to the earlier person. Guardian recovery ([§11.7](#117-guardian-recovery)) is not part of the first version and gets its own specification later ([§2.2](#22-functions-that-need-a-separate-specification)).

### 11.6. Data archive

The [archive format](VAULT-AND-ARCHIVE.md#archive-envelope) specifies key generation and the authenticated envelope. [Atomic import](VAULT-AND-ARCHIVE.md#complete-import-or-no-change) applies to all permitted classes below.

The archive has an exhaustive list of permitted data classes. A record of a different class is not exported:

- user settings;
- contact records;
- the permitted history;
- verifiable public trust events.

The archive MUST NOT contain a private key of the device. This applies to each key purpose, each export mode, and each export option:

- the device management signing keys and the approval signing keys;
- the recipient decryption key: the X-Wing private key or its seed, also when a software provider stores it;
- the trusted confirmation key;
- the vault DEK and the keys that are derived from it.

The decryption key is in this list for a specific reason. The first capsule profile has no forward secrecy ([CRYPTOGRAPHY.md §11.1](CRYPTOGRAPHY.md#111-guarantee-of-the-first-version)). The owner of an archive with this key could open stored capsules that were addressed to the old phone, also after the new device identity exists.

The export also does not contain:

- self-revocation events ([§11.9](#119-self-revocation-for-a-user-with-one-device));
- live pending operations;
- routing references, relationship-to-route bindings, lookup indexes, and recipient key cutover state;
- one-time materials that could have been used;
- internal authorization tokens and LAContext/CryptoObject;
- old session ratchet state, if such a protocol is added;
- hardware-bound secrets presented as a universal portable seed.

A separate random 256-bit recovery key protects the archive. Before the export, the user explicitly confirms that the owner of this key can read the history. The password-based variant is in [CRYPTOGRAPHY.md §10](CRYPTOGRAPHY.md#10-archive-encryption-and-password-export).

Pact creates the new device identity before it imports the permitted historical data. Restored records about how current the state is get a status that needs a refresh. Old completed records can come back as history, but not as new pending records.

### 11.7. Guardian recovery

Guardian recovery is not part of the first version. The text below is a design direction for its own specification. An extended variant: the user appoints in advance, for example, three independent trusted people. Two of them MUST sign a specific recovery.

```text
RecoveryProposal {
    recovery_session_id
    challenge
    previous_identity_reference
    previous_trust_state_hash
    recovery_policy_hash
    new_device_bundle_hash
    proposed_new_state_version
    scope_of_restored_permissions
    expiration_policy
}
```

Each guardian verifies the owner in their own way and signs the same proposal. The recipient verifies distinct persons, valid guardian keys, the preceding policy, freshness, and single use of the transition.

Two signatures from two phones that belong to one guardian are not two independent people.

An attacker can deceive a guardian in the same way as a different contact. The quorum decreases this risk, but it does not remove it.

This is a **quorum of ordinary signatures**, not a threshold signature scheme. It authorizes the trust transition, but it does not have to open the encrypted archive.

A split of the recovery key into Shamir shares is a separate option. It gives different properties and a different process: share holders take part in the reconstruction of a secret, and permission holders sign a decision. The UI SHOULD NOT mix these roles.

### 11.8. Recovery must not become a bypass

A strong initial setup has no value if SMS can replace the keys later.

A change of guardians, a decrease of the quorum, or a change of the recovery policy needs a permission level that is not lower than the earlier policy. A cooldown, notifications to other devices, and a new verification in person can be additional conditions. Offline enforcement of a delay needs an explicitly defined time model. A date from a network or a carrier is not an unconditional source of truth.

If no path was permitted in advance and all keys are lost, the safe exit is a new device identity and a new verification of contacts. The application MUST NOT simulate preserved continuity of trust.

### 11.9. Self-revocation for a user with one device

In the [main trial](adr/0039-persistent-requests.md#self-revocation), the user can create an event after pairing and save it separately. The [paper copy](adr/0052-trust-and-offline-recovery.md#paper-and-screen-transfers) is available after setup. Automatic creation at setup remains a design goal. See [guided replacement](adr/0045-device-continuity.md#replace-a-lost-phone) for the current recovery steps.

A user with one device has no second device that can sign a revocation. The first version uses the model of the OpenPGP key revocation. During setup, the device creates a self-revocation event, signed with its device management bundle. The event applies to the identity scope and is not addressed to one contact. It is not an event of [§11.2](#112-governing-events): it has its own label `Pact/SelfRevocation/1` and names no trust state ([trust registry](../protocol/schemas/trust.md#self-revocation), [CRYPTOGRAPHY.md §7.3](CRYPTOGRAPHY.md#73-signing-in-the-application-flow)).

Storage and delivery:

- The user stores the event away from the phone, for example on paper or with a guardian. The two signatures do not fit into one QR code, so the paper copy has several codes.
- The device does not keep the event after it gives the event to the user, and the archive does not contain it ([§11.6](#116-data-archive)).
- After a loss, a party that has the event sends it to the contacts as an open signed object ([§8.3](#83-capsule-representations)). This needs no key of the lost device and no capsule.

Rules:

- The event authorizes only the revocation of its own bundle. It authorizes no other transition.
- A contact accepts it only if the trust policy that was accepted in advance lists this path.
- A party that gets the event can revoke the device without the consent of the owner. This is a denial of service, not an impersonation.
- A new bundle needs a new self-revocation event.
- Acceptance sets a permanent local mark on the bundle. It does not change the version or the hash of the trust state ([trust registry](../protocol/schemas/trust.md#self-revocation)).

An ordinary trust event names the hash of the previous state ([§11.2](#112-governing-events)), and an event that is signed in advance cannot know a later state. An OpenPGP key revocation signature is calculated on the key that it revokes, not on a chain state. The self-revocation event follows this model: it covers only `device_bundle_hash` and stays valid for each later trust state. A holder of the event can revoke the device, but cannot impersonate its owner. [RFC 9580][s-rfc9580]. The [trust registry](../protocol/schemas/trust.md#self-revocation) has the candidate field layout. The storage of the event and the paper layout stay open ([§19](#19-decisions-to-finalize-before-production)).

## 12. Family circles and joint approval

### 12.1. Trust circle

A circle stores the member list and the common rules, but it does not replace individual relationships. A person that one member adds does not automatically become verified for all other members.

Each important membership transition has a signed governance policy. The administrator permission "invite" does not necessarily mean "confirm money" or "recover the identity of a different person".

### 12.2. Action quorum

For an action that needs two approvals out of three:

```text
QuorumPolicy {
    policy_version
    authorized_person_references
    threshold
    allowed_action_types
    additional_constraints
}
```

All responses are bound to one full intent, request ID, challenge, and quorum policy hash. The verifier counts distinct permitted persons, not the number of signatures.

If the amount or the payment details change after the first response, all earlier responses refer to the old intent. They do not move to the new intent.

### 12.3. Delivery to a group

In a small family, it is simpler to address a separate encrypted capsule to each permitted device than to introduce a shared family decryption key.

The inner identity of the action stays common, and the outer recipient-specific context is different. This needs a separate group request schema: simple reuse of an individual message with an incorrect addressee does not give group semantics.

Large groups need a separate analysis of scaling, membership management, and group keys. Such a system is not part of the first version.

## 13. iOS: native implementation

### 13.1. Available PQ APIs

The current CryptoKit documentation contains `SecureEnclave.MLKEM768`, `MLKEM1024`, `MLDSA65`, and `MLDSA87`. These types are available from iOS 26.0. Both iOS 26 and iOS 27 use the same Secure Enclave signing keys and access rules. If the device cannot create or use a required key, the operation fails. Pact does not switch to a software signing key. [ML-KEM-768][s-apple-mlkem], [ML-DSA-87][s-apple-mldsa], [Quantum workflows][s-apple-quantum].

For the selected configuration, these checks are mandatory: availability, Secure Enclave availability, the real creation of a key with an ACL, and a successful operation. The OS number does not replace the runtime check. This document does not set an unconfirmed minimum SoC for PQC.

CryptoKit also contains X-Wing/HPKE. This does not confirm that all of X-Wing uses the Secure Enclave. The cryptographic profile MUST match Rust and Android byte for byte.

### 13.2. Secure Enclave provider

The native adapter creates keys with `SecAccessControl`, uses `LAContext` where applicable, and returns the signature or the operation result.

`SecureEnclave.MLKEM768.PrivateKey.decapsulate` returns a `SymmetricKey`. If Rust does the subsequent KDF/AEAD, the derived secret is in application memory. [ML-KEM private key][s-apple-mlkem-private].

`SecureEnclave.MLDSA87.PrivateKey` gives a message signature and a variant with a context. Cross-platform vectors verify that the pure/prehash behavior matches. [ML-DSA private key][s-apple-mldsa-private].

The stored `dataRepresentation` of an enclave key is a protected representation that is bound to the related enclave. It is not a universal export of the raw private key. [Storing CryptoKit keys][s-apple-keychain].

### 13.3. Keychain and biometrics

For critical local material, the recommendation is `kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly`. It needs a set passcode and an unlocked device. The items do not migrate to a new phone, and removal of the passcode deletes them. [Keychain accessibility][s-apple-passcode].

Two different modes:

| Policy | Semantics |
| --- | --- |
| `biometryCurrentSet` | The current biometric set; a change of the set invalidates the item |
| `userPresence` | Biometrics **or** the device passcode |

The mode is selected explicitly and has an effect on recovery. Pact uses `userPresence` for the approval keys and for the management keys. Each use of such a key needs the biometrics or the device passcode. A change of the biometric set does not destroy the keys. Pact does not use `biometryCurrentSet` for these keys. Only the optional biometric approval key of [ADR-054](adr/0054-biometric-approval-key.md) uses it. Do not call `userPresence` a "Face ID only" mode. [biometryCurrentSet][s-apple-biometry], [userPresence][s-apple-presence].

The application binds access to the cryptographic operation. A separate face check call that returned a boolean does not replace the key ACL.

The vault DEK is a generic password item of the data protection Keychain with `kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly` and `userPresence`, and it is not synchronizable ([§15.2](#152-native-interfaces)). The two slots of the vault [rollback anchor](VAULT-AND-ARCHIVE.md#rollback-anchor) are generic password items with `kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly` and no access control flag. They hold no secret, need no prompt, and are not synchronizable.

On iOS, all adapters in the process MUST serialize inventory, creation, reading and deletion for each Keychain slot. Prompt cancellation MUST remain possible while a read holds the slot. Before a prompt, check the policy marker, the actual access control, the accessibility class and the synchronization attribute. The marker alone does not authorize a read. Compare the stored access control to a new one for the requested policy. Require `kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly` and synchronization off.

Bind the read to the persistent reference from the attribute check. Check the same reference and attributes with the returned data before copying any bytes to Pact. Reject missing attributes, a mismatch or an item that disappears during the read. Use a fresh `LAContext` with zero Touch ID reuse time. Invalidate the context when the read ends. A rollback anchor MUST NOT show a prompt.

For two auth-per-use keys, Pact accepts two system prompts in a row when the platform needs them. Each key keeps its own per-use ACL. Pact cannot promise one biometric prompt for two independent signatures. The Stage B spike measures the real number of prompts and the UX ([§18.2](#182-stage-b-one-vertical-scenario)). A reuse of an LAContext or of an authorization window MUST NOT weaken the per-use ACL of a key.

### 13.4. Data Protection

The private vault and the related files use `FileProtectionType.complete`: the files are not available during lock and boot. The ciphertext inbox is stored separately with the minimum sufficient availability. [FileProtectionType.complete][s-apple-complete].

The entitlement `com.apple.developer.default-data-protection` sets the default class of the application to Complete. The entitlements file `apps/ios/Pact/Pact.entitlements` sets it to `NSFileProtectionComplete`, and each configuration of the application target uses this file (`CODE_SIGN_ENTITLEMENTS`). Without the entitlement, the system gives Complete Until First User Authentication to a file that has no class of its own. [Data Protection entitlement][s-apple-default-dp], [Encrypting your app's files][s-apple-encrypting], [Data Protection classes][s-apple-dp-classes].

The default class is defense in depth, not the control of the vault:

- The rule of the first paragraph for the vault and the related files does not depend on the default class. The design of the vault states how each of its files gets the class Complete.
- A file that needs a weaker class, for example the ciphertext inbox, sets that class explicitly when the file is created. The change that adds such a file states the class and the reason in this section.
- Apple documents that a file without a specified class gets the default class. Apple does not state that the entitlement applies to a file that the Rust core creates with POSIX calls, or that it changes the class of a file or a directory that exists before an update. These two points are not verified on a device. The device tests of [§17.4](#174-device-tests) read the class of a new file.
- On the iOS 27 simulator, with the entitlement, a new file in `Application Support` has the class Complete Until First User Authentication. Thus a simulator does not show the default class. A simulator build puts the entitlement into the simulated entitlements of the executable.
- Two tests keep the setting. `tools/test_ios_entitlements.py` checks the entitlements file and the build setting of each configuration of the application target. On a simulator, `DataProtectionTests` in `apps/ios/PactTests` reads the simulated entitlements of the executable. On a device, the same test creates a new directory, then a file in it with Foundation and a file with a POSIX call, and it requires the class Complete for each. CI has no device, so CI does not check the class on a device.

File protection controls when a file is available on the device. It does not exclude the file from a backup. The system includes the contents of `Application Support` in regular backups, and it does not back up the temporary directory or the caches directory. [File system directories][s-apple-filesystem].

Pact sets `isExcludedFromBackup` on the vault directory and on each file in it: the database, the WAL, the journals, and the migration files. Temporary files with sensitive content stay in the temporary directory or in the vault directory. Apple states that some file operations reset this flag. For this reason, Pact sets the flag again after each migration and each time it creates a file, and a test inspects the content of a real backup after a storage migration. This rule is separate from the user export in [§11.6](#116-data-archive). [isExcludedFromBackup][s-apple-backup-flag].

On the notification that protected data will become unavailable, Pact closes the protected files and clears the open session. [Protected data notification][s-apple-protected-data].

A privacy overlay and a cancel of an operation are different actions. `scenePhase == inactive` can occur because of the application's own system biometric prompt. An unconditional cancel on each `inactive` can break normal authorization. Lifecycle tests verify this.

### 13.5. Process protection

The application target enables Enhanced Security (`ENABLE_ENHANCED_SECURITY = YES`) in the Debug and the Release configuration. `apps/ios/Pact/Pact.entitlements` is the entitlements file of both configurations. The [share extension](adr/0056-ios-share-extension.md) has its own file with the same keys. They are:

| Entitlement | Value | Effect |
| --- | --- | --- |
| `com.apple.security.hardened-process` | `true` | The process opts in to additional security checks |
| `com.apple.security.hardened-process.enhanced-security-version-string` | `"2"` | Version 2 of Enhanced Security; a value of 2 or greater turns on guard objects |
| `com.apple.security.hardened-process.platform-restrictions-string` | `"2"` | Additional checks of the dynamic loader and of Mach messages |
| `com.apple.security.hardened-process.dyld-ro` | `true` | The internal state of the platform is read-only memory |
| `com.apple.security.hardened-process.hardened-heap` | `true` | Additional hardening of the type-aware allocator |
| `com.apple.security.hardened-process.checked-allocations` | `true` | Hardware memory tagging (Memory Integrity Enforcement, MIE) |
| `com.apple.security.hardened-process.checked-allocations.enable-pure-data` | `true` | Tagging also of allocations that contain only data, such as byte buffers |

[Enhanced Security][s-apple-enhanced], [Entitlements][s-apple-hardened-entitlements].

The default value of the version string is the `*` wildcard. Pact pins it to `"2"`, so a change of the version is a specification change.

Soft mode (`com.apple.security.hardened-process.checked-allocations.soft-mode`) gives a simulated crash report in place of a stop of the process. Xcode adds this key by default when it enables memory tagging. Pact does not use soft mode in any configuration. A `com.apple.security.hardened-process` key that is not in the table, for example soft mode or `no-guard-objects`, MUST NOT be in the file. `tools/check_enhanced_security.py` refuses such a key, checks each key of the table, and checks the build settings of each configuration ([STATIC-ANALYSIS.md §5.6](STATIC-ANALYSIS.md#56-enhanced-security)).

Apple states hardware support of memory tagging on A19 and later and on M5 and later. On an earlier device, the memory tagging entitlements have no effect. The device tests of [§17.4](#174-device-tests) MUST run the application with enforcement on a device with A19 or later. A simulator does not confirm MIE. Memory tagging covers the heap of the system allocator. The Rust core MUST use the system allocator: a `#[global_allocator]` that does not tag memory removes this protection. Bits 56 to 59 of a pointer contain the tag. Code MUST NOT store data in these bits, and pointer arithmetic MUST keep them.

Pointer authentication (PAC) is not enabled: the application target sets `ENABLE_POINTER_AUTHENTICATION = NO`. With Enhanced Security, Xcode 27.2 builds the application for `arm64` and `arm64e`. A build test on 1 December 2026 gave this result: the prebuilt Rust library has only an `arm64` slice, the linker ignores it for the `arm64e` slice, and the link fails with undefined symbols of `pact_ffi`. The local Swift packages also build only for `arm64`, so the `arm64e` slice of the application does not find their modules. Thus the application has one `arm64` slice. PAC needs a Rust library for `arm64e`, and that is an open decision ([§19](#19-decisions-to-finalize-before-production)).

iOS 27 separately describes `arm64e.x1` and additional hardware checks. These capabilities do not automatically apply to each part of the Rust binary. The `arm64e.x1` slice needs an iPhone with A20 Pro or later, and Xcode warns when a target dependency does not enable it. Rust has no `arm64e.x1` target. The entitlement `com.apple.security.hardened-process.checked-allocations.enforce-checked-pointer-arithmetic-overflow` needs this slice, so Pact does not use it. [iOS 27 release notes][s-apple-ios27], [Rust platform support][s-rust-platforms].

The Rust target `arm64e-apple-ios` is Tier 3 and does not come with precompiled artifacts. A hardened build needs a check of the toolchain, the C ABI, and the dependencies. An Xcode flag does not rebuild a prebuilt Rust library with new properties. [Rust target][s-rust-arm64e].

### 13.6. Parser in a separate process

An Enhanced Security helper extension is suitable for parsing of untrusted capsules. It operates in a separate process with additional restrictions and shows no UI. [Helper extensions][s-apple-helper].

Pact decision: the helper does not get keys, the vault, or the ability to sign data. The primary process validates the returned IPC structures again. Cryptographic trust decisions stay in the Rust core.

If the decrypted payload goes to the helper for parsing, the plaintext is also in the helper memory during that time. Isolation decreases the privileges of the parser, but the lifetime of plaintext still needs control.

### 13.7. App Attest

App Attest attests a key of the application instance. Apple describes the validation of an attestation as a task of the app server. The validation itself is a local procedure: the certificate chain to the Apple App Attest root, the nonce, the key identifier, and the application identifier. [App Attest][s-apple-attest], [Validation][s-apple-attest-validate].

Pact has no server ([§1.4](#14-autonomy-no-backend-of-its-own)). App Attest is optional evidence. When a network is available, the device creates an attested key and attaches the attestation. The device of a contact verifies the attestation locally in the Rust core, as bounded evidence of the key bundle. This is an additional signal about the application instance. Enrollment is optional. Once a responder enrolls a key for a Stage B session, its response MUST include a valid proof. An error ends the session. Key attestation needs the Apple service: without a connection, `attestKey` returns the `serverUnavailable` error. An attested key does not survive a reinstall of the application, a device migration, or a restore. The validation also checks the counter, the `aaguid`, the credential identifier, and the `apple_validation_category_01` field. These facts limit the evidence, and they are the reason why it is optional. [attestKey][s-apple-attestkey].

The hash of the Pact bundle in the challenge/context binds the application statement to the bundle. It does not make App Attest a direct universal hardware attestation of each ML-KEM/ML-DSA key.

A failure of the Apple service MUST NOT automatically destroy offline trust that was established earlier. For an operation whose policy needs fresh online evidence, Pact shows that exactly this evidence is missing. Because no policy requires App Attest, a missing attestation does not by itself reduce the trust in a contact.

### 13.8. Screen and background

`sceneCaptureState` lets the application detect mirroring/recording. The screenshot notification arrives after the screenshot. This document does not claim a universal guaranteed block of all screenshots through a public API. [Capture state][s-apple-capture], [Screenshot notification][s-apple-screenshot].

Each screen of Pact shows sensitive data. For this reason the privacy cover is on the root view of each scene, not on separate screens. The cover is an opaque view above the content. It shows when one of these conditions is true:

- The scene phase is not `active`. The app switcher shows an inactive scene, and the system takes the snapshot for the app switcher when the scene goes to the background.
- `sceneCaptureState` is `active`: the screen is recorded, mirrored, or shared.
- `sceneCaptureState` is `unspecified` or a value that the application does not know. The decision fails closed.

The cover hides the content and disables interaction with it. VoiceOver reads only the cover of the root view. If capture starts or the capture state becomes unknown, the main application also locks its vault and cancels its prompts. The user must open the vault again after capture ends. The application also locks the vault when the user leaves its tab. The cover is on the root view only: it does not hide a presented view (a sheet, a full-screen cover, an alert, a dialog, a popover, or a menu) or the keyboard. A sheet or a full-screen cover that shows sensitive data has the privacy cover on its own root, for example the confirmation step of an approval ([DESIGN.md §5.2](DESIGN.md#52-review)). An alert, a confirmation dialog, a popover, or a menu shows no sensitive data, because the cover cannot hide it. Scene inactivity alone does not cancel an operation. It can occur during the system biometric prompt of Pact ([§13.4](#134-data-protection)). The cover does not stop a screenshot, because no public API does that. While the screen is mirrored, the cover also hides the content from a user who mirrors the screen to a larger display as an aid to vision.

The keyboard is not a view of Pact. Since iOS 17, the keyboard of the iPhone runs in its own process of the system ([Keep up with the keyboard][s-apple-keyboard-process]). Thus the privacy cover cannot hide it, not even on the root of a sheet. Apple documents no window level of the keyboard ([UIWindow.Level][s-apple-window-level]), so a cover window above the keyboard depends on behavior that Apple does not document. Pact does not use such a window. Each text field of Pact takes sensitive data, so each text field uses the `sensitiveTextEntry()` modifier of `PactDesign`:

- Under each condition of the privacy cover, the field removes its focus, and the system dismisses the keyboard ([FocusState][s-apple-focusstate]). This includes the time when Control Center or Notification Center is open, because the scene is then inactive. While a condition is true, the field is disabled. The modifier does not give the focus back after the condition ends.
- Autocorrection is off. Thus the default spell checking is also off ([spellCheckingType][s-apple-spellchecking]).
- Writing Tools are off ([writingToolsBehavior][s-apple-writing-tools]).

Pact uses no `searchable` field and no text field in an alert, because the system makes these fields and the modifier cannot apply to them. A change of this rule is a specification change.

These rules do not cover all paths:

- A screen recording or a mirroring shows the keyboard, with each key that the user presses, until the keyboard closes. The system reports a capture after the capture starts, and it dismisses the keyboard with an animation. Thus the keyboard can show for a short time after a capture starts.
- Apple does not document whether the snapshot for the app switcher shows the keyboard. A device test MUST confirm that the snapshot for the app switcher shows no keyboard ([§17.4](#174-device-tests)).
- Inline predictions stay at the system default. SwiftUI has no modifier for them, and the UIKit trait `inlinePredictionType` needs a UIKit text field, which the UIKit rule of [PLATFORM-STACK.md §4.4](PLATFORM-STACK.md#44-ui-and-design) does not permit. Apple states that the keyboard makes them on the device from the context of the focused text field only ([Keep up with the keyboard][s-apple-keyboard-process]).
- The system edit menu of a field stays. The user can copy the text to the pasteboard, and other items of the menu, for example Share or Translate, can send the selected text out of Pact. Each of these is an explicit action of the user. The removal of these items is open ([PLATFORM-STACK.md §6](PLATFORM-STACK.md#6-open-items)).
- The words that the system keyboard learns, and dictation, are services of the system. Apple does not document which words the keyboard learns from a field without autocorrection. Pact does not control where the system keeps or sends this data, and Pact does not claim that the keyboard keeps no word of a field.
- A third-party keyboard gets each key that the user types. It cannot type into a secure text field ([custom keyboards][s-apple-custom-keyboard]). Pact rejects all third-party keyboards with `application(_:shouldAllowExtensionPointIdentifier:)` ([extension point][s-apple-extension-point]), so each field uses a keyboard of the system. A user who needs a third-party keyboard for a language or for accessibility cannot use it in Pact.
- A screenshot, a hardware keyboard, and a camera outside the device are not covered.

A request term, an amount, or a payment detail is data that the user must read and check ([§16.7](#167-accessibility-and-error-prevention)). Thus its field is a `TextField`, not a `SecureField`. A `SecureField` hides its text, its text cannot be cut or copied, and iOS hides its dots in a screenshot ([SecureField][s-apple-securefield]). In debug and trial builds, the user types one secret: the recovery key of an archive ([ADR-043](adr/0043-trial-data-recovery.md)). Its field is a `SecureField` that also uses `sensitiveTextEntry()`. A release build has no secret that the user types.

Pact does not put secrets on the clipboard without an explicit action. It does not publish approval details in notifications, Spotlight, or widgets. [§16.3](#163-notifications-widgets-and-shortcuts) has the full rule for the two platforms.

Pact has no server that can call APNs. A remote push on iOS comes only from a CloudKit subscription, which the user turns on ([§16.3](#163-notifications-widgets-and-shortcuts)). Background execution on iOS does not give timely delivery. Lifecycle tests verify how a Bluetooth LE transfer behaves when the application is in the background.

## 14. Android 17: native implementation

### 14.1. Hardware ML-DSA

`AndroidKeyStore` supports ML-DSA-65 and ML-DSA-87 on devices with **TEE KeyMint version 5 or higher**. The preliminary indicator is `FEATURE_HARDWARE_KEYSTORE >= 500`. The family name `ML-DSA` selects 65, so the Pact profile MUST explicitly request 87. [KeyGenParameterSpec][s-android-keygen].

After the preliminary check, Pact needs key creation with the exact restrictions, a trial operation, and a check of `KeyInfo.getSecurityLevel()`. A failure of this configuration does not permit a hidden software replacement.

StrongBox does not mean universal PQC support. A configuration with P-256/AES in StrongBox and ML-DSA in the TEE is possible. The level is stated for each key. [Android Keystore][s-android-keystore].

### 14.2. KEM and HPKE

The presence of `android.crypto.hpke` does not guarantee post-quantum HPKE: the current `KemParameterSpec` documentation states the `DHKEM_X25519_HKDF_SHA256` implementation. For this reason, a portable X-Wing provider in Rust is necessary until a suitable native API is confirmed. The X-Wing decryption key is a portable software key. Keystore protects its seed at rest ([CRYPTOGRAPHY.md §4.3](CRYPTOGRAPHY.md#43-hardware-and-software-parts)). [KemParameterSpec][s-android-hpke].

The reviewed public APIs do not confirm universal hardware ML-KEM in Android 17. In this design, it is a capability that can be added after verification, not a mandatory property of each phone.

A software KEM stays post-quantum by the selected algorithm, but its private key is in application memory during use. Hardware encryption at rest decreases the risk of file theft. It does not make this key non-exportable inside the process.

### 14.3. Authorization of each operation

The approval key uses suitable restrictions:

- `setUserAuthenticationRequired(true)`;
- `setUserAuthenticationParameters(0, ...)` for auth-per-use, with a biometric or the device credential;
- `BiometricPrompt.CryptoObject` with the specific permitted operation;
- `setUnlockedDeviceRequired(true)` as an additional condition;
- an explicitly selected behavior on lock removal;
- `setInvalidatedByBiometricEnrollment(false)`, so that a biometric change does not destroy the keys. The instrumented test `WrappingKeyInfoDeviceTest` creates a vault wrapping key with the production key spec and reads its `KeyInfo`. It confirms that this flag is false, that each use needs authentication with a strong biometric or the device credential, and that the key needs an unlocked device. When the key is in the TEE or StrongBox, the test also confirms that the secure hardware enforces the authentication. An emulator has no secure hardware, so it skips that part. The test does not enroll a biometric. The manual device test of [§17.4.1](#1741-android-biometric-enrollment-and-the-vault-wrapping-key) checks the behavior after a real enrollment.

The approval keys and the management keys both use these restrictions. Each use needs the presence of the user. The optional biometric approval key of [ADR-054](adr/0054-biometric-approval-key.md) is different: it accepts only a strong biometric, and `setInvalidatedByBiometricEnrollment(true)` ends it after a new enrollment. The AES-256-GCM key that wraps the vault DEK uses them too, in StrongBox when the device has it, otherwise in the TEE. The wrapped DEK is a file in `noBackupFilesDir` ([§14.8](#148-backup-and-transfer-to-ios), [§15.2](#152-native-interfaces)). The file format and its AEAD associated data, which binds the item and the policy, are local to the adapter: no other device reads them, so they are not a protocol format.

Before each wrap or unwrap, the Android adapter MUST check the exact key with `KeyInfo`. The key MUST be in StrongBox or the TEE, require an unlocked device, and require hardware-enforced authentication for each use with the configured authenticators. A failed check stops the operation before cipher initialization, a prompt, or a file write. A rejected open preserves the stored item. If an adapter reports success with software protection, Rust rejects it and reports any error from cleanup.

The two slots of the vault [rollback anchor](VAULT-AND-ARCHIVE.md#rollback-anchor) use an AES-256-GCM key with `setUnlockedDeviceRequired(true)` and without user authentication, in StrongBox or the TEE. The adapter checks this exact key with `KeyInfo` and shows no prompt. Each protect creates a new key, and each delete destroys it, so a restored older file of a slot fails authentication.

Protect MUST start with an empty slot. If a write fails after rename, remove the new file and sync its directory before deleting the new wrapping key. If removal or sync fails, keep the key and report the cleanup error. A retry of deletion MUST sync the directory even if the file is already absent. A slot with only a file or only a key fails the inventory check. Protect MUST NOT overwrite it.

Map a Keystore or cipher failure that requires user authentication to `Locked`. Other provider failures return `StorageFailure`. Only a typed error may cross the native callback boundary. Do not forward a native exception message or cause.

The result of the system check is not stored as a general `isAuthenticated = true` that permits signing of arbitrary future data. [Biometric auth][s-android-biometric], [KeyGenParameterSpec.Builder][s-android-keygen-builder].

The system prompt MUST start only on a resumed activity. The activity is the prompt host from `onResume` to `onPause`. A paused activity can be partly covered by a window of a different application, so it starts no prompt. The adapter reads the host before it starts a prompt, and again on the main thread immediately before the start. It does not read the host while the prompt shows. At API level 37 the system prompt is a SystemUI window, also for the device credential, so the prompt of Pact does not pause the activity of Pact. A unit test checks the host at each lifecycle step.

One `CryptoObject` SHOULD NOT be treated as a permission for two independent keys at the same time. If the two parts of the hybrid signature need auth-per-use, Pact MUST verify the possibility and the number of system confirmations on a real device. Pact accepts two system prompts in a row when the platform needs them. Each key keeps its own per-use ACL. The application does not weaken the ACL for convenience without a change of the agreed policy. The Stage B spike measures the UX ([§18.2](#182-stage-b-one-vertical-scenario)).

`setMaxUsageCount()` has hardware enforcement only with the related device capabilities. It is not a universal hardware counter for the full Pact database. [KeyGenParameterSpec.Builder][s-android-keygen-builder].

### 14.4. Protected Confirmation

Protected Confirmation is optional on the devices that support it. The result shows the extra proof. Enrollment is optional. Once a responder enrolls a key for a Stage B session, its response MUST include a valid proof. An error ends the session.

On a supported device, a separate key with `setUserConfirmationRequired(true)` can sign the **system CBOR `dataThatWasConfirmed`** that is returned after confirmation. It is not intended to sign an arbitrary Pact `ToBeSigned`. `extraData` is not shown to the person. The verifier MUST match the critical fields against the `promptText` that was really shown. [Protected Confirmation][s-android-confirmation].

**Key registration.** The confirmation key belongs to one responder device. The Android procedure enrolls the key and its attestation certificate with the relying party before the first transaction. In Pact, the relying party is the contact that verifies the proof. Candidate: the public confirmation key is an optional field of the key bundle core. Thus `device_bundle_hash` covers the key, and the contact pins it during pairing or device admission ([CRYPTOGRAPHY.md §6](CRYPTOGRAPHY.md#6-key-bundle)). The key attestation is external evidence of the bundle. A change of the confirmation key is a key rotation and creates a new bundle.

Android generates a separate confirmation key with the contact’s fresh, one-use nonce as the attestation challenge. Pin the verified key to the device and epoch before accepting its first proof. The [Stage B verifier](../tools/compatibility/approval-exchange/ATTESTATION.md) requires the Google root, current revocation data, hardware restrictions, locked verified boot and independent application identity. Missing data cannot establish trusted display.

Proposed integration on the responder device:

1. Create a short, unambiguous text from the immutable intent and the selected decision. The text for an approval and the text for a decline are different.
2. Put the v1 domain `Pact/ProtectedConfirmation/1`, the request hash, the challenge and the decision into `extraData`.
3. Get the system blob and the signature of the registered confirmation key.
4. Include the hash of the full `TrustedConfirmationProof` in the ordinary hybrid-signed Pact response. The proof itself goes with the response as bounded evidence.

The verifier of the response does these checks:

1. The hash of the received proof is the hash in the response.
2. The confirmation key is the key that is registered in the pinned bundle of `responder_device_id` at `responder_device_epoch`.
3. The key attestation, `TRUSTED_CONFIRMATION_REQUIRED`, the signature, and freshness are valid.
4. The shown text agrees with the intent and with the decision.
5. Decode `extraData` from the signed system CBOR. Require the exact ASCII bytes of `Pact/ProtectedConfirmation/1`, SHA-512 of the original request signing input, the challenge of that request and the signed response decision. Reject a missing, duplicate or different field. Derive the expected request values from local pending state. Matching display text alone cannot bind a proof to an operation.

Check 2 is necessary because the hash of the proof in the response shows only that the responder device signed a response with that hash. Without the registration check, a proof from a different supported phone passes the attestation, signature, and text checks. Check 5 is necessary because the request hash and the challenge are the same for an approval and for a decline. A proof that fails a check does not satisfy a policy that requires trusted display.

The proof is created before the response. It binds the original request and the decision, not the response hash to itself. The system blob is verified in its original bytes, without re-encoding as Pact CBOR. The Android v1 verifier accepts one definite map with one `prompt` text string and one `extra` byte string in either order. Reject unknown or duplicate keys and trailing data. Reject a blob over 4096 bytes, extra data over 256 bytes or a DER signature over 72 bytes. Compare both fields with the values that Rust derives locally. Verify SHA-256 with ECDSA P-256 over the exact blob.

ML-DSA support for the confirmation key cannot be assumed. If the proof uses P-256, it is additional **classical** evidence of trusted display. The hybrid signature of the response does not make the original attestation chain and the UI proof a separate post-quantum hardware guarantee.

If the full critical terms do not fit into the trusted prompt, Pact cannot claim that the user confirmed all of them. The policy selects a different scenario or refuses this confirmation level.

Few devices support Protected Confirmation, and no source lists them. An AOSP change once deprecated the API "given the lack of devices supporting the feature", and a later change reverted it ([technology review, part 3](research/2026-11-30-technology-review.md#334-android-protected-confirmation)). Thus no default policy requires the proof, and the support check of the device reports no support when `ConfirmationPrompt.isSupported()` fails or is missing, without a change of the rest of the report (`protectedConfirmationSupported` in `:core:platform`). A deprecation or a removal of the API removes the optional proof only: it changes no other result, and a responder that cannot show the prompt does not enroll a confirmation key.

### 14.5. Verification of hardware attestation

The verifier checks the challenge binding, the chain to a permitted root, certificate revocation, the real key parameters, the security level, the boot state, and the application binding. A check on the same possibly compromised device is not independent proof. [Key attestation][s-android-attestation].

Android sets the attestation challenge when the key is generated. A long-term key is generated during setup, before a contact exists, so its attestation is not fresh for a contact. During pairing, the device generates a separate attested key with a challenge that is derived from the nonce of the contact. Its attestation shows the state of the device and the application binding at the time of pairing. It does not attest the long-term keys again.

It is not permitted to search for the attestation extension unconditionally only in the leaf certificate: the current recommendations require the first trusted occurrence on the walk from the root. ASN.1 and CBOR parsers have strict limits.

The root version and the chain algorithms are evaluated separately. An ML-DSA application key does not make a classical attestation chain post-quantum. Since 2026-02-01 there are two trust anchors: the earlier RSA root and a new ECDSA P-384 root. Devices that launch with Android 16 use Remote Key Provisioning only, with short-lived certificates. Thus the check of stored evidence for an offline contact needs a rule for certificates that are no longer valid. This rule stays open ([§19](#19-decisions-to-finalize-before-production)).

The device of the contact does this verification in the Rust core. It gets the certificate revocation data when a network is available, and it stores the data with its date. On Android, the owner permits the `INTERNET` permission in a release build only for this download ([PLATFORM-STACK.md §6](PLATFORM-STACK.md#6-open-items)). This request goes to an endpoint of the platform vendor. It discloses the network address of the device, and the endpoint can be blocked ([§16.2](#162-metadata)).

For an offline contact, a check of evidence that was stored earlier is possible. How current it is and whether revocation data is available MUST be visible.

### 14.6. Play Integrity

Play Integrity is not used in the first version. In the documented flow, the backend of the application sends the encrypted verdict to a Google Play server, which decrypts and verifies it. Pact has no backend ([§1.4](#14-autonomy-no-backend-of-its-own)). A verdict that a device reports about itself is not independent evidence for a contact. [Play Integrity][s-android-integrity], [Classic request][s-android-integrity-classic].

The Android evidence about a key is hardware key attestation, which the device of the contact verifies ([§14.5](#145-verification-of-hardware-attestation)).

Pact does not add a server in a later version ([§1.4](#14-autonomy-no-backend-of-its-own)). Thus the server flow of Play Integrity stays out of scope.

### 14.7. CE, DE, and lock

Credential-encrypted storage becomes available after the first unlock and stays available until a restart. An ordinary screen relock does not make it equivalent to iOS Complete Protection. For this reason, Pact closes its own vault and clears the DEK on session lock. [Direct Boot][s-android-directboot].

Device-encrypted storage, if it is necessary at all, contains only minimal delivery data. It contains no plaintext requests, private keys, or one-time materials.

### 14.8. Backup and transfer to iOS

The current Android rules have separate directions:

- `cloud-backup`;
- `device-transfer`;
- `cross-platform-transfer platform="ios"`.

These directions are independent. A missing section can enable data transfer by default. Pact excludes sensitive state from each direction and uses `noBackupFilesDir` for non-portable data. OEM transfers are verified separately. The `cross-platform-transfer` element starts with API level 36.1. [Auto Backup][s-android-backup].

The official system transfer between Android and iOS does not give the right to restore an old device as the same valid cryptographic identity. A user import goes through the process in [§11](#11-devices-revocation-and-recovery).

### 14.9. Screen, overlay, and accessibility

The application has one activity, and each of its screens shows sensitive data. For this reason the activity sets the protection on its window before the window shows content, not on separate screens:

- `FLAG_SECURE` keeps the window out of screenshots, screen recordings, the thumbnail of the recent apps, and displays that are not secure.
- `setHideOverlayWindows(true)` hides the application overlay windows of other applications while the window is visible. System windows and the overlays of accessibility services stay visible. The manifest declares the `HIDE_OVERLAY_WINDOWS` permission. Its protection level is "normal", so the system grants it at installation, and it gives no access to data. Without the permission the call throws an exception: the activity stops and does not show content without the protection.
- `filterTouchesWhenObscured` on the decor view makes the system drop a touch that arrives while a window of a different application covers the window of Pact. It covers a window that `setHideOverlayWindows` does not hide.
- `setAccessibilityDataSensitive(ACCESSIBILITY_DATA_SENSITIVE_YES)` on the decor view of the window makes each view of the window sensitive, unless the view sets a value of its own. The system then permits interactions with these views only from an accessibility service that declares the property `isAccessibilityTool`. In the Android 17 runtime, a service without the property gets no root node of the window. The system refuses an accessibility action of that service on a view, and it drops a touch that the service injects into a view. [Sensitive accessibility data][s-android-a11y-sensitive].
- `TextClassifier.NO_OP` as the text classifier of the context keeps text in Pact when the user selects a part of it. Without this value, Compose gives the full text around the selection to the text classifier service of the system.

A Compose `Dialog` or `Popup` has its own window, and the values of the activity window reach it only in part. Compose UI 1.13.0 sets one of them, `FLAG_SECURE`: the default `SecureFlagPolicy.Inherit` copies the flag from the window of the parent view, and some dialogs of Pact set `SecureFlagPolicy.SecureOn`. Pact does not use `SecureFlagPolicy.SecureOff`. Compose does not copy the values of the overlays, the touches, and the accessibility data. The text classifier belongs to the context, which the windows of the activity share.

Pact shows dialogs, for example to confirm a signature, the end of a session, or a change of the vault. It also shows one modal bottom sheet, with the fingerprint of a device in large rows. Its only menu is the access filter of the Android contact list. That menu shows only fixed texts and starts no action on sensitive data, so its window has only `FLAG_SECURE`. The content of a dialog and of the sheet calls `ProtectDialogWindow` of the design system, which sets all these values for its window. The separate Stage B application in `exchange/` has its own function for the values of the window and of the decor view. A dialog that shows sensitive data, or that starts an action on it, MUST call this function. A change that adds a `Popup` with such content MUST set the values on the window or on the root view of that `Popup`.

Two dialogs do not call the function: the notice in `MainActivity` that Pact did not open a received item, and the question in the practice that asks which row is different. They show only fixed texts, and they have only `FLAG_SECURE`. The unit tests `JournalSettingsTest` and `VaultSettingsTest` for two dialogs, and `FingerprintSheetTest` for the sheet, do not read the value of `setHideOverlayWindows`. No test finds a new dialog that does not call the function.

Compose UI 1.13.0 decides the sensitivity of an accessibility event and of an accessibility node from the semantics property `isSensitiveData` of the node, not from the view. Without the property, Compose does not hide the events of the node, or the node, from a service that is not an accessibility tool. Compose reads the property from the node itself, not from its parent and not from the nodes that it merges. Thus each semantics node that shows the terms of a request, a fact of a result, the data of a contact, or the data of the vault MUST set `isSensitiveData`: each text node, and the node that merges them. This rule applies to a shared component and to a screen that shows such data with its own nodes. The data of the vault are the key generation, the label, and the selected state of a name. The names of the list are fixed texts. The design system has the modifier `sensitiveData` for this purpose. A node without the property stays readable for a service that is not an accessibility tool: the about screens and the fixed texts of the vault screen do not set it. The instrumented test `AccessibilityRestrictionDeviceTest` uses an automation service that is not an accessibility tool. On an Android 17 emulator it proves three statements: the service gets no root node of the window, the system refuses its accessibility action, and Compose hides a merging node with the property. It also proves that an accessibility tool gets the root node and the text of a sensitive node. No device test proves the statements about an injected touch and about accessibility events: they are from the classes of the Android 17 runtime and of Compose UI 1.13.0.

These are different mechanisms. They protect the window. [§16.3](#163-notifications-widgets-and-shortcuts) has the rule for the system interfaces outside the window. The mechanisms do not protect against an external camera or a fully compromised OS. [Secure activities][s-android-screen].

In debug builds, the activity also detects a screenshot and a screen recording. Each of them ends the trial session ([ADR-038](adr/0038-candidate-decisions-and-trial-path.md#candidate-exception-background-entry-of-the-trial-session)). A release build has no trial session and does not use this detection.

Accessibility is not disabled fully for a formal "hardening": a user of assistive technologies also must verify the amount and the addressee. The screen protection does not disable accessibility tools. A tool that reads the accessibility node tree, such as TalkBack, works. A service that is not an accessibility tool, for example an automation application or a password manager, is restricted: the system refuses its accessibility actions and its injected touches on the views of Pact, and Compose hides the sensitive nodes from it. A user who uses such a service as an assistive technology loses this access. The restriction has limits. The service declares the property `isAccessibilityTool` itself, so a malicious service can declare it. A service without the property can still do a global action, such as Back or Home. It gets no root node of the window, but it can get an accessibility event of a node that does not set `isSensitiveData`, and it can read that node from the event. Thus the restriction decreases the risk of a service that reads the screen or acts for the user, and does not remove it. A screenshot that an accessibility service takes does not include the secure window, so a service that reads the pixels of the screen does not see Pact. The policy and the tests take into account the risk of specific environment capabilities.

### 14.10. Parser and MTE

Untrusted parsing can move to a non-exported service with `isolatedProcess="true"`. The service does not get the vault or cryptographic handles. IPC messages are limited by schema and size. [Service manifest][s-android-service].

Pact uses MTE on a device that runs with MTE enabled (the `Features` line of `/proc/cpuinfo` contains `mte`). The `<application>` element of the manifest sets `android:memtagMode="sync"`, so each process of the application uses MTE on such a device. The setting is the same in the debug build and in the release build. A device without MTE, or a device that has MTE turned off, ignores the attribute. Some devices with MTE hardware turn MTE on only in the developer options. [Android MTE][s-android-mte].

Pact decision: the release build uses `sync`, not `async`. In `sync`, the processor stops the process at the load or the store that has a tag mismatch, with the faulting address. In `async`, the process continues until the next kernel entry, so a write with a bad tag can complete before the stop. Pact parses untrusted input, and its native work for each operation is small, so the higher cost of `sync` is acceptable. If device measurements show an unacceptable cost, a change to `async` is a specification change.

MTE does not cover each memory error of the Rust core:

- MTE tags the native heap of the system allocator. The Rust core and JNA allocate through `malloc`, so their heap allocations are tagged. Memory that a library maps itself, for example with `mmap`, is not tagged. The Rust core MUST use the system allocator: a `#[global_allocator]` that does not tag memory removes this protection.
- The stack is not tagged. Stack tagging needs a build with `-fsanitize=memtag`, and Android documents such a build for debugging only. The Rust core is not built with this instrumentation.
- A tag covers a granule of 16 bytes. An access past the end of an allocation, but inside the same granule, is not detected.
- MTE detects a tag mismatch with a probability: there are 16 tag values, so a corrupt pointer can have the correct tag by chance.
- MTE does not detect a logic error in safe Rust, or a secret that stays in memory after use ([§15.7](#157-memory)).

The device tests of [§17.4](#174-device-tests) MUST run the application, the Rust core, and JNA in `sync` mode on a device that runs with MTE enabled, and MUST first confirm `mte` in `/proc/cpuinfo`. A simulator, an emulator, or a Robolectric test does not confirm MTE.

### 14.11. Delivery and compatibility

Android 17 / API 37 introduces APK Signature Scheme v3.2 with a hybrid classical and PQ signature. The key configuration and the signing lineage are verified as part of the release process. This protects application delivery. It is separate from the signature of Pact requests. [APK v3.2][s-android-apk].

All native `.so` files, with Rust and transitive libraries, are verified for the 16 KB page size and correct alignment. A Kotlin-only smoke test does not confirm this compatibility. NDK r28 and later align to 16 KB by default. Google Play refuses updates that are not compatible from 2027-02-01. [16 KB pages][s-android-pages].

## 15. The Rust, Swift, and Kotlin boundary

### 15.1. High-level API

Proposed application interface:

```text
initialize_device(configuration) -> InitializationResult
begin_pairing(mode) -> PairingSession
accept_pairing_material(session_id, bytes) -> PairingProgress
prepare_intent(contact_id, typed_intent) -> PreparedIntent
start_request(prepared_intent_id) -> RequestHandle
inspect_capsule(bytes) -> IncomingResult
prepare_approval(request_handle) -> PreparedApproval
approve(prepared_operation_id, decision) -> CommittedResult
cancel(operation_id) -> CancellationResult
lock_session(reason) -> LockResult
apply_trust_event(bytes) -> TrustTransition
export_archive(options) -> ExportResult
begin_recovery(proposal) -> RecoverySession    # later version (§11.7)
```

The order of calls for an incoming request is the same on iOS and Android: `inspect_capsule`, then `prepare_approval`, then the native review screen, then `approve`. `prepare_approval` returns the immutable terms and the permitted decisions before the user selects a decision. `approve` receives the selected decision. Rust checks that the request permits this decision, puts it into the immutable response, and only then starts the key operations.

The UI does not get a public universal method `sign(arbitrary_bytes)`. The internal provider works with bytes when necessary, but it is called only after a permitted state transition and with the assigned key usage.

The optional recovery, quorum, and export functions can connect later. They do not extend the permissions of the base API without a check.

### 15.2. Native interfaces

| Interface | Returns |
| --- | --- |
| `PlatformKeyProvider` | Opaque key handles, public keys, operation results |
| `UserAuthorizationProvider` | Completion of a specific system operation |
| `PlatformSecureStorage` | Access to the selected system protection of secrets |
| `LifecycleProvider` | Events of lock and protected data availability |
| `ClockProvider` | Monotonic time and, separately, UTC |
| `EntropyProvider` | Random bytes or an explicit error |
| `TransportProvider` | Delivery of ciphertext without trust in its content |
| `AttestationProvider` | Bounded evidence with a challenge binding |

A native callback receives the operation ID, the session generation, the required key handle, the purpose, and the exact hash of the object. The native adapter does not select the meaning of the action.

For a signature, the provider also receives the exact immutable `ToBeSigned` bytes or a handle to the related buffer. The hash in the token binds the callback to the operation. It **does not replace** the message to sign.

`PlatformSecureStorage` has four operations on a closed set of items (two vault DEK slots, two X-Wing recipient seed slots, two rollback anchor slots, and a separate probe item). It is the first interface that crosses the FFI, as the callback interface `SecureStorageProvider`:

- `contains(item)` reports occupancy without opening a secret.

- `protect(item, policy, secret)` keeps the secret with the access policy and returns the protection level that the platform reports. It does not replace an item that exists.
- `open(item, policy)` returns the secret, or "missing" when no item exists, so a loss of state is visible to Rust ([§10.2](#102-vault-design)). A stored policy that is not the requested policy is a rejection. The adapter checks it before any prompt.
- `delete(item)` removes the item and, on Android, its key.

A call can wait on the system prompt. On Android, a prompt that gets no answer in 120 seconds is a cancellation, and the adapter serializes the calls for one item. On iOS, the adapter interrupts the Keychain prompt by invalidating its authentication context. UniFFI cannot stop a synchronous call. The wrapper and Rust enforce cancellation ([§15.4](#154-asynchrony-and-cancellation)).

The policy of each item is fixed. A vault DEK and a recipient seed need user presence at each use ([§13.3](#133-keychain-and-biometrics), [§14.3](#143-authorization-of-each-operation)). A rollback anchor needs only an unlocked device and shows no prompt. Rust rejects a different policy for an item as an unsupported capability before it calls the adapter. The adapters reject a policy that they do not support and a stored item with a different policy. Rust rejects software-only protection and applies the limit of [CRYPTOGRAPHY.md §5.3](CRYPTOGRAPHY.md#53-limits-of-the-first-version) to an opened secret. `CheckedStorage` and `probe` in `pact-crypto` apply these checks. The vault receives and keeps only `CheckedStorage`, so the vault code has no reference to the adapter that skips the checks. The exported call `probe_secure_storage` checks the adapter with a fixed public value. No exported call gives a secret to the UI. The storage callback uses the bounded transfer in [§15.3](#153-uniffi).

### 15.3. UniFFI

UniFFI is a reasonable candidate to generate Swift/Kotlin bindings and to map Rust async to native async/suspend APIs. But it does not give automatic cancellation: the library needs a separate mechanism. [UniFFI futures][s-uniffi].

The default Kotlin integration uses JNA. Take this into account for packaging and dependency analysis. UniFFI 0.33.0 adds an experimental JNI-based Kotlin generator, which is not the default. "UniFFI" does not mean an automatic AAR pipeline. [UniFFI Gradle][s-uniffi-gradle], [UniFFI changelog][s-uniffi-changelog].

The binding generator is fixed together with its version. A small manual C ABI is permitted if it is simpler for the security review. In that case, buffer ownership, lifetimes, errors, and threads are specified manually.

`SecureStorageProvider` and `VaultFilesProvider` MUST be callback interfaces. Rust calls the native providers. UniFFI MUST NOT export Rust methods or object clone and free functions for either provider. The vault controller owns the file callback and calls it to protect the database and its sidecar files.

#### Secure storage transfer

Each slot holds exactly the length of its item: 32 bytes for a DEK, a recipient seed and the probe, and 72 bytes for a [rollback anchor](VAULT-AND-ARCHIVE.md#rollback-anchor). Rust sets the length of each transfer from the typed item. The native side never chooses it. The export `secret_item_lengths` gives the length of each item. The Swift adapter reads it there. If that read fails, the item has no length, and each use of the item fails as an internal failure. The Kotlin adapter keeps a copy, because its JVM unit tests cannot load the Rust library, and a device test compares the copy with the export. UniFFI MUST NOT serialize a slot secret or a pointer. Rust gives a synchronous protect or open callback a unique nonzero transfer number. It is valid only on the calling thread during that callback. A thread can have only one active transfer. The counter MUST NOT wrap. No lock or mutable borrow remains held across a prompt.

- Protect calls `pact_slot_read_v1` once to copy the secret into a native buffer before protection.
- Open calls `pact_slot_write_v1` once to supply the authenticated secret. A missing item returns false without a transfer.
- Each C call receives the number, a pointer and a byte count. Check the number, direction, non-null pointer and the exact length of the item of the transfer before copying. Reject a repeated transfer or a result inconsistent with the copy. The caller MUST provide a live, separate allocation of that length with exclusive write access for read, or stable read access for write. Rust never retains the native pointer. Status 0 means success, 1 means storage failure and 2 means internal failure.
- Rust uses `SecretBytes` for transfer storage. Revoke the number and drop unclaimed bytes when the callback returns, fails or unwinds. The vault checks the session again before accepting the result. Native adapters clear the temporary buffers they control on every exit. A platform may allocate or copy a value internally before the adapter can check its length. The limits of [§15.7](#157-memory) apply.
- A Swift adapter MUST NOT keep the `Data` of `protect` after the call, and `open` MUST return a new `Data` that nothing else references. `Data` is copy-on-write: with a second reference, `resetBytes` clears a new copy and the shared bytes stay.
- Pact does not clear these copies: the `NSData` and `CFData` copies of the Keychain (the value of `SecItemAdd` and the result of `SecItemCopyMatching`), the intermediate buffers of the Android Keystore cipher, and the wrapped bytes of the secret file and their read buffers.
- The Kotlin adapter finds the two C functions by name when it runs. A missing library or symbol is `InternalFailure`. The build of each Android library and of each iOS slice fails if the library does not export `pact_slot_read_v1` and `pact_slot_write_v1`.

### 15.4. Asynchrony and cancellation

Each operation has:

```text
OperationToken {
    operation_id
    session_generation
    device_epoch
    policy_version
    immutable_payload_hash
    cancellation_generation
}
```

After each asynchronous return, Rust checks the token again. The final commit does the same check atomically with the state change.

A Rust mutex is not held during the wait for Face ID, BiometricPrompt, or the UI. SwiftUI works through the MainActor. Compose works through the correct main dispatcher. An FFI generator does not prove correct actor isolation and `Sendable` by itself.

On iOS, the Swift caller MUST suspend while a dedicated serial dispatch queue runs each vault action or storage probe. The complete synchronous callback stays on the same worker. Core information uses a separate queue. A cancelled task MUST NOT start queued work or accept a late result.

Each probe has a separate storage session. Task cancellation interrupts its active authorization. Manual lock, background entry and loss of protected data cancel outstanding probes and lock the vault. Neither cancellation nor vault lock waits for the authorization queue. After cancellation, the Keychain adapter still permits deletion of the public probe item so that Rust can finish cleanup. It refuses further reads.

A cancel means that further acceptance and release of the result are prohibited. It does not erase a signature that is already calculated and does not return used one-time material.

### 15.5. UI model

`PreparedApproval` contains the immutable typed model, the permitted decisions, the required policy, and the token. This token binds the review model to the request hash. After `approve`, the signing callbacks receive a token whose `immutable_payload_hash` is the hash of the response `ToBeSigned`, which contains the decision. The native screen shows this model without a second pass of business parsing.

Example fields of the model:

- who requested the approval, from which device, and the trust state of that contact ([DESIGN.md §3.2](DESIGN.md#32-trust-states));
- on whose behalf the request is claimed;
- what exactly is confirmed;
- the amount, the currency, and the full payment details;
- the deadline and the key status;
- the explicit consequences of the button;
- the available authorization methods;
- a warning that the data is not fully current, if it is material;
- whether the user committed an approval before, which selects the full or the short transferability explanation ([DESIGN.md §5.2.1](DESIGN.md#521-transferability-explanation)).

A button press passes only the ID of the prepared operation and the selected permitted decision. It does not rebuild the payload from editable text fields.

The crate `pact-protocol` has a candidate of this model. Its rules:

- The model has eight intent types: `contact_check`, which has no terms, `claim_confirmation` of a payment request, `action_approval`, `device_admission`, `device_revocation`, `call_check`, `details_confirmation` and `payment_opinion`. The trial applications do not offer `call_check`. An action has its kind (collect a child or hand over keys), the subject, the place and the UTC minute. A device proposal has the device identifier and the bundle hash. A claim has the amount, the payee name, the payment details, and the purpose. A confirmation of new details has a phone number or a bank account. An opinion on a payment has the terms of a claim and the words of the sender about who asks for the money.
- The decisions are a closed set: approve and decline. A request permits a set that is not empty and has each decision at most once. The decision bar shows the approve decision first. Rust rejects a selected decision that the request does not permit, and the ID of a different operation.
- The authorization methods are the number of system prompts of a decision: 1 or 2 ([DESIGN.md §5.2.3](DESIGN.md#523-system-authorization-prompts)).
- A critical text field has a visible character, has at most 4 KiB, and has no control character, no line or paragraph separator, no invisible character, and no code point without an assigned character. The invisible characters are the format characters (general category Cf, which includes the bidi formatting characters) and the default ignorable characters of Unicode 17.0, such as U+200B, U+FEFF, U+3164, the variation selectors, and the tag characters. Thus an emoji with a variation selector is rejected. U+200C ZERO WIDTH NON-JOINER and U+200D ZERO WIDTH JOINER are permitted, because some scripts need them, but a text of only white space and joiners is rejected. U+2800 BRAILLE PATTERN BLANK, U+16FE4 KHITAN SMALL SCRIPT FILLER, and U+1D159 MUSICAL SYMBOL NULL NOTEHEAD are also rejected: fonts draw them as empty space, and no Unicode property puts them in the sets above. The code points without an assigned character are the unassigned code points, which include the noncharacters, and the private use code points of Unicode 17.0, such as U+E000 and U+FFFE. A device shows such a code point with a glyph of one of its fonts, with a placeholder, or not at all, so two devices can show a different text for the same bytes. Thus a character that a later Unicode version adds is rejected until the table changes. Rust keeps the exact text and does not normalize it ([CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money)).
- A bank account has 1 to 34 ASCII letters and digits. Rust gives it in groups of four characters, separated by a space.
- An amount has the text of the formatting rules of version 1 ([DESIGN.md §6.1](DESIGN.md#61-languages-and-formats)) with ISO 4217 List One of 2026-09-17.
- The token stays in Rust. The FFI record has the operation ID, the formatted terms, the deadline, and the facts of the review.
- The model states one fact of the required policy: whether the pinned policy requires a trusted confirmation proof ([§14.4](#144-protected-confirmation)). The model has no separate party on whose behalf a claim is made: in a `claim_confirmation` of this model, the requester is the payer. Rust rejects a claim whose payer is not the member reference of the requester.
- `PreparedApproval::for_request` makes the model from a request whose signatures, route, responder, and policy Rust checked. It checks the deadline first. The terms, the freshness profile, the deadline, and the permitted decisions come from the signed request. The token gets the request hash, the version of the pinned policy, and the epoch of the responder device. The caller gives the local facts: the name, the device name, the trust state and the member reference of the requester, the key data status, the number of prompts, and the fact of an earlier approval ([ADR-037](adr/0037-core-api-for-review-and-result.md)).
- The `Debug` output of the Rust types does not contain the terms. The generated Swift and Kotlin records print each field, so the applications do not log them ([§15.6](#156-errors-and-panic-boundaries)).

These rules are candidates until Stage A freezes the protocol ([§18.1](#181-stage-a-freeze-the-protocol)). No exported call of a release build returns the model yet ([ADR-037](adr/0037-core-api-for-review-and-result.md)). In debug and trial builds, `pact-trial` returns it as `TrialReview` ([ADR-038](adr/0038-candidate-decisions-and-trial-path.md#trial-path)).

### 15.6. Errors and panic boundaries

The FFI has typed errors: unsupported capability, locked, cancelled, invalid evidence, stale state, storage failure, malformed input, internal failure, and outcome unknown.

"Outcome unknown" means that the durable commit succeeded and a later step of the call failed, also a lock of the session. The call releases no result, and the next open shows the current state ([VAULT-AND-ARCHIVE.md, Rollback anchor](VAULT-AND-ARCHIVE.md#rollback-anchor)). Only the core returns it. A native provider that returns it fails as an internal failure. Both clients keep the warning through repeated session locks in the same vault model. They clear it after a successful read of the current snapshot. A late result from a previous session cannot restore its private data or replace a newer verified snapshot. The warning is in memory only.

A Rust panic MUST NOT cross the ABI. The build and the wrapper define the policy at the boundary: conversion of permitted errors, safe completion of the operation, or safe termination of the process. In production, it is not possible to "continue as if the signature succeeded" after an internal failure.

A real crash log MUST NOT include private keys, plaintext, or a full dump of the request.

This rule covers the logs that Pact writes. When MTE or MIE stops the process ([§13.5](#135-process-protection), [§14.10](#1410-parser-and-mte)), or on another native crash, the OS writes a crash report. Pact does not control its content: it can contain register values and memory near the fault address, and the limits of [§15.7](#157-memory) apply. Pact code MUST NOT read these reports, for example `ApplicationExitInfo` or MetricKit diagnostics, and MUST NOT send them.

Each exported call of `pact-ffi` runs inside the panic boundary. The boundary converts a panic to the typed error "internal failure". It does not read the panic payload, because the payload can contain request data.

The default panic hook of the standard library writes the panic message to the standard error stream before the boundary gets the panic. Thus `pact-ffi` controls the panic hook:

- **Release build.** The panic hook writes one line to the standard error stream: `pact: panic at <file>:<line>`. The file and the line are constants of the binary. The hook MUST NOT write the panic message, the payload, or a backtrace.
- **Debug build.** The current hook stays in place: the default hook of the standard library, unless Rust code in the library set a different hook (see "Scope"). A developer then sees the panic message and the backtrace. Debug assertions are on only in the host tests and in development builds. Each build variant of the two applications uses the profiles `android-jni` and `ios-release`, which inherit from the release profile. A debug build MUST NOT handle real request data.
- **Installation.** The panic boundary installs the hook once for each process, at the start of the first exported call and before the body of that call runs. When several threads make the first call at the same time, one thread installs the hook and the other threads wait until it is in place.
- **Scope.** The panic hook is one global value of the copy of the standard library that is linked into the `pact-ffi` library. Swift, Kotlin, and other native code of the host cannot set it: the library exports only the `UniFFI` functions and no symbol of the standard library. A different Rust library in the same process has its own copy of the standard library and its own hook, so it cannot replace the hook of Pact, and the hook of Pact does not apply to its panics. Thus only Rust code that is compiled into the `pact-ffi` library can set this hook: the Pact crates and their dependencies. Pact installs its hook only one time: if such code sets a hook later, that hook replaces the hook of Pact. Pact code and its dependencies MUST NOT set a panic hook, except the boundary of `pact-ffi` and test code.
- **Limit.** The code that UniFFI generates converts the arguments before the boundary runs, and the return value after it. These conversions are outside the boundary. In UniFFI 0.33.0, a failed conversion of an argument returns an error and does not panic. A panic in a conversion uses the hook that is in place at that time: before the first exported call, this is the default hook of the standard library. UniFFI catches such a panic and gives its message to Swift or Kotlin as an unexpected error. Thus a type conversion that `pact-ffi` implements, for example for a custom type, MUST NOT panic, and the text of its error MUST NOT contain input data. The conversion code that UniFFI generates is outside the control of Pact.

### 15.7. Memory

Secrets are not stored in ordinary `String` values that can be logged or in public `Debug` representations. Dedicated types and bounded byte buffers are preferred.

Pact minimizes cloning, moves through the FFI, serialization of secrets, and uncontrolled growth of `Vec`. At the end of the session, the buffers are cleared explicitly.

The secret buffer type of the core is `SecretBytes` in `pact-crypto`, over `zeroize` 1.9.2 ([CRYPTOGRAPHY.md §14.5](CRYPTOGRAPHY.md#145-evaluated-dependencies)). It has no `Debug`, `Display`, `Clone`, comparison, or serialization, it does not reallocate its buffer, and it is cleared explicitly with `zeroize()` and again on drop.

The vault key derivation clears the PRK and the HKDF output block on drop ([CRYPTOGRAPHY.md §3.8](CRYPTOGRAPHY.md#38-hash-hkdf-and-aead-do-different-tasks)). `hmac` 0.13.0 does not clear two stack temporaries: the padded key block of each HMAC key (the PRK XOR ipad or opad, from which the PRK can be computed) and the inner hash of each HMAC. Pact accepts these copies, because Rust cannot clear the stack frames of a dependency.

These are risk reduction measures. The compiler, the native bindings, and the OS can create additional copies. The project does not claim a proven full absence of secrets in RAM. [Limits of zeroize][s-zeroize].

## 16. Carriers, privacy, and user interface

### 16.1. No backend of its own

Pact has no relay, no account service, no push service, and no directory ([§1.4](#14-autonomy-no-backend-of-its-own)). No server stores capsules, keys, or contact lists. No account exists whose control could change a trusted bundle.

The devices do the tasks that a server would do:

| Task | Mechanism on the devices |
| --- | --- |
| Delivery | Carriers ([§8.2](#82-carriers)) |
| Notification of the addressee | The notification of the carrier app ([§16.3](#163-notifications-widgets-and-shortcuts)) |
| Distribution of revocations | The trust head, and event files that the user or a contact transfers. Local exchange comes in a later version ([§11.4](#114-limit-of-offline-revocation)) |
| Evidence about the environment | Attestation that the device of a contact verifies ([§13.7](#137-app-attest), [§14.5](#145-verification-of-hardware-attestation)) |
| Protection from spam | Outside pairing, Pact drops a capsule that does not verify against a pinned bundle. Each capsule needs a decapsulation before its sender is known, so the inbox has a size limit and a processing rate limit. A quota limits the pending requests of one contact |

A later version does not add a relay that Pact operates ([§1.4](#14-autonomy-no-backend-of-its-own)). A free service of the Apple or Google platform can only add a signal, for example a notification. The devices still do each task in the table without it.

### 16.2. Metadata

A carrier sees what it carries. A third-party messenger or mail service can see the two accounts, the time, the size, and the fact that the content is Pact data. The operator of the service can store this data and give it to other parties. Pact protects the content and its authenticity. It does not hide the relationship between two people from the carrier.

During a shutdown with a list of approved services, the carriers that still work can be services without end-to-end encryption that are aligned with the state. An audit found no end-to-end encryption in three domestic messengers in Iran. In such a carrier, the content of the capsule stays protected, but the operator can see that the user sends Pact data, and to whom. This can be a risk for the user. The application SHOULD show this risk before the user sends a capsule through a third-party app. [Filterwatch][s-filterwatch-messengers].

A radio observer near the devices can detect a Bluetooth LE transfer.

The main Android Release app has no QR scanner. The debug scanner uses bundled ML Kit or ZXing. The debug manifest removes network permissions and the app restricts service connections. The [decoder decision](adr/0047-android-qr-decoders.md#network-access-and-telemetry) describes these controls and their test scope. Review network behavior, diagnostic data and disclosures for each proposed shipping build under [PLATFORM-STACK.md §3.9](PLATFORM-STACK.md#39-camera-and-qr-decoding).

The forwarding of a trust event has its own disclosure. The event carries the bundle hash of the revoking identity to each party that receives it, and the carrier sees that the forwarder sends Pact data to that party. An open trust event is not encrypted: each party that sees it can read the device references and the permissions in it. The request for certificate revocation data ([§14.5](#145-verification-of-hardware-attestation)) goes to an endpoint of the platform vendor and discloses the network address of the device.

The [recipient key lifecycle](RECIPIENT-KEY-LIFECYCLE.md#routing-references) requires separate random routing references per relationship and direction. Each recipient key rotation changes the reference. Padding to selected size classes can also reduce length disclosure. Carriers can still link repeated use of one reference. Reuse of public keys in different relationships can also let the parties that see these keys correlate them.

Phone contacts are not uploaded for automatic discovery of acquaintances. The base scenario of pairing in person does not need the system permission for the address book.

### 16.3. Notifications, widgets, and shortcuts

A request that arrives through a third-party app produces the notification of that app, and the user opens the attachment or the text in Pact. Pact shows a local notification for an event that it observes while it runs, for example a Bluetooth LE transfer. Each notification of Pact, local or remote, only says that there is a new Pact request. The details open in the protected application after a context check.

A remote push is possible only through a free platform service that satisfies [§1.4](#14-autonomy-no-backend-of-its-own). The paths are different on the two platforms:

- **iOS: CloudKit subscriptions.** The Apple CloudKit server sends a push when a record changes, so Pact needs no server of its own. [CKSubscription][s-apple-cksubscription].
- **Android: no remote push.** APNs and FCM accept a message only from a sender that holds a credential of the project. A credential in the application is not secret, because each user can extract it. Thus APNs and FCM need a server, and Pact does not use them directly. No free Android path without a server is known.

The CloudKit path has these rules:

1. It works only between two iOS devices, and the two users must be signed in to iCloud. Each other pair of devices has no remote push.
2. It is off by default. A user turns it on in the settings, after the application explains the disclosure of rule 6. The sender writes a trigger only for a contact who turned it on.
3. The sender writes a trigger record into the public database of the Pact container. The recipient device has a `CKQuerySubscription` for each of its notification tags. The push shows one fixed localized text, with no contact name and no request data.
4. A notification tag is a separate fresh 32-byte value from the system CSPRNG, for each relationship and direction. It MUST NOT be a routing reference ([RECIPIENT-KEY-LIFECYCLE.md](RECIPIENT-KEY-LIFECYCLE.md#routing-references)), because a record in the public database is readable by each user of the application. The parties exchange tags privately, the same as route bindings.
5. The only application field of a trigger record is the tag. Pact adds no capsule content, request details or sender identity. CloudKit sets the creator record ID. The device still reads the capsule through a carrier, and the full verification applies. A trigger gives no permission.
6. Disclosure: Apple sees the iCloud accounts that write and subscribe, the time, and the tags. Each user of the application can read the tags, the time of the triggers and the creator record ID. A party that knows a tag can send unwanted pushes to its recipient. Such a push opens no request.

[ADR-044](adr/0044-request-alerts.md) defines the trial behavior. Production decisions about the schema, deletion, rotation and rate limits remain open in [§19](#19-decisions-to-finalize-before-production).

A widget or a system shortcut can open a card or start the preparation of a request. It does not approve a critical action on the lock screen. A deep link does not bypass the review, the freshness policy, or the key authorization.

The terms of a request, a fact of a result, and the data of a contact are data of the protected window ([§13.8](#138-screen-and-background), [§14.9](#149-screen-overlay-and-accessibility)). Pact MUST NOT give this data to a system interface that shows it outside this window, keeps it in an index of the system, or gives it to other software. These interfaces include:

- a notification, a Live Activity, a widget, and the label of a shortcut;
- a search index of the system: Spotlight on iOS and AppSearch on Android;
- an `NSUserActivity` on iOS, which the system can use for Handoff, for Spotlight, and for suggestions;
- the parameters, the result, and the entities of an App Intent on iOS, and the parameters and the result of an AppFunction on Android;
- the assist content that an Android activity gives to an assistant;
- the text classifier of Android, which gets the text around a selection.

Such an interface can carry only an opaque identifier, for example a contact ID or an `OperationId`, as a navigation key does ([PLATFORM-STACK.md §3.5](PLATFORM-STACK.md#35-navigation)). After the application opens, Rust decides if the identifier is still valid.

An App Intent, an AppFunction, and each other interface that other software can call have the limits of a shortcut. They MUST NOT approve, decline, or release a decision, and their result MUST NOT contain the data of this rule. A decision needs the review screen and the key authorization.

Pact puts the data of this rule on the clipboard only after an explicit action of the user for one item. On Android, the clip has the flag [`EXTRA_IS_SENSITIVE`][s-android-clip-sensitive], so that the system does not show the content in the clipboard preview. On iOS, the item has the pasteboard option `localOnly`, so that the system does not send it to another device of the user. After the copy, the application where the user pastes can read the item, and Pact does not control it. This rule applies to a copy action of Pact. The system edit menu of a text field is not such an action ([§13.8](#138-screen-and-background)).

A change that adds one of these interfaces or a copy action MUST follow this rule.

### 16.4. History and transferability of proofs

A third party that has the message and the key can verify an ordinary digital signature. Pact with such approvals does not have deniability by default. A participant can store or forward a signed consent.

The product MUST explain this property in advance: the UI explains that signed approvals are transferable. The history keeps the full terms of an approval for 90 days. After that, Pact keeps a minimal journal with the type, the parties, the time, and the decision. The user can delete the history before the 90 days end. The history is not sent automatically to analytics, a cloud summary, or a third-party AI system.

Cryptographic verifiability is not the legal qualification of an electronic signature or a legally established identity.

### 16.5. Clear results

The interface shows several separate facts:

| Dimension | Example |
| --- | --- |
| Link to the contact | "The keys were verified in person" |
| Ownership of the response | "The response is from Boris's permitted device" |
| Meaning | "The request with these payment details is confirmed" |
| Freshness | "The response is to your current request" / "The response arrived 3 hours after your request; its freshness depends on the clock of this device" |
| Whether the key data is current | "The available revocation history was used" / "A fresh check is necessary" |
| Authorization | "Signed with the biometric key of this phone" / "The biometric key of this phone was not used" |
| Trusted display | "An additional UI proof was verified", only if it really was verified |

The interface SHOULD NOT reduce all of this to one green mark "the person is safe".

The candidate model of these facts is `ResponseResult` in `pact-protocol` ([ADR-037](adr/0037-core-api-for-review-and-result.md)). It has the link to the contact, the ownership, the meaning, the freshness, the key data, the authorization, and the trusted display, in this order. A response that is too large or that does not have two valid signatures of the pinned bundle gives one general error and no facts. The authorization fact is present only for an approval from a phone for which the contact stored a biometric key ([ADR-054](adr/0054-biometric-approval-key.md#what-the-contact-sees)). For the biometric key, its status is `Stated` and not `Confirmed`: the fact states which key signed, and not how the other phone protects that key. For the ordinary key, the fact needs attention, and it is absent when the contact no longer expects the biometric key. No build shows this fact yet.

### 16.6. Assurance profiles

The cryptographic profile is fixed. The usage policy can set different requirements for the environment:

| Policy | Requirement |
| --- | --- |
| Base agreed | Both signatures, a verified contact, a fresh request, the selected vault protection |
| Hardware keys | The required signing keys are non-exportable; the properties are verified by an available method |
| Fresh authorization | Each required operation agrees with the fixed auth policy |
| Trusted screen | Additional proof of display, if supported |
| Joint approval | A quorum of independent members |
| Fresh trust state | Sufficiently current revocation data |

If a device has no hardware ML-DSA, an explicitly marked software PQ component is possible when the policy is first selected. It is not a silent fallback on an error of a hardware key. A contact or a specific action can require a stronger policy and refuse.

A signed capability claim and independently verified hardware evidence are shown as different grounds. The field "biometrics done", signed by the application, is not a universal remote proof of biometrics by itself.

### 16.7. Accessibility and error prevention

The critical screen has large text, screen reader support, a clear currency, and the full payment details. Color is not the only carrier of status.

Dangerous actions are not approved automatically by a timer. Network loss, expiry, a biometric failure, and insufficient permissions are explained separately.

The training mode uses a separate message purpose. It cannot issue valid approvals of real actions.

Repeated confirmation screens cause habituation. A longitudinal study of security warnings measured it in a five-day week and in a field experiment of three weeks. The design keeps approvals rare and each screen specific. An approval has one confirmation step, which repeats the critical terms, before the system authorization prompt. A decline has only the system authorization prompt. The design adds no other confirmation step ([DESIGN.md §5.2](DESIGN.md#52-review)). [Habituation to security warnings][s-habituation].

### 16.8. Distribution of the application

The protocol does not protect the distribution of the application. The known facts:

- **Store removal.** Apple removed 1,213 apps at the request of the Russian regulator in 2025. [Meduza, from the Apple transparency report][s-meduza-removals].
- **Android outside Google Play.** An APK can be distributed outside Google Play. Developer verification started on 2026-09-30 for certified devices in four countries and becomes global in 2027. In those regions, an application of a developer who is not verified cannot be installed from participating stores. The alternatives are a limited distribution account for at most 20 devices, or the advanced flow of the user with a waiting period of 24 hours. An installation through ADB does not change. [Developer verification][s-android-devverify].
- **iOS.** This document names no path outside the App Store.

The first version is distributed through the App Store and Google Play. An APK outside Google Play comes later, under developer verification. The plan for a store removal stays open ([§19](#19-decisions-to-finalize-before-production)).

**Export of encryption.** Pact encrypts the content of the users end to end, so its encryption is not exempt: it is not limited to authentication or to the TLS of the platform. The iOS application target sets `ITSAppUsesNonExemptEncryption` to `YES` in each configuration, and `tools/test_ios_store_compliance.py` keeps the setting. Without the key, App Store Connect holds each uploaded build until the export questions are answered. The key does not answer these questions. The owner of the developer accounts answers them in App Store Connect, files the annual self-classification report of the mass market rule of the U.S. Export Administration Regulations, and gives the French encryption declaration if the application is distributed in France. The same U.S. rules apply to the distribution through Google Play, which has no form for them. Whether the X-Wing KEM, an IETF draft, counts as a standard algorithm in the Apple questions is open ([§19](#19-decisions-to-finalize-before-production)). [Export compliance][s-apple-export], [ITSAppUsesNonExemptEncryption][s-apple-export-key].

## 17. Security verification and release conditions

### 17.1. Verification levels

| Level | What is verified |
| --- | --- |
| Primitives | FIPS/RFC/draft vectors, parameters, incorrect inputs |
| Encodings | Uniqueness of bytes, schemas, key formats |
| Protocol | Roles, key binding, freshness, replay, downgrade |
| State | Races, atomicity, crash, rollback, recovery |
| Native integration | Real ACLs, prompts, lifecycle, hardware properties |
| UI | Agreement between the shown terms and the signed terms |
| Delivery | Dependencies, build, signing, updates |
| Operation | Network errors, revocation, compromise, offline work |

No level replaces the others. Formal correctness of ML-KEM arithmetic does not prove that the confirm button is correct.

The mandatory cross-platform test vectors are in [CRYPTOGRAPHY.md §15](CRYPTOGRAPHY.md#15-mandatory-cross-platform-vectors).

### 17.2. Protocol attacks

The verification includes MITM during pairing, bundle substitution, message reflection, unknown-key-share, binding of keys of different devices, relay, replay, stale policy, and a mix of the test domain and the production domain.

Test forwarding as two independent operations. A sending device with no known common circle MUST refuse to export the event to that contact. A receiver with the correct pinned identity and preceding state MUST be able to verify an unchanged identity-scope envelope received through an unknown relay. A second delivery through a different route MUST NOT count as another approval or apply the event twice.

The secret challenges of key confirmation are verified separately: the ability to encrypt a message MUST NOT be treated as proof of ownership of the decryption key.

The Tamarin model of the pairing transcript and the key confirmation is a condition of the protocol freeze ([§6.2](#62-transcript-binding)). The [model](../protocol/models/README.md) exists, and each of its lemmas has a result. One property is true only with the [check of the name](../protocol/schemas/pairing.md#check-of-the-name). The state and races can be described in a separate formal model, which does not exist.

### 17.3. Fault injection

The process is forcibly interrupted:

1. After challenge generation, but before the write.
2. After the write of the pending record, but before the send.
3. Between the two hybrid signatures.
4. After the signature, but before the response transaction.
5. During the commit.
6. After the commit, but before the release to the transport.
7. During response acceptance.
8. At the same time as a revocation, a lock, or a policy change.
9. During backup/import/migration.
10. After loss of disk space and a file system error.

Criterion: no ambiguous situation creates a new valid authorization, and a successfully stored result can be restored without a repeated action.

### 17.4. Device tests

| iOS | Android |
| --- | --- |
| Secure Enclave PQ with exact ACLs | KeyMint 5+, TEE, StrongBox, and unsupported configurations |
| Face ID change, passcode change, passcode removal | Change of biometrics and lock screen credentials |
| Lock, reboot, reinstall, restore | CE/DE, relock, reboot, OEM restore |
| Cancel during the system prompt | CryptoObject and two auth-per-use keys |
| Protected data and WAL; the class of a file that the Rust core creates without an explicit class ([§13.4](#134-data-protection)) | Cloud, D2D, and cross-platform transfer rules |
| MIE enforcement and FFI ABI | MTE and native 4 KB / 16 KB execution |
| Capture and app-switcher redaction; no keyboard of a sensitive text field in the snapshot for the app switcher, and the keyboard closes after a capture starts ([§13.8](#138-screen-and-background)) | FLAG_SECURE, overlays, and accessibility |
| App Attest verification by the device of a contact; Apple service not reachable | Key attestation verification by the device of a contact; old revocation data |
| Bluetooth LE transfer with the iOS device as the central. Negative test: an Android central does not find an iOS peripheral in the background | Bluetooth LE transfer with the Android device as the advertiser; the two applications in the foreground |
| Import of a capsule from a file, a QR image, and text | Import of a capsule from a file, a QR image, and text |

A simulator is useful for UI logic, but it does not confirm hardware guarantees.

#### 17.4.1. Android: biometric enrollment and the vault wrapping key

Run the probe and the manual vault check before each release and after each change to the wrapping key specification. Use the same physical Android test device and the same commit for both checks. Keep the secure screen lock and the original strong biometric throughout both checks. Use a test profile with no existing Pact vault.

**Hardware probe.** Connect the unlocked device to a trusted host with ADB. If more than one device is online, set `ANDROID_SERIAL` to select the test device. From a clean checkout, give the script a new report path outside the repository.

```bash
python3 tools/keymint.py "$HOME/pact-keymint-$(date +%Y%m%d-%H%M%S).json"
```

1. Confirm installation of the platform test APK. Both tests in `WrappingKeyInfoDeviceTest` must pass. The probe checks that the key uses TEE or StrongBox. A skipped test gives an incomplete result.
2. Use the original biometric twice. The test encrypts a value and opens it with the same key.
3. When prompted, add one strong biometric in the system settings. Confirm the addition on the host. Use only the new biometric for the next prompt and confirm its use on the host. Enter the device credential on the device.
4. Remove only the biometric that you added. Confirm removal on the host. Use the original biometric again.

The test uses a separate alias for each run. Only the first operation creates a key. The script checks the original value after each unlock and requests cleanup even on failure. If interrupted, check that you removed the added biometric. If cleanup failed, remove the dedicated platform test APK after the run.

The JSON report contains the commit, device model, Android version, hardware level, successful steps, operator confirmations and any failure. The host does not record the device serial or raw test output. Android distinguishes biometric authentication from a device credential. The operator must confirm which biometric was used. A successful probe does not establish that the app can open a vault.

**Manual vault check.** Use the debug build of the same commit. Repeat the enrollment change with a real test vault.

1. Open Pact. Select **Create vault** and authenticate with the original biometric. Select **Vault name**, choose a different name, and select **Save name**. Wait for **Name saved.** Then select **Lock vault**.
2. Select **Unlock vault** and authenticate with the original biometric. Check the saved name and lock the vault.
3. In the system settings, enroll one more biometric, for example a second fingerprint.
4. Unlock the vault with the new biometric. Check the saved name and lock the vault.
5. Unlock the vault with the device credential. Check the saved name and lock the vault.
6. In the system settings, remove only the biometric that you added in step 3. Unlock the vault with the original biometric and check the saved name.

Each unlock must open the same vault and show the name saved in step 1. Fail the test if the name changes, Pact asks to create a new vault, or Pact cannot open the vault. For a storage failure, the English UI shows **Vault unavailable** and a text that starts with "Pact cannot access the vault. Unlock this device and check again."

Record both results in this table. Copy the commit, device model, Android version and security level from the probe report. Record a pass only if the probe and the manual vault check both pass. For a failure or a skipped test, include the step or test name and the reason. Include the release result in the same change as the release.

| Date | Pact commit | Device and Android version | Security level | Result |
| --- | --- | --- | --- | --- |
| No run is recorded yet | | | | |

### 17.5. Fuzzing and negative tests

Fuzzing covers CBOR, envelopes, ASN.1 evidence, file import, QR framing, the text representation, Bluetooth LE framing, and IPC. Time and memory limits are verified.

Property-based tests verify uniqueness of encoding, rejection of an altered payload, the mandatory status of both signatures, stability of action identity, and validity of state machine transitions.

These state tests are mandatory. An interactive request stays pending after a process restart in the same boot, and Pact closes it after a reboot. A deferred request stays pending after a reboot. A request that arrives two times through two channels gives one review and one authorization. An export test parses each record of the archive and fails on a record outside the permitted list in [§11.6](#116-data-archive) or on private key material of the device.

Poisoned dedup is especially important: an unverified external ID MUST NOT block a later correct message.

#### 17.5.1. Rust acceptance criteria for profile changes

These are acceptance criteria for the candidate in [§11.2.1](#1121-profile-changes). Exercise the normal Rust entry points with two device states. Observe the committed policy, request state, user authorization prompts, and bytes handed to the carrier.

| Given and when | Required result |
| --- | --- |
| Both peers support a successor. The required endorsements, key proofs, and peer confirmations match. One confirmation is lost, then delivered twice after restart. | The waiting peer cannot claim completion before receipt. Each peer commits once. A fresh request under the successor succeeds. An ordinary request under the successor before local commit is rejected. |
| A planned change names the wrong relationship, substitutes a bundle after endorsement, lacks a required possession proof, or carries only one component signature. | Rust rejects the change. The committed policy and existing permissions stay in force. No successor intent is authorized. |
| One peer supports only the old profile. The other device has withdrawn it. | The updated device blocks the affected operation and reports that the peer needs an update. It sends no capsule and prompts for no signature under the old profile. |
| A pending request requires the retired profile. Its first response arrives after cutover with a timestamp before cutover. | No acceptance, no automatic replacement request. A new user request has a distinct ID, a fresh challenge, and a new review. |
| A native authorization or signature returns after withdrawal. Repeat with withdrawal after durable commit but before the transport handoff, including after restart. | In the first case the stale token cannot commit or queue a result. In the second the committed record remains and the carrier receives no bytes. |
| A peer replays an old policy after restart or submits a second, validly endorsed event with the same predecessor and a conflicting successor. | The old policy cannot restore a profile. An exact replay has no further effect. A conflicting successor suspends sensitive actions under §11.2. |
| Withdraw encryption only, then repeat with signature only. Deliver an old capsule or a newly presented old signature, respectively. Unlock the vault and open a retained record. | Rust refuses the affected input. The retained decision is shown as history. The withdrawal does not extend its retention period. An operation that uses only permitted profiles is still eligible under the ordinary policy. |
| A withdrawn management signature endorses valid new keys. The users then repeat pairing in person with a new identity and permitted profiles. | The old endorsement cannot install the keys. Fresh pairing verifies possession and establishes a new binding with newly granted permissions. |

### 17.6. Supply chain

A release pins the Rust toolchain, Xcode/SDK, the NDK, the binding generator, the crypto dependencies, and the feature flags. An SBOM is prepared. Dependency updates go through review and vector compatibility. [STATIC-ANALYSIS.md §3.5](STATIC-ANALYSIS.md#35-supply-chain) and [§6](STATIC-ANALYSIS.md#6-repository) select the checks of the dependencies, the licenses, and the CI workflows.

Signing credentials are stored separately from ordinary CI jobs. Production builds exclude debug endpoints, test trust roots, a fixed RNG, and weakened runtime policies.

Reproducibility is evaluated on comparable parts of the artifact. Timestamps and the store signature MUST NOT lead to a false claim of byte-for-byte reproducibility of the full installed package.

A release in the App Store also needs the export compliance documentation: Apple does not exempt proprietary encryption from it. [Encryption export regulations][s-apple-export].

### 17.7. External review

Before public claims about properties, these are necessary:

- a cryptographic analysis of the full Pact profile, done on the frozen profile after Stage A, as the paragraph below states;
- an audit of the Rust/native implementation, done before Stage D;
- an analysis of recovery and trust governance;
- a check of the dependency between the display and the signed object;
- an evaluation of memory, side channels, and the parser attack surface;
- a verified process for fixes and for withdrawal of vulnerable versions.

On 28 December 2026 the owner decided who does the cryptographic analysis: two AI coding agents, Claude Code and Codex, and no external reviewer. Each agent analyzes the tagged commit in its own session and does not see the findings of the other agent. The project records the findings of both and fixes or answers each one. This is not an independent external analysis: both agents can miss the same error, and the project itself runs them. Pact MUST NOT call it an audit or an external review. The published documentation MUST say that no external cryptographer analyzed the profile.

An internal review of this document does not replace this work. Some sections name build, simulator and emulator tests as evidence. These tests do not replace the device tests of [§17.4](#174-device-tests).

## 18. Implementation sequence

The order is as follows. The comparison of the portable backends ([CRYPTOGRAPHY.md §14.1](CRYPTOGRAPHY.md#141-selection-criteria)) runs first, because the device spike needs a portable backend. Then a non-production device spike (the work of Stage B, [§18.2](#182-stage-b-one-vertical-scenario)) runs on two devices. It settles the decisions that need real APIs. Then Stage A freezes the protocol. The spike exchanges no production approvals.

### 18.1. Stage A: freeze the protocol

Result of the stage:

- message schemas with a field registry;
- a full description of `ToBeSigned`, the bundle hashes, and key confirmation;
- frozen versions of the crypto profiles;
- positive and negative vectors;
- the model of trust and transitions;
- a threat analysis.

The cryptographic analysis of the frozen profile follows this stage ([§17.7](#177-external-review)).

Before this stage is complete, experimental implementations MUST NOT exchange production approvals or promise long-term compatibility.

### 18.2. Stage B: one vertical scenario

This stage runs first, as a non-production spike. On two real devices, implement the path: pairing in person → request → native screen → hardware authorization → both signatures → response verification.

This stage verifies the joints with the most risk: Rust/native bytes, ML-DSA parameters (also the ML-DSA context, [CRYPTOGRAPHY.md §3.4](CRYPTOGRAPHY.md#34-ml-dsa-role-and-use)), X-Wing interoperability, the number of system prompts, and the transactional commit. The UI and hardware compatibility are examined before the functionality grows.

The separate [test applications](../tools/compatibility/approval-exchange/README.md) implement one interactive contact check. Both users compare two full fingerprints in person. There is no persistent trust. Locking the app retires the session. The mobile applications MUST NOT use these temporary introductions or key descriptors for production approvals. Only the tester who verifies Android evidence can start the optional Google status download on iOS.

The main applications use the trial path of [ADR-038](adr/0038-candidate-decisions-and-trial-path.md) in debug and trial builds only. [ADR-039](adr/0039-persistent-requests.md) adds local identity, persistent contacts, payment claims, history and revocation to that path. In debug and trial builds the trial session survives background entry for at most 5 minutes, so that a capsule can go through a messenger and back. The vault still locks at background entry. This exception is a candidate, owner review pending ([ADR-038](adr/0038-candidate-decisions-and-trial-path.md#candidate-exception-background-entry-of-the-trial-session)). Release builds exclude the trial session. They have a separate [local draft preview](adr/0040-release-payment-preview.md).

The trial and Stage B use labels that start with `Pact/Trial/` for their own content, so a trial signature does not verify under a production label ([decision 1](adr/0049-protocol-freeze.md#decisions), [CRYPTOGRAPHY.md §7.4](CRYPTOGRAPHY.md#74-domain-separation-labels)). A production installation always makes new keys.

[ADR-045](adr/0045-device-continuity.md) adds a trial path for deferred requests, introductions, an explicit local trust circle, per-relationship receive key changes and replacement of a lost phone. Manual exchange cannot establish global freshness. Device acceptance and the release decision remain separate.

### 18.3. Stage C: limited first version

Add the Bluetooth LE channel, the capsule representations (file, QR image, text), encrypted state, clear revocation with the trust head, multiple devices, and data export. Critical recovery transitions stay explicit.

The internal beta MUST NOT contain promises of FS/PCS or information-theoretic protection. The limits are available in the product documentation.

### 18.4. Stage D: readiness for public release

The independent audit of the implementation is done before this stage ([§17.7](#177-external-review)). This stage covers platform checks, fault injection, and a review of the supply chain and the update process. Blocking problems are closed before a public claim about the related properties.

### 18.5. Further separate projects

The quorum of family actions, guardian recovery, sessions with FS/PCS, remote SAS, and SDK integrations get their own specifications and reviews. They are not added as small extensions to an already verified protocol without an analysis of the changed model.

## 19. Decisions to finalize before production

[ADR-049](adr/0049-protocol-freeze.md#decisions) records the 14 decisions and the four [additional decisions](adr/0049-protocol-freeze.md#additional-decisions) for the protocol freeze that the owner accepted on 22 December 2026.

The initial decisions date from 1 December 2026. Later decisions and trial implementations have separate references. Each row lists the work that stays open for production.

| Question | Decision | What stays open |
| --- | --- | --- |
| Stage order | A non-production Stage B spike on two devices runs first and settles the decisions that need real APIs; then Stage A freezes the protocol; the spike exchanges no production approvals ([§18](#18-implementation-sequence)) | The results of the spike |
| HPKE/X-Wing wire profile | `draft-ietf-hpke-pq` revision 05 governs `DeriveKeyPair` and the test vectors of KEM `0x647a` ([CRYPTOGRAPHY.md §3.1](CRYPTOGRAPHY.md#31-status-and-versioning)) | Identifiers and encodings in the frozen profile; an interop test against CryptoKit, which cites X-Wing revision 06, is a release condition |
| Portable backend | A comparison spike of RustCrypto, libcrux, and aws-lc-rs against the criteria of [CRYPTOGRAPHY.md §14.1](CRYPTOGRAPHY.md#141-selection-criteria), on the iOS and Android targets with the official vectors, comes first; no library enters release code before it ([CRYPTOGRAPHY.md §14.2](CRYPTOGRAPHY.md#142-candidates)) | For Pact-Vault-1 the owner selected the RustCrypto pins in [CRYPTOGRAPHY §14.5](CRYPTOGRAPHY.md#145-evaluated-dependencies). On 4 December 2026, after [the signature spike](research/2026-12-04-signature-backend-spike.md), the owner selected RustCrypto `ml-dsa` and `p256` for the verification of `Pact-Sign-1` ([CRYPTOGRAPHY §14.5](CRYPTOGRAPHY.md#145-evaluated-dependencies)). For capsules, the owner selected RustCrypto `hpke` 0.15.3 on 22 December 2026 ([decision 3](adr/0049-protocol-freeze.md#decisions)). Its evaluation on phones stays a condition. |
| Hardware X-Wing | The X-Wing decryption key is a portable software key; Keychain or Keystore protects its seed at rest; the key is in process memory during use; the UI does not claim a hardware key ([CRYPTOGRAPHY.md §4.3](CRYPTOGRAPHY.md#43-hardware-and-software-parts)) | The lifecycle of the seed and of the key in memory |
| Pure ML-DSA | The empty context ([decision 2](adr/0049-protocol-freeze.md#decisions), [CRYPTOGRAPHY.md §3.4](CRYPTOGRAPHY.md#34-ml-dsa-role-and-use)) | The message bytes and the behavior of each API need vectors |
| Hybrid signature | ECDSA P-256 **and** ML-DSA-87 (AND composition, hardware P-256); the weak non-separability statement stays ([CRYPTOGRAPHY.md §7.1](CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object)) | Analysis of the composition and key binding before release ([§17.7](#177-external-review)); the hedged signing variant of each provider |
| Management keys | User presence for each use, the same as the approval keys: biometrics or the device passcode; a biometric change does not destroy the keys ([§13.3](#133-keychain-and-biometrics), [§14.3](#143-authorization-of-each-operation)) | The exact rules for each management action |
| Two auth-per-use operations | Two system prompts in a row are accepted when the platform needs them; each key keeps its per-use ACL ([§13.3](#133-keychain-and-biometrics), [§14.3](#143-authorization-of-each-operation)) | The device spike measures the number of prompts and the UX; [DESIGN.md §5.2.3](DESIGN.md#523-system-authorization-prompts) states the text and the failure rules |
| Pairing | The pairing transcript and the key confirmation are modeled in Tamarin before the protocol freeze ([§6.2](#62-transcript-binding)) | A release implementation. Each lemma of the [model](../protocol/models/README.md) has a result, and one property needs the [check of the name](../protocol/schemas/pairing.md#check-of-the-name). The owner accepted the [pairing registry](../protocol/schemas/pairing.md) ([decision 5](adr/0049-protocol-freeze.md#decisions)). The model can still change it. |
| State format | SQLite (`rusqlite` with bundled SQLite) with XChaCha20-Poly1305 records, the manifest, and WAL with full synchronous writes; the vault DEK opens only with user presence at each open ([§10.2](#102-vault-design)) | The owner selected `rusqlite` 0.44.0 and [local schema 2](VAULT-AND-ARCHIVE.md#local-schema-version-2). Future migrations and independent rollback evidence need review. The optional [local schema 3](VAULT-AND-ARCHIVE.md#local-schema-version-3) is implemented as a storage candidate ([ADR-048](adr/0048-release-journal.md)). Its capacity and retention need a review before Stage C. |
| Freshness | Interactive profile: 5 minutes on a monotonic clock, closed after a reboot ([§9.3](#93-time-and-freshness)) | The boot identifier needs a device test on each platform. On iOS it is a random number in shared memory ([ADR-055](adr/0055-ios-boot-identifier.md)) |
| Recovery | In the first version: a new identity, a restore of the archive, and a new pairing in person; no continuity of trust is claimed ([§11.5](#115-four-different-kinds-of-recovery)) | Guardian recovery, with permissions, conflicts, and quorum, gets its own specification later |
| Attestation | On Android, a separate attested key during pairing, with a challenge from the nonce of the contact; it shows the device state at pairing and does not attest the long-term keys again ([§14.5](#145-verification-of-hardware-attestation)) | Trust roots, rotation, revocation, the offline rule for certificates that are no longer valid, and privacy |
| Protected Confirmation | Optional on the devices that support it; the result shows the extra proof; enrollment makes proof mandatory for the responder in that session; no default policy requires the proof, because few devices support it and AOSP once deprecated the API ([§14.4](#144-protected-confirmation)) | Stage B uses the v1 proof, a separate P-256 key and the contact nonce. Production enrollment, other intents, device tests, and the device coverage remain open |
| Remote pairing | In the first version, by the decision of the owner on 26 December 2026. A remote contact gets fewer permitted requests, and all except contact checks open after 24 hours ([ADR-053](adr/0053-new-request-types.md#remote-contacts)) | The [registry](../protocol/schemas/remote-pairing.md) is a draft with a threat analysis, a model and vectors. Some results of the model, an independent review of the registry and a test of the messengers stay open before the freeze. The release code for the stored state, the wait and the screens does not exist ([list](adr/0053-new-request-types.md#remote-pairing-in-version-1)) |
| History | Full terms for 90 days, then a minimal journal (type, parties, time, decision); the user can delete the history before the 90 days end; the UI explains that signed approvals are transferable ([§16.4](#164-history-and-transferability-of-proofs)) | None for the text: [DESIGN.md §5.2.1](DESIGN.md#521-transferability-explanation) states it, decided on the delegation of the owner on 3 December 2026 |
| Updates | A vulnerable profile is withdrawn only by an app update; an updated device rejects each object in the withdrawn profile; no central signing key ([CRYPTOGRAPHY.md §3.6](CRYPTOGRAPHY.md#36-cryptographic-agility)) | Peer notification without an application version in the trust head; the transition encoding and the recovery of lost confirmations in [§11.2.1](#1121-profile-changes); the checks in [§17.5.1](#1751-rust-acceptance-criteria-for-profile-changes) |
| Local channel | Bluetooth LE GATT with a large MTU; a QR code starts the session with the two applications in the foreground; the iOS device is the central ([§8.4](#84-local-channel)) | The GATT layout, the MTU values, the background behavior, and the session binding need device tests |
| Capsule representations | Multipart UR with fountain-coded frames for QR images and animated QR codes; base64url with a short header for text ([§8.3](#83-capsule-representations)) | A release implementation, and the registration of the file type and the URL scheme. The owner accepted the file, text, and QR forms of [ADR-038](adr/0038-candidate-decisions-and-trial-path.md) with a limit of 64 KiB ([decision 12](adr/0049-protocol-freeze.md#decisions)). |
| Deferred freshness | At most 24 hours on the wall clock, with the delay shown; only `contact_check`, `claim_confirmation`, `details_confirmation` and `payment_opinion` permit it ([§9.3](#93-time-and-freshness)) | Verify the [trial clock checks](adr/0045-device-continuity.md#deferred-checks-and-claims) on each platform across suspension and reboot. |
| Trust head | The forwarding device checks common-circle membership locally and forwards the exact signed envelope ([§11.4](#114-limit-of-offline-revocation)) | A release implementation of the [signed object](../protocol/schemas/signed-object.md) for each type. The owner accepted the [trust registry](../protocol/schemas/trust.md), the reaction rules and the manual transfer of missing events ([decisions 6 and 9](adr/0049-protocol-freeze.md#decisions)). |
| Self-revocation | The OpenPGP key revocation model: the event covers only `device_bundle_hash`, stays valid for later states, and is printed as several QR codes; a holder can revoke, not impersonate ([§11.9](#119-self-revocation-for-a-user-with-one-device)) | Implement the event of the [trust registry](../protocol/schemas/trust.md#self-revocation), and define its storage and the paper layout. The [trial event](adr/0039-persistent-requests.md#self-revocation) has this form with the trial labels. |
| Duress signal | Not in the first version ([§2.2](#22-functions-that-need-a-separate-specification)) | A research section and a threat analysis for version 2 |
| App Attest | Optional evidence: an attested key when the network is available, attached to the bundle and verified locally by the contact; enrollment makes proof mandatory for the responder in that session ([§13.7](#137-app-attest)) | The validation rules in the Rust core; device tests |
| Distribution | The first version uses the App Store and Google Play; an APK outside Google Play comes later under developer verification ([§16.8](#168-distribution-of-the-application)) | The plan for a removal from a store; the answers to the export questions of App Store Connect, including whether the X-Wing KEM counts as a standard algorithm, and the annual U.S. self-classification report ([§16.8](#168-distribution-of-the-application)) |
| Voice code mode | Not in the first version; a feature for version 2 ([CRYPTOGRAPHY.md §13](CRYPTOGRAPHY.md#13-research-voice-code-mode)) | Its separate specification and analysis |
| CBOR codec | The local vault codec in `pact-codec` uses minicbor 2.3.1 with explicit canonical checks. The wire messages use the same codec with a second encoding check ([decision 10](adr/0049-protocol-freeze.md#decisions)) ([CRYPTOGRAPHY.md §5.1](CRYPTOGRAPHY.md#51-deterministic-serialization)) | Decoders and fuzz targets for the new registries |
| External review | The cryptographic analysis of the frozen profile after Stage A, done with two AI coding agents by decision of the owner on 28 December 2026; the implementation audit before Stage D ([§17.7](#177-external-review)) | The selection of the auditor of the implementation |
| Zeroization | The `zeroize` crate, exactly version 1.9.2; the core has its own secret buffer type `SecretBytes` ([§15.7](#157-memory)) | The clearing of the session secrets at the vault lock ([§10.3](#103-vault-lock)) |
| Panic hook | In release builds, one fixed line with the panic location, with no message and no backtrace; debug builds keep the default hook ([§15.6](#156-errors-and-panic-boundaries)) | The [FFI boundary](../crates/pact-ffi/src/boundary.rs) installs the hook. Check the log of each release build. |
| Infrastructure | Decided on 17 December 2026: Pact uses only local devices and never operates a server; a free, optional service of the Apple or Google platform is permitted, for example for notifications ([§1.4](#14-autonomy-no-backend-of-its-own)). iOS uses CloudKit subscriptions for an opt-in remote push between two iOS devices; Android has no remote push ([§16.3](#163-notifications-widgets-and-shortcuts)) | The record schema and its security roles, the deletion of triggers, the rotation of notification tags, the rate limits, the CloudKit quotas, the privacy text and the App Store privacy label; device tests of delivery |
| Process memory protection | Android: `android:memtagMode="sync"` in each build type ([§14.10](#1410-parser-and-mte)). iOS: Enhanced Security with enforced memory tagging and no soft mode in any configuration ([§13.5](#135-process-protection)) | Device tests of MTE and MIE; pointer authentication on iOS needs a Rust library for `arm64e` (a Tier 3 target), so the application has only an `arm64` slice |

A decision does not freeze the protocol. Stage A freezes it ([§18.1](#181-stage-a-freeze-the-protocol)). Until then, the constructions that the specification calls candidates stay candidates. This register separates the invariants that are already described from the work that still needs real API tests, independent analysis, or a later specification.

## 20. Architecture decision register

| ID | Decision | Reason |
| --- | --- | --- |
| ADR-001 | Rust core + native UI | Common security semantics and access to system mechanisms |
| ADR-002 | Individual device keys | Localized revocation and no shared family impersonation secret |
| ADR-003 | Approval of a typed intent | Binding of consent to the terms and the addressee |
| ADR-004 | Two mandatory signatures | Classical and PQ components in a fixed composition |
| ADR-005 | HPKE Base + signed payload | Agreement with X-Wing capabilities and explicit author authentication |
| ADR-006 | One context for each capsule | Less critical persistent state |
| ADR-007 | Full QR commitment | Verified bundle binding without trust in a carrier |
| ADR-008 | Commit before release of the response | Predictable behavior on failure and redelivery |
| ADR-009 | New keys after recovery | An old backup does not automatically revive earlier permissions |
| ADR-010 | Hardware properties for each component | No false general badge "all in the enclave" |
| ADR-011 | FS/PCS as a separate protocol | These properties do not come from one PQ KEM |
| ADR-012 | OTP only as research | The strict assumptions are not compatible with a simple promise of an ordinary app |
| ADR-013 | Attestation as evidence about the environment | It does not replace verification of the person and of the action meaning |
| ADR-014 | No backend of its own, in each version; only optional free platform services of Apple and Google | No server to block, seize, or compromise; the protocol does not need one for trust |
| ADR-015 | Capsules independent of the carrier | The same bytes go through a QR image, Bluetooth LE, a file, or a third-party app |
| ADR-016 | Trust head in each signed message | Honest devices and forwarded events show a contact that a newer trust state exists, without a server |
| ADR-017 | Two freshness profiles | Without push, a response can take hours; the weaker guarantee is explicit |
| ADR-018 | SwiftUI with the HIG; Jetpack Compose with Material 3, Navigation 3, and Hilt | Native design on each platform; stable current libraries; minimum OS levels that make most compatibility libraries unnecessary ([PLATFORM-STACK.md](PLATFORM-STACK.md)) |
| ADR-019 | Bundled ML Kit for Android QR scanning. See the [debug decoder selection](adr/0047-android-qr-decoders.md) | Decision of the user over Rust, Java, and C++ decoders; the disclosure of its data collection and the device tests of its byte fidelity are release conditions ([PLATFORM-STACK.md §3.9](PLATFORM-STACK.md#39-camera-and-qr-decoding)) |
| ADR-020 | Strict lints with warnings as errors on each platform | Clippy denies panics, unchecked arithmetic, and undocumented `unsafe` in all crates; the compilers and the blocking linters treat warnings as errors; detekt 2.0 alpha is advisory by decision of the user ([STATIC-ANALYSIS.md](STATIC-ANALYSIS.md)) |
| [ADR-021](adr/0021-ffi-panic-boundary-and-native-errors.md) | Panic containment and error handling at the FFI boundary | The FFI boundary uses unwinding, never drops a panic payload, hides native error reasons, and invalidates bad transfers. |
| [ADR-022](adr/0022-vault-setup-and-database-open.md) | Vault setup order and database open rules | Setup order, anchor timing, slot checks, file creation, WAL entry, and epoch snapshots for the local vault. |
| [ADR-023](adr/0023-secure-storage-probe-checks.md) | Secure storage probe checks | The probe item is deleted on every path, a rejected level is a broken provider, and the value check is not constant time. |
| [ADR-024](adr/0024-protocol-test-data-and-parsers.md) | Protocol test data provenance and parser facts | Vector provenance, public test terms, and the range argument of the amount split. |
| [ADR-025](adr/0025-compatibility-reference-tools.md) | Host-only compatibility reference programs | The Go and Swift reference programs use a private test domain and no product input. |
| [ADR-026](adr/0026-build-profiles-and-repo-configuration.md) | Build profile and repository configuration choices | Release profiles keep symbols, workspace crates are unpublished, and generated files carry REUSE annotations. |
| [ADR-027](adr/0027-android-build-manifest-and-pins.md) | Android build rules, manifest facts, and pinned test and preview libraries | Debug manifest, module rules, R8 keep rules, cargo-ndk pin, biometric permission, and owner-approved libraries |
| [ADR-028](adr/0028-android-presentation-neutral-colors-labels-state.md) | Android presentation: neutral window colors, labels, and private screen state | Window colors equal the neutral scheme, no duplicate icon labels, exhaustive labels, no saved private state |
| [ADR-029](adr/0029-android-biometric-and-keystore-failures.md) | Android biometric prompt errors and Keystore storage failure handling | Prompt error mapping, main-thread rules, directory sync, and KeyInfo details of the platform adapters |
| [ADR-030](adr/0030-ios-swiftui-component-behavior.md) | SwiftUI component behavior: loading, labels, identity, and capture state | Why the About screen and shared SwiftUI components load, label, identify rows, and treat unknown capture state as they do |
| [ADR-031](adr/0031-ios-platform-adapters-and-storage-tests.md) | iOS platform adapters: Keychain concurrency, item lookup, and storage tests | Adapter home and rule, Keychain locks and lookup, and the platform facts behind the storage tests |
| [ADR-032](adr/0032-ios-test-and-tooling-conventions.md) | iOS test and tooling conventions: snapshots, logger lint, and the tools package | Snapshot device size and tolerance, the logger lint regex, and the product-less tools package |
| [ADR-033](adr/0033-agent-hook-text-handling.md) | Exact text handling in the agent hook scripts | Last-turn final message. Partly superseded on 2026-12-08: the rules for the deleted `codex_agents.py` no longer apply. |
| [ADR-034](adr/0034-xcframework-and-bindings-packaging.md) | Module naming and symbol checks in the packaging scripts | Unique Clang module name, module map layout, shared iOS minimum, and slot transfer export check. |
| [ADR-035](adr/0035-ci-check-scripts-details.md) | Details of the repository and CI check scripts | REUSE safe directory, provider export check, entitlement type check, and size check skip list. |
| [ADR-036](adr/0036-cbor-depth-array-and-evidence-limits.md) | CBOR nesting depth, array limit, and evidence check | Depth counted from the root item, 64 elements for an array without a schema, and the evidence check without a schema. |
| [ADR-037](adr/0037-core-api-for-review-and-result.md) | Core models for the review, the decision, and the result of an approval | The review model comes from a checked request with a bound token; the decision signs the response through a native signer with checks after each return; the result is a list of separate facts; the flows that need open decisions wait. |
| [ADR-038](adr/0038-candidate-decisions-and-trial-path.md) | Candidate decisions for the open items and the trial path of the main flows | Candidate options for the open items of 16 December 2026. [ADR-049](adr/0049-protocol-freeze.md#decisions) later decided the capsule backend, the capsule forms, the pairing and the trust encoding; the trial path is the crate `pact-trial` behind the feature `trial` of `pact-ffi`, which release builds do not enable. |
| [ADR-039](adr/0039-persistent-requests.md) | Persistent candidate exchange | Device identity, pins, request journal and self-revocation. |
| [ADR-040](adr/0040-release-payment-preview.md) | Release preview and admission | Shared input checks and local display of a draft. Candidate profiles block production exchange. |
| [ADR-041](adr/0041-verified-device-links.md) | Verified device links | Separate keys, proof of possession and a signed association. |
| [ADR-042](adr/0042-offline-carriers.md) | Offline carriers | File limits, system sharing and foreground Bluetooth LE. |
| [ADR-043](adr/0043-trial-data-recovery.md) | Data recovery | Restore history under a fresh identity and pair again. |
| [ADR-044](adr/0044-request-alerts.md) | Private request alerts | Local alerts and optional iPhone alerts without request details. |
| [ADR-045](adr/0045-device-continuity.md) | Deferred requests and device changes | Per-contact consent, manual evidence exchange, receive keys and replacement under a fresh identity. |
| [ADR-046](adr/0046-remote-contacts.md) | Remote contact checks | Exchange invitation files and verify both devices through a separate channel or a mutual witness. |
| [ADR-047](adr/0047-android-qr-decoders.md) | Android QR decoders | Camera frames, decoder selection and network controls in the debug app. |
| [ADR-048](adr/0048-release-journal.md) | Local release journal | Explicit upgrade, recovery and projection of committed states. |
| [ADR-049](adr/0049-protocol-freeze.md) | Decisions for the protocol freeze | Accepted. The 14 decisions, the open conditions and the steps of the freeze. |
| [ADR-050](adr/0050-remove-saved-devices.md) | Remove a saved device | Accepted for the trial. The user can delete a contact or a local block. Only a new pairing adds the device again. |
| [ADR-051](adr/0051-delivery-hints.md) | Contact lookup and message note | Candidate for the trial. The routing reference of a capsule suggests the saved contact, and a shared message starts with a note. The lookup proves nothing about the sender. |
| [ADR-052](adr/0052-trust-and-offline-recovery.md) | Trust changes and offline recovery | Trial trust events, device rotation, emergency copy and direct QR. |
| [ADR-053](adr/0053-new-request-types.md) | Request types for a call, new details and a second opinion | Candidate. The owner decided all eight questions: three new intent types and a remote pairing in the first version, with the full commitment in a verified chat, and more requests for remote contacts after 24 hours. The release crates have the codec and the vectors of the types. The trial offers `details_confirmation` and `payment_opinion`. No screen offers `call_check`. |
| [ADR-054](adr/0054-biometric-approval-key.md) | Optional biometric approval key | Draft. Version 1 gets a second approval key that works only with the current biometric set, set at a pairing. The result shows which key signed. The checks before acceptance are open, except [check 1](adr/0054-biometric-approval-key.md#results-of-check-1) on an iPhone with Face ID. |
| [ADR-055](adr/0055-ios-boot-identifier.md) | Boot identifier on iOS in shared memory | Accepted. iOS refuses `kern.bootsessionuuid`, so the first reader after a restart puts a random number in shared memory of the App Group. No test on an iPhone covers a clock change or a restart. |
| [ADR-056](adr/0056-ios-share-extension.md) | Share extension on iOS | Accepted for version 1, candidate for the trial. A separate process without keys gives one encrypted capsule to Pact through the App Group. The checks on an iPhone are open. |

## 21. Glossary

| Term | Meaning in Pact |
| --- | --- |
| PQC | Cryptography that is designed to resist known quantum attacks |
| KEM | A mechanism to establish a shared secret |
| AEAD | Encryption with an integrity check of the ciphertext and of additional data |
| AAD | Additional data that is authenticated but not encrypted |
| HPKE | A composition of KEM, KDF, and AEAD for encryption to a public key |
| Hybrid | A defined composition of a classical component and a PQ component |
| Bundle | A set of public keys and purposes that are registered together |
| Capsule | The encrypted container that carries one signed message to one recipient device |
| Carrier | A channel that moves capsule bytes; Pact trusts no carrier with content or identity |
| Trust head | The version and the hash of the identity-scope trust state of a sender, carried in each signed message |
| Key epoch | A version of the key state; not proof by itself that the state is current |
| Challenge | A fresh random value that binds the response to the current request |
| Intent | A structured action or claim with exact terms |
| Replay | A repeat of an earlier correct message |
| Rollback | A return to an old correct state |
| Downgrade | Forcing of a weaker profile or policy |
| Key confirmation | A check that the other party has access to the result of the secret establishment |
| Attestation | Verifiable evidence about a key or an environment, with a limited scope |
| FS | Forward secrecy: a limit on disclosure of the past after a specific compromise |
| PCS | Post-compromise security: restored protection of future exchange after the compromise ends |
| DEK | Data encryption key |
| Opaque handle | A reference to a key without export of its private material |
| Guardian | A member of the recovery policy who was appointed in advance |
| Quorum | The required number of independent permitted approvals |
| TOCTOU | A change of conditions between the check and the use of the result |

## 22. Primary sources and context

The external documentation was checked on 1 December 2026, unless an entry gives a different date. Dynamic pages of libraries and platforms can change. A release MUST also pin the versions of the SDKs, the sources, and the applied errata. A check of these statements against current sources is in the [technology review of 30 November 2026](research/2026-11-30-technology-review.md).

The cryptographic standards, drafts, and theoretical sources are listed in [CRYPTOGRAPHY.md §17](CRYPTOGRAPHY.md#17-primary-sources).

### 22.1. Apple

- [Secure Enclave ML-KEM-768][s-apple-mlkem] and [private key API][s-apple-mlkem-private].
- [Secure Enclave ML-DSA-87][s-apple-mldsa] and [private key API][s-apple-mldsa-private].
- [Quantum-secure workflows][s-apple-quantum].
- [Storing CryptoKit keys][s-apple-keychain].
- [WhenPasscodeSetThisDeviceOnly][s-apple-passcode], [biometryCurrentSet][s-apple-biometry], [userPresence][s-apple-presence].
- [Complete file protection][s-apple-complete] and [protected-data notification][s-apple-protected-data].
- [Data Protection entitlement][s-apple-default-dp], [Encrypting your app's files][s-apple-encrypting], and [Data Protection classes][s-apple-dp-classes].
- [File system directories and backups][s-apple-filesystem] and [isExcludedFromBackup][s-apple-backup-flag].
- [Enhanced Security][s-apple-enhanced], [its entitlements][s-apple-hardened-entitlements], and [helper extensions][s-apple-helper].
- [iOS 27 release notes][s-apple-ios27].
- [App Attest][s-apple-attest] and [validation of an attestation][s-apple-attest-validate].
- [Capture state][s-apple-capture] and [screenshot notification][s-apple-screenshot].
- [WWDC23: Keep up with the keyboard][s-apple-keyboard-process], [UIWindow.Level][s-apple-window-level], [FocusState][s-apple-focusstate], [spellCheckingType][s-apple-spellchecking], [writingToolsBehavior][s-apple-writing-tools], [SecureField][s-apple-securefield], [custom keyboards][s-apple-custom-keyboard], and [the keyboard extension point][s-apple-extension-point]; checked on 3 December 2026.
- [Wi-Fi Aware between iOS 26 and Android: developer reports][s-apple-wifiaware].
- [Core Bluetooth background processing][s-apple-ble-background].
- [attestKey][s-apple-attestkey], [CKSubscription][s-apple-cksubscription], and [encryption export regulations][s-apple-export].

### 22.2. Android

- [Android Keystore][s-android-keystore].
- [KeyGenParameterSpec][s-android-keygen] and [Builder][s-android-keygen-builder].
- [HPKE KemParameterSpec][s-android-hpke].
- [Biometric authorization][s-android-biometric].
- [Protected Confirmation][s-android-confirmation].
- [Key attestation][s-android-attestation].
- [Play Integrity][s-android-integrity] and its [classic request flow][s-android-integrity-classic].
- [Quick Share with iPhone][s-android-quickshare].
- [Developer verification][s-android-devverify].
- [Direct Boot][s-android-directboot] and [Auto Backup / transfers][s-android-backup].
- [Secure sensitive activities][s-android-screen].
- [Isolated service][s-android-service].
- [MTE][s-android-mte].
- [APK Signature Scheme v3.2][s-android-apk].
- [16 KB page sizes][s-android-pages].

### 22.3. Rust and tooling

- [UniFFI async / cancellation][s-uniffi] and [Gradle integration][s-uniffi-gradle].
- [Rust arm64e-apple-ios][s-rust-arm64e].
- [zeroize and the limits of memory clearing][s-zeroize].
- [Rust platform support][s-rust-platforms] and the [UniFFI changelog][s-uniffi-changelog].

### 22.4. Transport context

- [Cloudflare Radar: Post-Quantum Encryption][s-cloudflare] — the adoption status of PQ key exchange in observed HTTPS traffic.
- [Human Rights Watch: internet shutdowns in Russia][s-hrw-shutdowns] and [Filterwatch: internet shutdown in Iran][s-filterwatch-iran] — shutdowns in which only a list of permitted services stays reachable.
- [Filterwatch: audit of domestic messengers in Iran][s-filterwatch-messengers] and [Meduza: app removals in 2025][s-meduza-removals].
- [QR code capacity][s-qr-capacity], [Multipart UR][s-multipart-ur], and [RFC 9580: OpenPGP][s-rfc9580].
- [FBI IC3 public service announcement][s-fbi-psa], [Google Threat Intelligence Group: device-linking phishing][s-gtig-linking], and [habituation to security warnings][s-habituation].

### 22.5. Original discussion links

- [Your family should have a shared two-factor authentication code](https://shkspr.mobi/blog/2026/11/your-family-should-have-a-shared-two-factor-authentication-code/) — the product starting point.
- [Hacker News: discussion of the article](https://news.ycombinator.com/item?id=50687538) and [discussion of the Cloudflare Radar page](https://news.ycombinator.com/item?id=50693569) — links from the original context; the comments are not used as proof of cryptographic strength.

---

**The fixed direction of Pact:** common verifiable logic in Rust, native system mechanisms, individual device keys, and confirmation of an exact intent. Security is evaluated on the full path from the pairing with a contact to the durably stored result.

[s-apple-mlkem]: https://developer.apple.com/documentation/cryptokit/secureenclave/mlkem768.md
[s-apple-mlkem-private]: https://developer.apple.com/documentation/cryptokit/secureenclave/mlkem768/privatekey.md
[s-apple-mldsa]: https://developer.apple.com/documentation/cryptokit/secureenclave/mldsa87.md
[s-apple-mldsa-private]: https://developer.apple.com/documentation/cryptokit/secureenclave/mldsa87/privatekey.md
[s-apple-quantum]: https://developer.apple.com/documentation/cryptokit/enhancing-your-app-s-privacy-and-security-with-quantum-secure-workflows.md
[s-apple-keychain]: https://developer.apple.com/documentation/cryptokit/storing-cryptokit-keys-in-the-keychain.md
[s-apple-passcode]: https://developer.apple.com/documentation/security/ksecattraccessiblewhenpasscodesetthisdeviceonly.md
[s-apple-biometry]: https://developer.apple.com/documentation/security/secaccesscontrolcreateflags/biometrycurrentset.md
[s-apple-presence]: https://developer.apple.com/documentation/security/secaccesscontrolcreateflags/userpresence.md
[s-apple-complete]: https://developer.apple.com/documentation/foundation/fileprotectiontype/complete.md
[s-apple-default-dp]: https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.developer.default-data-protection.md
[s-apple-encrypting]: https://developer.apple.com/documentation/uikit/encrypting-your-app-s-files.md
[s-apple-dp-classes]: https://support.apple.com/guide/security/data-protection-classes-secb010e978a/web
[s-apple-protected-data]: https://developer.apple.com/documentation/uikit/uiapplication/protecteddatawillbecomeunavailablenotification.md
[s-apple-filesystem]: https://developer.apple.com/documentation/foundation/using-the-file-system-effectively.md
[s-apple-backup-flag]: https://developer.apple.com/documentation/foundation/urlresourcevalues/isexcludedfrombackup.md
[s-apple-enhanced]: https://developer.apple.com/documentation/xcode/enabling-enhanced-security-for-your-app.md
[s-apple-helper]: https://developer.apple.com/documentation/xcode/creating-enhanced-security-helper-extensions.md
[s-apple-hardened-entitlements]: https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.security.hardened-process.md
[s-apple-ios27]: https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes.md
[s-apple-attest]: https://developer.apple.com/documentation/devicecheck/establishing-your-app-s-integrity.md
[s-apple-capture]: https://developer.apple.com/documentation/uikit/uitraitcollection/scenecapturestate.md
[s-apple-screenshot]: https://developer.apple.com/documentation/uikit/uiapplication/userdidtakescreenshotnotification.md
[s-apple-keyboard-process]: https://developer.apple.com/videos/play/wwdc2023/10281/
[s-apple-window-level]: https://developer.apple.com/documentation/uikit/uiwindow/level.md
[s-apple-focusstate]: https://developer.apple.com/documentation/swiftui/focusstate.md
[s-apple-spellchecking]: https://developer.apple.com/documentation/uikit/uitextinputtraits/spellcheckingtype.md
[s-apple-writing-tools]: https://developer.apple.com/documentation/swiftui/view/writingtoolsbehavior(_:).md
[s-apple-securefield]: https://developer.apple.com/documentation/swiftui/securefield.md
[s-apple-custom-keyboard]: https://developer.apple.com/library/archive/documentation/General/Conceptual/ExtensibilityPG/CustomKeyboard.html
[s-apple-extension-point]: https://developer.apple.com/documentation/uikit/uiapplication/extensionpointidentifier/keyboard.md
[s-apple-attest-validate]: https://developer.apple.com/documentation/devicecheck/validating-apps-that-connect-to-your-server.md
[s-apple-attestkey]: https://developer.apple.com/documentation/devicecheck/dcappattestservice/attestkey(_:clientdatahash:completionhandler:).md
[s-apple-ble-background]: https://developer.apple.com/library/archive/documentation/NetworkingInternetWeb/Conceptual/CoreBluetooth_concepts/CoreBluetoothBackgroundProcessingForIOSApps/PerformingTasksWhileYourAppIsInTheBackground.html
[s-apple-cksubscription]: https://developer.apple.com/documentation/cloudkit/cksubscription.md
[s-apple-export]: https://developer.apple.com/documentation/security/complying-with-encryption-export-regulations.md
[s-android-devverify]: https://developer.android.com/developer-verification
[s-apple-export-key]: https://developer.apple.com/documentation/bundleresources/information-property-list/itsappusesnonexemptencryption
[s-rust-platforms]: https://github.com/rust-lang/rust/blob/master/src/doc/rustc/src/platform-support.md
[s-uniffi-changelog]: https://github.com/mozilla/uniffi-rs/blob/v0.33.0/CHANGELOG.md
[s-qr-capacity]: https://www.qrcode.com/en/about/versionPage/versionPage31_40.html
[s-multipart-ur]: https://github.com/BlockchainCommons/Research/blob/master/papers/bcr-2024-001-multipart-ur.md
[s-rfc9580]: https://www.rfc-editor.org/rfc/rfc9580.txt
[s-meduza-removals]: https://meduza.io/en/news/2026/05/25/apple-removed-1-213-apps-at-russia-s-internet-regulator-s-request-in-2025
[s-filterwatch-messengers]: https://filter.watch/english/2024/12/17/investigative-report-december-iranian-messaging-apps/
[s-fbi-psa]: https://www.ic3.gov/PSA/2024/PSA241203
[s-gtig-linking]: https://cloud.google.com/blog/topics/threat-intelligence/russia-targeting-signal-messenger
[s-habituation]: https://aisel.aisnet.org/misq/vol42/iss2/3
[s-apple-wifiaware]: https://developer.apple.com/forums/thread/790195
[s-android-integrity-classic]: https://developer.android.com/google/play/integrity/classic
[s-android-quickshare]: https://www.android.com/intl/en_ie/quick-share/with-iphone/
[s-hrw-shutdowns]: https://www.hrw.org/news/2026/03/31/russia-internet-shutdowns-escalate
[s-filterwatch-iran]: https://filter.watch/english/2026/03/10/investigative-report-irans-strategic-internet-shutdown-of-february-28/
[s-android-keystore]: https://developer.android.com/privacy-and-security/keystore
[s-android-keygen]: https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec
[s-android-keygen-builder]: https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder
[s-android-hpke]: https://developer.android.com/reference/android/crypto/hpke/KemParameterSpec
[s-android-biometric]: https://developer.android.com/identity/sign-in/biometric-auth
[s-android-confirmation]: https://developer.android.com/privacy-and-security/security-android-protected-confirmation
[s-android-attestation]: https://developer.android.com/privacy-and-security/security-key-attestation
[s-android-integrity]: https://developer.android.com/google/play/integrity/overview
[s-android-directboot]: https://developer.android.com/privacy-and-security/direct-boot
[s-android-backup]: https://developer.android.com/identity/data/autobackup
[s-android-screen]: https://developer.android.com/security/fraud-prevention/activities
[s-android-a11y-sensitive]: https://developer.android.com/reference/android/view/View#setAccessibilityDataSensitive(int)
[s-android-clip-sensitive]: https://developer.android.com/reference/android/content/ClipDescription#EXTRA_IS_SENSITIVE
[s-android-service]: https://developer.android.com/guide/topics/manifest/service-element
[s-android-mte]: https://developer.android.com/ndk/guides/arm-mte
[s-android-apk]: https://source.android.com/docs/security/features/apksigning/v3-2
[s-android-pages]: https://developer.android.com/guide/practices/page-sizes
[s-uniffi]: https://mozilla.github.io/uniffi-rs/latest/futures.html
[s-uniffi-gradle]: https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html
[s-rust-arm64e]: https://doc.rust-lang.org/nightly/rustc/platform-support/arm64e-apple-ios.html
[s-zeroize]: https://docs.rs/zeroize/latest/zeroize/
[s-cloudflare]: https://radar.cloudflare.com/post-quantum
