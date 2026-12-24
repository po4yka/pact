<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: Invariants and Contribution Rules

This document collects the rules that each change of Pact follows. Each rule gives the section of the specification that has the full text and the reason. When the code and the specification disagree, or the specification is silent, the project owner decides, and the specification changes in the same change as the behavior. `docs/ARCHITECTURE.md` §19 lists the decisions that are not final.

## Invariants

1. **Rust decides.** Each protocol and trust decision is in `crates/`. Swift and Kotlin show immutable models from Rust and call platform APIs. (ARCHITECTURE §4.2, §15)
2. **Both signatures.** A signed object is valid only with a valid ECDSA P-256 signature and a valid ML-DSA-87 signature. (CRYPTOGRAPHY §7)
3. **Fail closed.** An unknown profile, message type, or critical field, an RNG error, a provider error, or a timeout rejects the operation. The reaction to an error is a rejection, never a weaker algorithm, a software key, or a different library. (CRYPTOGRAPHY §3.6, §14.3)
4. **Profiles are pinned.** A change of an algorithm, a parameter, an encoding, or a domain separation label is a new profile. It needs a specification change and the approval of the project owner. (CRYPTOGRAPHY §3)
5. **Compose, do not invent.** Cryptographic primitives come from the selected libraries and platform providers. Code combines them only as CRYPTOGRAPHY.md specifies.
6. **Sign exact bytes.** The path is typed intent → deterministic CBOR → `ToBeSigned`. The application API has typed operations only. Signing providers are internal and operate only after a permitted state transition. (CRYPTOGRAPHY §5, §7; ARCHITECTURE §15.1)
7. **Commit, then release.** A result is durably committed before the UI shows it or the transport sends it. A redelivery sends the stored bytes. (ARCHITECTURE §9)
8. **Typed identifiers.** `RequestId`, `DeviceId`, `KeyBundleHash`, and `OperationId` are distinct types. (ARCHITECTURE §4.4)
9. **Limits first.** A parser enforces depth, count, and size limits before it allocates, and it rejects a non-canonical encoding. (CRYPTOGRAPHY §5)
10. **Secrets stay contained.** Secrets use dedicated types that are zeroized explicitly and have no `Debug`, `Display`, or log output. Randomness comes from the system CSPRNG through the entropy provider. A test RNG and test profiles compile only into test builds. (ARCHITECTURE §15.7; CRYPTOGRAPHY §14.4)
11. **Safe FFI.** Errors are typed. A panic stops at the boundary. No Rust lock is held during a native prompt. Rust checks the `OperationToken` again after each asynchronous return. (ARCHITECTURE §15.4, §15.6)
12. **New device, new keys.** Private keys are not copied, exported, or backed up. Sensitive state is excluded from each backup and transfer direction. (ARCHITECTURE §11, §13.4, §14.8)
13. **No backend.** Pact is two mobile applications and uses only local devices. A change MUST NOT add a server that Pact operates, an account, a paid service, or a required network endpoint. A free service of the Apple or Google platform is permitted only as an optional aid: no function depends on it. It needs a specification change and the approval of the project owner. (ARCHITECTURE §1.4, §16.1)

## Claims

User-facing text and documents state each verified fact separately: who answered, what was confirmed, how fresh the answer is, and how current the key data is (ARCHITECTURE §1.3, §16.5). A candidate construction is called a candidate.

Pact never claims absolute security. Text such as "unbreakable", "fraud is impossible", "the transfer is safe", or "quantum-proof" is a defect. `tools/check_claims.py` finds these words in the string resources and in the string literals of the app sources. It cannot judge a sentence, so a reviewer must also read each new user-facing sentence.

## Conventions

- **Language:** code, comments, documents, and commit messages are in English. The translations of the application texts, and the data and the tests that check them, can be in other languages. [DESIGN.md §6.1](DESIGN.md#61-languages-and-formats) gives the steps to add a language.
- **Layout:** new directories use the names in ARCHITECTURE §4.5.
- **Dependencies:** a new dependency or a change of a pin needs the approval of the project owner. A cryptographic dependency also needs the evaluation in CRYPTOGRAPHY §14.1. `tools/check_pins.py` rejects a version that is not exact.
- **`unsafe`:** `unsafe` outside `pact-ffi` needs the approval of the project owner. Each block has a `// SAFETY:` comment that proves its preconditions.
- **Comments:** `tools/check_comments.py` rejects ordinary comments. See the [permitted comments](STATIC-ANALYSIS.md#67-comments). A decision goes into an ADR in `docs/adr/`, and a workaround goes into an issue.
- **Specification text:** short declarative sentences in Simplified Technical English. `MUST`, `MUST NOT`, and `SHOULD` are requirement keywords.

## Checks

`python3 tools/check.py` runs the default local checks for each affected area. The runner lists CI-only commands separately. `--list` prints the commands, `--area <name>` selects an area, and `--slow` adds the checks that need a pinned nightly, a simulator, Go, or a long build: Miri, fuzzing, the Go reference exchanges, the simulator tests, the Stage B applications, detekt, and the release builds. The setup of each toolchain is in `apps/android/README.md`, `apps/ios/README.md`, and `tools/README.md`. Each workflow pins its tool versions, and CI decides when a local version gives a different result.

When a change affects a user action, check the [user guide](USER-GUIDE.md) and [implementation status](IMPLEMENTATION-STATUS.md) for both builds. The [device test plan](DEVICE-TEST-PLAN.md) records the physical checks separately from CI. Use the [release checklist](RELEASE-READINESS.md) to distinguish a candidate path from production approval.

For a documentation change, check the [documentation index](README.md), the affected build instructions and the linked source. Keep dated observations and decisions tied to their original scope. Use the [selection rules](../tools/README.md#select-checks) to see which checks a path triggers.

The checks cannot decide these rules:

- After a change of `crates/pact-ffi`, `tools/packaging/generate-bindings.sh --write` regenerates the Kotlin and Swift bindings, and the generated files go into the same commit as the Rust change.
- A change of protocol, codec, or cryptographic code includes positive and negative test vectors (CRYPTOGRAPHY §15).
- A change of behavior updates the specification in the same change.
- A suppression has a reason in the source, and the linters have no baseline files. The [comment budget](STATIC-ANALYSIS.md#67-comments) is a separate limit. A false finding of typos goes into `_typos.toml` with a reason.
