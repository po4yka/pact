# Pact

Pact verifies trusted contacts and confirms specific intents with signed, end-to-end encrypted requests and responses. The design is a Rust core with native iOS (SwiftUI) and Android (Compose) clients.

**Status:** specification stage. The repository contains documents only. No code and no build system exist yet.

## The specification leads

- `docs/CRYPTOGRAPHY.md` — read before you write code that hashes, signs, encrypts, derives keys, or encodes wire bytes.
- `docs/ARCHITECTURE.md` — read before you change components, the trust model, protocol flows, the state machine, storage, the FFI boundary, platform code, or the carriers.

The constructions in these documents are candidates, not a frozen wire format. When the code and the specification disagree, or the specification is silent, stop and ask the user. A change of behavior updates the specification in the same change.

`docs/ARCHITECTURE.md` §19 lists the decisions that are not final. When a task depends on one of them, ask the user for the decision.

## Invariants

Each line is a rule of the specification. The section reference gives the full text and the reason.

1. **Rust decides.** Each protocol and trust decision is in `crates/`. Swift and Kotlin show immutable models from Rust and call platform APIs. (ARCHITECTURE §4.2, §15)
2. **Both signatures.** A signed object is valid only with a valid ECDSA P-256 signature and a valid ML-DSA-87 signature. (CRYPTOGRAPHY §7)
3. **Fail closed.** An unknown profile, message type, or critical field, an RNG error, a provider error, or a timeout rejects the operation. The reaction to an error is a rejection, never a weaker algorithm, a software key, or a different library. (CRYPTOGRAPHY §3.6, §14.3)
4. **Profiles are pinned.** A change of an algorithm, a parameter, an encoding, or a domain separation label is a new profile. It needs a specification change and the approval of the user. (CRYPTOGRAPHY §3)
5. **Compose, do not invent.** Cryptographic primitives come from the selected libraries and platform providers. Code combines them only as CRYPTOGRAPHY.md specifies.
6. **Sign exact bytes.** The path is typed intent → deterministic CBOR → `ToBeSigned`. The application API has typed operations only. Signing providers are internal and operate only after a permitted state transition. (CRYPTOGRAPHY §5, §7; ARCHITECTURE §15.1)
7. **Commit, then release.** A result is durably committed before the UI shows it or the transport sends it. A redelivery sends the stored bytes. (ARCHITECTURE §9)
8. **Typed identifiers.** `RequestId`, `DeviceId`, `KeyBundleHash`, and `OperationId` are distinct types. (ARCHITECTURE §4.4)
9. **Limits first.** A parser enforces depth, count, and size limits before it allocates, and it rejects a non-canonical encoding. (CRYPTOGRAPHY §5)
10. **Secrets stay contained.** Secrets use dedicated types that are zeroized explicitly and have no `Debug`, `Display`, or log output. Randomness comes from the system CSPRNG through the entropy provider. A test RNG and test profiles compile only into test builds. (ARCHITECTURE §15.7; CRYPTOGRAPHY §14.4)
11. **Safe FFI.** Errors are typed. A panic stops at the boundary. No Rust lock is held during a native prompt. Rust checks the `OperationToken` again after each asynchronous return. (ARCHITECTURE §15.4, §15.6)
12. **New device, new keys.** Private keys are not copied, exported, or backed up. Sensitive state is excluded from each backup and transfer direction. (ARCHITECTURE §11, §13.4, §14.8)
13. **No backend.** Pact is two mobile applications. A change that adds a server, an account, a push service, or a required network endpoint needs a specification change and the approval of the user. (ARCHITECTURE §1.4, §16.1)

## Claims

User-facing text and documents state each verified fact separately: who answered, what was confirmed, how fresh the answer is, and how current the key data is (ARCHITECTURE §1.3, §16.5). A candidate construction is called a candidate.

Pact never claims absolute security. Text such as "unbreakable", "fraud is impossible", "the transfer is safe", or "quantum-proof" is a defect.

## Conventions

- **Language:** all files are in English: code, comments, documents, and commit messages.
- **License:** MPL-2.0 covers the whole repository, documents included. Each hand-written source file starts with `SPDX-License-Identifier: MPL-2.0` in the comment syntax of the language, for example `// SPDX-License-Identifier: MPL-2.0`.
- **Layout:** new directories use the names in ARCHITECTURE §4.5.
- **Dependencies:** ask the user before you add a dependency. Pin the exact version. A cryptographic dependency also needs the evaluation in CRYPTOGRAPHY §14.1.
- **`unsafe`:** it is limited to the FFI boundary. Each block has a `// SAFETY:` comment. Ask the user before you add `unsafe` in a different crate.
- **Specification text:** short declarative sentences in Simplified Technical English. `MUST`, `MUST NOT`, and `SHOULD` are requirement keywords.

## Verification

- No build, test, or lint commands exist yet. The change that adds the build system also records its commands in this section.
- A change of protocol, codec, or cryptographic code includes positive and negative test vectors (CRYPTOGRAPHY §15).
- A change of a document keeps each relative link and section anchor valid. The two specification documents refer to each other by section number.
