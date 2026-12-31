<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact roadmap

The P numbers group engineering work. The [architecture stages A to D](ARCHITECTURE.md#18-implementation-sequence) set the conditions for release. A merged feature can still need device tests, a protocol decision or independent review. See [what works in each build](IMPLEMENTATION-STATUS.md).

## Merged in the main apps

| Work | Delivered | Scope |
| --- | --- | --- |
| [P0 · #181](https://github.com/po4yka/pact/pull/181) | Persistent contacts, signed contact checks and payment claims, history, local blocks and self-revocation | [Trial journal](adr/0039-persistent-requests.md). Release has a [local payment preview](adr/0040-release-payment-preview.md). |
| [P1 · #182](https://github.com/po4yka/pact/pull/182) | [Device links](adr/0041-verified-device-links.md), [files, sharing and Bluetooth LE](adr/0042-offline-carriers.md), [archive recovery](adr/0043-trial-data-recovery.md) | Trial. Restored history gives no signing authority. |
| [P2 · #184](https://github.com/po4yka/pact/pull/184) | [Request alerts](adr/0044-request-alerts.md), [family actions and device proposals](../protocol/schemas/approval-request.md#action-approval) | Trial. Remote alerts need two iPhones and a provisioned build. |
| [P3 · #185](https://github.com/po4yka/pact/pull/185) | [Deferred requests, introductions, a trust circle, receive key changes and guided replacement](adr/0045-device-continuity.md) | Trial. The user transfers evidence manually and changes one relationship at a time. |

## P4 · Main trial

[ADR-052](adr/0052-trust-and-offline-recovery.md) describes the trial policy and its limits. Run these acceptance cases on [physical devices](DEVICE-TEST-PLAN.md#p4-trust-and-recovery) before drawing conclusions about usability or compatibility.

| Work | Depends on | What to demonstrate |
| --- | --- | --- |
| P4.1 · Trust history | [Event and trust head rules](ARCHITECTURE.md#114-limit-of-offline-revocation) | Two phones exchange missing signed events. Both clients distinguish a newer state, an old state, a conflict and a possible rollback. An offline peer reports only the facts it knows. |
| P4.2 · Trusted devices | P4.1 and an agreed [admission policy](ARCHITECTURE.md#111-adding-a-second-device) | A permitted device can revoke a lost phone. Contacts check the event against the previous policy and apply restrictions. A proposal, a scan or a sign-in alone grants no authority. |
| P4.3 · Receive key lifecycle | P4.1 and the [route and key rules](RECIPIENT-KEY-LIFECYCLE.md) | Change the receive key across relationships. Enforce the device limit on key generations. Test offline peers, a second change, restart, emergency closure and queued messages. |
| P4.4 · Offline emergency copy | [Self-revocation scope](ARCHITECTURE.md#119-self-revocation-for-a-user-with-one-device) and a reviewed paper format | Prepare and check a printable set of QR codes. After loss, scan the set on another phone. Reject incomplete or mixed sets. Keep the archive, its key and the signed event separate. |
| P4.5 · Everyday use | Trust states from P4.1 and the [interface rules](DESIGN.md#101-open-items) | Test recovery guidance and the reasons for interrupted transfers. Evaluate an optional count of pending requests and shortcuts to prepare a request. Check the limits of each platform. Keep decisions inside the protected app. |
| P4.6 · Direct QR | [Multipart codec](../crates/pact-trial/src/qr/mod.rs) and native cameras | Send an encrypted request and reply by animated QR. Test frame loss, limits, interrupted scans and replay through another carrier. |

## P5-A · Work without phones

[ADR-048](adr/0048-release-journal.md) covers the release vault journal and the remaining limits. R1–R5 add local storage, migration, restart recovery, repeat delivery and a read-only view for both clients. R6 and R9 share payment and deadline cases. R7 and R8 test failures and old formats. R10 checks packaged release products. The [physical checks](DEVICE-TEST-PLAN.md) and protocol decisions below remain open.

## P6 and P7

P6 improved navigation, review screens and accessibility in both clients. Use the [user guide](USER-GUIDE.md) to check the current flows.

### P7 local journal and recovery

| Work | Implementation and evidence | Limit |
| --- | --- | --- |
| P7.1 | [Shared operation guidance](../crates/pact-ffi/src/lifecycle.rs) covers 14 stages. | A suggested action grants no permission. |
| P7.2 | [Explicit journal preparation](adr/0048-release-journal.md#atomic-upgrade) and local views on both platforms. | A format 3 vault can exclude older apps. |
| P7.3 | [Capacity and cleanup](adr/0048-release-journal.md#local-formats-and-limits) include reserved space and manual confirmation. | Cleanup preserves event slots and replay evidence. |
| P7.4 | [Time checkpoints](adr/0048-release-journal.md#clock-continuity) use UTC, boot identity and elapsed time. | Older records keep their original rules. |
| P7.5 | [Common lifecycle cases](../crates/pact-test-vectors/vectors/lifecycle.txt) run through Rust and both bindings. | Test data must stay out of release packages. |
| P7.6 | [Contact search and private aliases](USER-GUIDE.md#find-a-contact-and-resume-work) keep the device name visible. | Trial only. An alias gives no trust. |
| P7.7 | [Recovery tasks](../crates/pact-trial/src/recovery.rs) come from the unlocked journal. | Trial only. No automatic delivery. |
| P7.8 | [Diagnostics](USER-GUIDE.md#local-journal-and-diagnostics) show a report before sharing. | Build information only. |
| P7.9 | [Two and three participants and a virtual file relay](../tools/compatibility/README.md#trial-file-relay-without-phones). | The host uses test signers. |
| P7.10 | [Readiness checks](../tools/test_mobile_readiness.py) link the documented scope to the code. | Device and release conditions stay open. |

## Mobile changes after P7

These changes apply to the main apps. They do not change the production admission policy.

| Area | Merged behavior | How to check it |
| --- | --- | --- |
| Interface and motion | [#198](https://github.com/po4yka/pact/pull/198) and [#200](https://github.com/po4yka/pact/pull/200) use a common seal in the icons, guide and app. | Check [motion and reduced motion](PERFORMANCE.md) separately from the device exchange. |
| Decisions and display changes | [#205](https://github.com/po4yka/pact/pull/205), [#209](https://github.com/po4yka/pact/pull/209), [#210](https://github.com/po4yka/pact/pull/210) and [#213](https://github.com/po4yka/pact/pull/213) cover request review, pairing and continuity of input on iPhone Duo. | Change the display during entry and review. Verify the terms again before approval. |
| Directory | [#211](https://github.com/po4yka/pact/pull/211) and [#212](https://github.com/po4yka/pact/pull/212) cover names after unlock and the new contact mark. | Check the name, fingerprint and mark. Lock the directory and check the root screen. |
| Practice and accessibility | [#214](https://github.com/po4yka/pact/pull/214) and [#218](https://github.com/po4yka/pact/pull/218) add replay, return to the entry point, distinct resend actions and layouts for large text and folds. | Run the [device checks](DEVICE-TEST-PLAN.md#interface-and-continuity-checks) in the languages of the plan. |
| Audit corrections | [#220](https://github.com/po4yka/pact/pull/220), [#221](https://github.com/po4yka/pact/pull/221), [#227](https://github.com/po4yka/pact/pull/227) and [#281](https://github.com/po4yka/pact/pull/281) correct the sheets, the archive key, the result screen, the lock reasons, the time limits and the rejected values. | Keep the archive key visible while you open another app. Let a request expire. Read the reason after a lock. |
| Languages | [#242](https://github.com/po4yka/pact/pull/242), [#246](https://github.com/po4yka/pact/pull/246), [#254](https://github.com/po4yka/pact/pull/254), [#255](https://github.com/po4yka/pact/pull/255), [#274](https://github.com/po4yka/pact/pull/274) and [#279](https://github.com/po4yka/pact/pull/279) give both apps 31 languages and a right-to-left layout for Arabic and Hebrew. | Compare codes, amounts and accounts on two phones with different languages (case UI7). |
| Saved devices | [#258](https://github.com/po4yka/pact/pull/258) removes a saved device and lists the blocked devices ([ADR-050](adr/0050-remove-saved-devices.md)). | Block, remove and pair again (case P0.4). |
| Received messages | [#259](https://github.com/po4yka/pact/pull/259) finds the contact of a received capsule and adds a note to the shared text ([ADR-051](adr/0051-delivery-hints.md)). | Paste a message of a different contact and of an unknown sender (case P1.5). |
| Old iOS keys | [#280](https://github.com/po4yka/pact/pull/280) lets the user delete keys that stay after the app is deleted. | Install again on a test iPhone (case H7). |

### Follow-up to the simulator checks

The [21 December report](research/2026-12-21-simulator-checks.md#defects) records the original findings. Use this table to select regression checks on a later build. It does not record physical device acceptance.

| Finding | Change | Repeat on the target build |
| --- | --- | --- |
| S1, S2 | [Android pairing](https://github.com/po4yka/pact/pull/210) starts a fresh exchange after unlock and centers the camera preview. | Reject a comparison. Cancel the next unlock, then try again. Check the preview in both orientations. |
| S3, S4 | [iOS pairing](https://github.com/po4yka/pact/pull/210) explains scanner failure and scrolls to the final action in the large text test. | Check denied camera access separately from an unavailable scanner. Complete both comparisons at maximum text size. |
| S5 | [Payment and proposal drafts](https://github.com/po4yka/pact/pull/209) survive a display change. [Remote checks](https://github.com/po4yka/pact/pull/213) also keep input within the current step. | Open Duo during entry. Check that a change of display and a lock have different effects. |
| S6, S7, S8 | [Reading position and pairing](https://github.com/po4yka/pact/pull/210) and [fold layout](https://github.com/po4yka/pact/pull/218) address the fold, scroll position and first action. | Check the QR margin, current row and first pairing action. Repeat on the outer display in Russian. |

The [archive key](../apps/ios/Packages/PactRequests/Sources/PactRequests/ArchivePanel.swift) stays in the sheet. Do not assume that it survives a change of display. Test this separately from payment drafts.

## P5 · Proposed release work

Use the [release checklist](RELEASE-READINESS.md) to track evidence. The order below describes dependencies. It does not authorize a change to the profile registry.

1. **P5.1 · Device checks.** Run the non-production Stage B exchange first. Record platform behavior and resolve the choices that need hardware. Test the main trial separately.
2. **P5.2 · Protocol freeze.** Complete the Stage A registry, formats, trust model, threat analysis and shared vectors. Specify the [remote pairing of the first version](adr/0053-new-request-types.md#remote-pairing-in-version-1) and the [three new request types](adr/0053-new-request-types.md#proposed-types). Resolve the [open decisions](ARCHITECTURE.md#19-decisions-to-finalize-before-production). [ADR-049](adr/0049-protocol-freeze.md) lists the state of each result, the accepted decisions of the owner and the steps of the freeze. [#245](https://github.com/po4yka/pact/pull/245) completed its label change: the trial and Stage B now sign under their own labels. Then do the [analysis of the frozen profile](ARCHITECTURE.md#177-external-review).
3. **P5.3 · Production storage.** Review the schema and migration for contacts, trust events and operations. Test recovery from interrupted writes. Exclude trial trust and decisions.
4. **P5.4 · Production exchange.** Integrate the approved Rust path and native review flows. Check Stage C in both directions. Keep public exchange closed until the applicable conditions are met.
5. **P5.5 · Platform evidence.** Test key authorization and the optional evidence paths on supported devices. Verify what the user sees when evidence is unavailable.
6. **P5.6 · Independent review.** Complete the implementation audit before Stage D. Address blocking findings and repeat affected checks.
7. **P5.7 · Distribution.** Verify store builds, privacy disclosures, distribution requirements, supply chain and update procedures before public release.

## Separate projects

[Architecture §2.2](ARCHITECTURE.md#22-functions-that-need-a-separate-specification) lists work outside the first version. Group quorum, guardian recovery, messaging, a voice code, a duress signal and third-party integrations each need a separate design and review. The [trial remote procedure](adr/0046-remote-contacts.md) permits contact checks at once and opens more requests after 24 hours. The [quorum experiment](../tools/compatibility/approval-exchange/QUORUM.md) is a development tool. A signed payment claim never moves money.
