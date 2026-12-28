<!-- SPDX-License-Identifier: MPL-2.0 -->

# Release readiness

**Production exchange is closed.** The main Release apps have a local vault and journal, build diagnostics, practice screens and a payment preview. A preview has no operation ID and cannot authorize a payment. Use only test data in the main trial and the separate Stage B apps.

This checklist tracks the [release conditions](ARCHITECTURE.md#17-security-verification-and-release-conditions) and the [release boundary](adr/0039-persistent-requests.md#release-boundary). See the [implementation status](IMPLEMENTATION-STATUS.md) for available features and the [roadmap](ROADMAP.md) for planned work. A feature in a trial build does not satisfy a release condition by itself.

## Current controls

The [Rust policy](../crates/pact-ffi/src/approval.rs) reads the [compiled profile registry](../crates/pact-types/src/profile.rs). It returns `can_exchange = false` and lists all three profiles as blockers. An app setting, an external packet or the trial feature cannot grant admission. A change to the profile states needs an explicit decision in Rust under [ADR-040](adr/0040-release-payment-preview.md).

| Profile | Current state | What the state permits |
| --- | --- | --- |
| `Pact-Sign-1` | `Candidate` | Test the signature path in the trial. |
| `Pact-Seal-2` | `Candidate` | Test encrypted capsules in the trial. |
| `Pact-Vault-1` | `ImplementedCandidate` | Use local encrypted storage. This does not admit the other profiles. |

Keep the candidate journal separate from the release vault. Never import trial pins or decisions as trusted production data. The [trial journal version](adr/0045-device-continuity.md#storage-and-acceptance) and the [local vault formats](VAULT-AND-ARCHIVE.md#which-format-applies) have separate version numbers and migration rules.

The [P7 checks](ROADMAP.md#p7-local-journal-and-recovery) cover local storage, shared guidance and file handling. The [file relay](../tools/compatibility/README.md#trial-file-relay-without-phones) uses host test keys. A passing run gives no evidence of authorization on a phone. The [consistency tests](../tools/test_mobile_readiness.py) compare the profile inventory, build reports and lifecycle cases.

For mobile changes, run the [interface and continuity cases](DEVICE-TEST-PLAN.md#interface-and-continuity-checks) against the intended build. Record the display state, text size and platform. A snapshot can show wrapping or clipping. It cannot establish camera interoperability, spoken output or device authorization.

## Open conditions and evidence

The following items remain open for production. Close each item against the relevant revision and build. Link to the decision, report or test result. Record the scope and any remaining limitation. A plan or a passing local build alone cannot close these items.

### Protocol and exchange

- [ ] **Device spike before freeze.** Compare providers against the [selection criteria](CRYPTOGRAPHY.md#141-selection-criteria). Run the [Stage B contact check](DEVICE-TEST-PLAN.md#stage-b) on physical iOS and Android devices. Record provider compatibility, key restrictions, prompt count, exact signed terms, verification and commit behavior.
- [ ] **Owner decisions.** Resolve the applicable [open decisions](ARCHITECTURE.md#19-decisions-to-finalize-before-production) and [candidate choices](adr/0038-candidate-decisions-and-trial-path.md). The [14 protocol decisions](adr/0049-protocol-freeze.md#decisions) and the [four additional decisions](adr/0049-protocol-freeze.md#additional-decisions) are accepted. Resolve storage, clock rules and trial background behavior. Follow the [profile change rules](INVARIANTS.md#invariants).
- [ ] **Stage A freeze.** Complete the [field registry and profiles](../protocol/README.md), signed bytes, bundle hashes, proof of key possession, direct key confirmation, trust model and threat analysis. Include the [pairing model](ARCHITECTURE.md#172-protocol-attacks) and shared [positive and negative vectors](CRYPTOGRAPHY.md#15-mandatory-cross-platform-vectors). Record the frozen versions. [ADR-049](adr/0049-protocol-freeze.md) lists what exists and what is open. Then complete the [analysis of the frozen profile](ARCHITECTURE.md#177-external-review).
- [ ] **Persistent exchange.** Review the [schema 3 storage candidate](adr/0048-release-journal.md). Approve the production schema, migration, capacity, retention and rollback rules. Verify revocation, recovery and trust conflicts. Version 1 has no [recipient key change](RECIPIENT-KEY-LIFECYCLE.md#acceptance-cases) ([decision 8](adr/0049-protocol-freeze.md#decisions)). The [trial log and device rotation](adr/0052-trust-and-offline-recovery.md) still need production review and device evidence.
- [ ] **[Stage C](ARCHITECTURE.md#183-stage-c-limited-first-version) implementation.** Verify the approved Rust exchange, native key providers, bindings and both release clients together. Check that the review matches the signed terms and that storage commits before publication. Verify each carrier, including QR transfer of a request and reply. A pairing scan does not cover this path. Keep trial code and test credentials out of the release artifacts.

### Acceptance and distribution

- [ ] **Physical acceptance.** Run the [device plan](DEVICE-TEST-PLAN.md) for each applicable build. Include the [KeyMint and vault results](ARCHITECTURE.md#1741-android-biometric-enrollment-and-the-vault-wrapping-key), device protection, transport failures, clock changes and interrupted operations. Repeat relevant workflows on the production implementation before making a production claim.
- [ ] **Failure and recovery tests.** Cover the [fault injection points](ARCHITECTURE.md#173-fault-injection) and [negative tests](ARCHITECTURE.md#175-fuzzing-and-negative-tests). Retain results for replay, duplicate delivery, interrupted writes, migration and loss of storage space. A failure must not create a new approval.
- [ ] **External review.** Before Stage D, obtain the implementation audit of Rust and both native clients. Cover recovery, trust governance, display of signed terms, memory, side channels and parsers. Record fixes and verify the withdrawal process as specified in [external review](ARCHITECTURE.md#177-external-review).
- [ ] **Build and updates.** Record the toolchain, dependencies, feature flags, software bill of materials and [supply chain checks](ARCHITECTURE.md#176-supply-chain). Verify signing isolation, supported update paths and withdrawal of affected versions. Compare reproducible parts of the artifacts.
- [ ] **Distribution.** Check the [store and distribution decisions](ARCHITECTURE.md#168-distribution-of-the-application), export documentation and privacy declarations against the shipped capabilities. If the optional [CloudKit path](adr/0044-request-alerts.md) is in scope, resolve service data, access rules, removal, quotas, tag rotation and disclosure before enabling it.

## Verify the current release boundary

Run these commands from the repository root with the [pinned tools](../tools/README.md). They check the **current closed policy**. They do not enable production exchange.

```sh
cargo test -p pact-ffi --locked approval::tests
cargo test -p pact-ffi --locked --features trial approval::tests
python3 tools/check_release_features.py
python3 tools/check.py --all --slow --list
```

1. Check that the [policy tests](../crates/pact-ffi/src/approval/tests.rs) ran in each configuration. A preview must leave the blocking profiles unchanged. With the trial feature, the two previews must agree.
2. The [dependency check](../tools/check_release_features.py) must find no trial package, trial feature or test feature in the release graph.
3. The last command only lists checks. Run `python3 tools/check.py --all --slow` on a configured host or inspect the corresponding [workflow runs](../.github/workflows) for the same commit. The [iOS checks](../apps/ios/README.md#scripts) inspect the Release executable with the release framework and again with the trial framework. The [artifact check](../tools/check_release_artifacts.py) scans the app bundle and the [Android release APK and AAB](../apps/android/README.md#build-and-check-notes) for known trial and test markers. These unsigned builds give no evidence of installation or signing.
4. Record the commit, build configuration, artifact identity, checks and exit codes. Keep [device evidence](DEVICE-TEST-PLAN.md#evidence-for-each-run), external reviews and release decisions separate. Report missing or skipped checks explicitly.
