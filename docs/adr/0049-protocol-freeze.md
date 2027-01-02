<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-049: Decisions for the protocol freeze

- Status: Accepted. On 22 December 2026 the project owner accepted the recommendation in each of the 14 rows below, and then the recommendation for each of the four [additional decisions](#additional-decisions) that the review found necessary. On 24 December 2026 the owner raised the limit of decision 12. The protocol is not frozen, and this record changes no profile state.
- Date: 2026-12-22
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

[Stage A](../ARCHITECTURE.md#181-stage-a-freeze-the-protocol) has six results. This table shows what exists.

| Result | State | What is missing |
| --- | --- | --- |
| Message schemas with a field registry | Candidates for the [request](../../protocol/schemas/approval-request.md), [response](../../protocol/schemas/approval-response.md), [signed object](../../protocol/schemas/signed-object.md), [key bundle](../../protocol/schemas/key-bundle.md), [pairing](../../protocol/schemas/pairing.md), [admission](../../protocol/schemas/admission.md), [trust](../../protocol/schemas/trust.md) and [capsule](../CAPSULE-FORMAT.md) | An implementation in the release crates. Only the [codecs and the checks of the pairing](../../crates/pact-protocol/src/pairing.rs) exist, since 24 December 2026. They include the key bundle and the signed messages of types 12, 13 and 14 |
| `ToBeSigned`, bundle hashes and key confirmation | Specified in those registries, with exact bytes. The [Tamarin model](../../protocol/models/README.md) verifies 71 of 78 results, and the other 7 are false. Two false results are one property in two runs, and the [check of the name](../../protocol/schemas/pairing.md#check-of-the-name) makes it true. Three false results are the 3 lemmas that look for the [relay of `relationship_id`](../../protocol/models/README.md#trace-against-no_unknown_key_share), and they find no trace with the rule of the pairing registry. The other 2 false results are `device_id_copy`, which finds no [copy of a device ID](../../protocol/models/README.md#copy-of-a-device-id) with the rule of the [key bundle registry](../../protocol/schemas/key-bundle.md#device-id) | None |
| Frozen versions of the profiles | [Candidate definitions](../../protocol/profiles/README.md) | The device spike |
| Positive and negative vectors | [Four files](../../protocol/vectors/README.md) with bytes that Go builds and Rust reproduces or decodes. Only Rust has a request decoder, so only Rust checks the rejected requests | The cases that need phones or an implementation of the new registries |
| Model of trust and transitions | Rules in [ARCHITECTURE.md §11](../ARCHITECTURE.md#11-devices-revocation-and-recovery) and one encoding | An implementation of the transitions in the release crates. The codecs of the identity state, the identity policy and the relationship policy exist since 24 December 2026 |
| Threat analysis | [Analysis of the candidate](../../protocol/threat-model/README.md) | The results of the phones |

## Problems that the freeze must not keep

The comparison of the specification with the code found these conflicts.

These findings describe the code before the label change of 23 December 2026.

1. Three different contents use the label `Pact/TrustEvent/1`, and two different layouts use `Pact/TrustState/1`. The trial and the specification also put different content under `Pact/DeviceKeyBundle/1` ([details](../../protocol/schemas/trust.md#difference-from-the-current-code)).
2. The trial makes `Pact-Sign-1` signatures under the production label `Pact/SignedObject/1`. Stage B does the same, and there the approval value 1 has a narrower meaning. The threat model names a mix of the test domain and the production domain as an attack ([§17.2](../ARCHITECTURE.md#172-protocol-attacks)).
3. The [remote pairing](0046-remote-contacts.md) of the trial signs a separate statement with the approval keys and the management keys. The trial introduction, the trust circle and the witness of an invitation also use the management keys outside the signed object. A new label does not remove these uses. [CRYPTOGRAPHY.md §7.1](../CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object) permits these keys to sign only `ToBeSigned`.
4. The trial pairing had no proof of possession of the signing keys and no signed key confirmation. Its second code depended on decrypted values, but only the comparison by the users checked it. The specification requires both. Since 24 December 2026, the in-person pairing of the trial has both ([pairing sequence](0038-candidate-decisions-and-trial-path.md#pairing-sequence)).
5. The pairing structure of the specification did not contain the member reference that each request addresses.
6. No document defined the content of `request_policy_hash` or `permitted_responder_set_hash`.
7. The owner had evaluated only `ml-dsa` 0.1.2, but the workspace uses 0.1.3 since 16 December 2026. Decision 4 approves 0.1.3.

The decisions and the new registries give an answer to each problem. For problem 6, [additional decision 1](#additional-decisions) limits the responder set to one device. For problem 2, the label change is done ([how to freeze](#how-to-freeze)). For problem 4, the trial applications on iOS and Android use the pairing of decision 5. They sign only with `Pact/Trial/…` labels. No release build has a pairing screen, and the production exchange stays closed.

## Decisions

The owner accepted the recommendation of each row on 22 December 2026. The last column keeps the cost and the alternative that was not selected.

| # | Question | Recommendation | Reason | Cost or alternative |
| ---: | --- | --- | --- | --- |
| 1 | How do trial and production signatures stay apart? | Move the trial to `Pact/Trial/…` labels before the freeze. A production installation always makes new keys | A frozen label then has exactly one content. A trial signature cannot verify in production | Existing trial contacts must pair again, and existing paper copies stop working. The alternative is version 2 of each production label |
| 2 | Which ML-DSA context? | The empty context | The code already uses it. CryptoKit and RustCrypto accept a context, but no Android document that we found states that Keystore accepts one. On 28 December 2026 Keystore on a Pixel 8 Pro refused it ([B5](#results-of-b5)). `Pact/SignedObject/1` already separates the domains | This replaces the conditional rule of [CRYPTOGRAPHY.md §3.4](../CRYPTOGRAPHY.md#34-ml-dsa-role-and-use). If you prefer the context `Pact-Sign-1`, a phone must first show that Keystore signs with it |
| 3 | Which capsule backend? | RustCrypto `hpke` 0.15.3 | It is the pin of the trial and Stage B, and it adds no new crate family. The draft-05 key derivation agrees with Go and with CryptoKit | It had no independent audit. The evaluation of [§14.1](../CRYPTOGRAPHY.md#141-selection-criteria) on phones stays a condition |
| 4 | Is `ml-dsa` 0.1.3 approved? | Yes | The Wycheproof vectors pass with 0.1.3, its signatures agree byte for byte with Go, and `cargo deny` reports no advisory on 22 December 2026 | It had no independent audit. The alternative is to return to 0.1.2 |
| 5 | Which pairing? | The [registry](../../protocol/schemas/pairing.md): two QR commitments, two confirmations with a secret challenge, and separate possession proofs | It is the design of §6. It proves each key, and the users do not compare two 64-byte codes | Up to six prompts for each person. A variant puts the received challenge into the possession message and removes the acknowledgment: four prompts. Use the variant only if the model proves the same properties |
| 6 | Which trust encoding? | The two-element event of the capsule format, one state layout, and a separate label `Pact/SelfRevocation/1` for the body `[device_bundle_hash]` | Stage B and the device link already use the event form. A separate label makes a self-revocation impossible to confuse with an event that names a state | The trial device changes and the self-revocation in `crates/pact-trust` change with decision 1 |
| 7 | Which bundle fields? | Remove `key_usage_constraints`. Keep the other fields | No value was ever defined, and `purpose` already limits each key | A later constraint needs bundle format version 2 |
| 8 | Which messages does version 1 freeze? | Types 1, 2, 4, 12, 13 and 14. Reserve 3 and 5 to 11: a decoder rejects them | These types cover pairing, approval and revocation. The others exist only with Stage B or trial content | Version 1 then has no receive key change and no introduction by a linked device: a user makes a new device identity and pairs again with each contact. The alternative is to specify type 3 before the freeze |
| 9 | How does a contact get missing trust events? | By manual transfer in version 1. Accept the reaction table of [§11.4](../ARCHITECTURE.md#114-limit-of-offline-revocation) | A request message needs its own schema and tells a contact which events are missing | The user must send the event files |
| 10 | Which wire codec? | The current `pact-codec` with the second encoding check | It implements the subset, it has fuzz targets, and it agrees with the Go encoder on each vector | [§19](../ARCHITECTURE.md#19-decisions-to-finalize-before-production) calls for an own strict codec. Write one only if a reviewer asks for it |
| 11 | Which text rule for names? | Sign and show the exact bytes. Do not apply a Unicode normalization form | The decoder already rejects control, invisible and unassigned characters. A normalization form needs a new crate | Two names that look the same can have different bytes. The fingerprint, and not the name, identifies the device |
| 12 | Which capsule forms? | `.pact`, `pact1:` with base64url, and Multipart UR, as in [ADR-038](0038-candidate-decisions-and-trial-path.md#candidate-decisions). At most 64 KiB in each form. On 24 December 2026 the owner raised this limit: at most 68 KiB (69,632 bytes) for the bytes of a capsule, and at most 96 KiB for a text with its note | All forms decode to the same bytes, and the trial uses them. The largest signed payload without evidence has 64 KiB and gives a capsule of 66,761 bytes, which did not fit in 64 KiB | A capsule with large evidence does not fit. Version 1 has no such capsule |
| 13 | How many devices must endorse a trust change? | Exactly one device with management permission in version 1 | The first state has one device, and version 1 has no event that changes the policy | One stolen management device can admit or revoke devices alone. The alternative is an event for a policy change, with its rules for a decrease of the threshold, before the freeze |
| 14 | What does `permitted_responder_set_hash` contain? | A labelled hash of the [ordered set of bundle hashes](../../protocol/schemas/trust.md#responder-set) | The name and the length say a hash of a set. The form also permits two devices | The request binding must change. The alternative is to name the field `responder_bundle_hash` and to permit one device for each request |

The storage schema, the record of the first approval and the background exception of the trial session are not part of the wire protocol. They stay with [P5.3](../ROADMAP.md#p5--proposed-release-work) and do not block the freeze.

## Additional decisions

The review of the accepted decisions found four more questions. The owner accepted the recommendation of each row on 22 December 2026. The last column keeps the cost and the alternative that was not selected.

| # | Question | Recommendation | Reason | Cost or alternative |
| ---: | --- | --- | --- | --- |
| 1 | How many devices can answer one request in version 1? | Exactly one. The set has one entry: the bundle hash of the device that gets the capsule. An added device gets its own `relationship_id` | The request has only the hash of the set, so a responder cannot compute a set of two devices without the view of the requester. A message also has only one `relationship_id`, and pairing refuses a second use of it | This narrows decision 14, which permitted two devices. The user selects one phone of the contact for each request. The alternative needs a rule that gives both sides the same list, and one relationship for all devices of a person |
| 2 | Does a person keep the `member` value after the loss of the last device? | No. The new identity makes a new value. At each pairing, the application asks if this person replaces an existing contact. A person who still has a device keeps the value | The value is lost with the last device | If the user does not select the replacement, the lost phone stays trusted next to the new contact. If the user selects the wrong contact, the new person takes that place. The alternative is to keep the value in the archive |
| 3 | Does version 1 need trust events with relationship scope? | No. Reserve scope 1, and a decoder rejects it. Permit a new pairing of the same verified device that changes only the relationship and its policy | No registry defines the first state of a relationship, its device list or the step that agrees on it | A change of the permitted intent types needs a new meeting. Without the new pairing rule, it needs new device identities of both people. The alternative is to define the relationship state before the freeze |
| 4 | Can a person have a second device in version 1? | Yes. Define the evidence of a device admission before the freeze | The accepted trust events exist for more than one device | More work before the freeze, and one stolen management device can admit another (decision 13). The alternative is to reserve event type 2. Then each person has one device, and the event types 1 and 3 have almost no use |

## Work that a decision does not replace

| Condition | Who | Dependency |
| --- | --- | --- |
| Run [B1 to B5](../DEVICE-TEST-PLAN.md#stage-b) on an iPhone and an Android phone. B5 covers the context behavior of Keystore, the boot identifier, and two signatures of one message. The [results of B5](#results-of-b5) are of 28 December 2026. B5.2 to B5.4 did not run on a phone, by decision of the owner. The [results of B1 to B4](#results-of-b1-to-b4) are of 29 December 2026. The prompt count of B1, the trusted display proof of B2, one case of B3 and all of B4 are open | Owner, with both phones | §18 requires the spike before the freeze |
| Tamarin model of the [pairing registry](../../protocol/schemas/pairing.md) and the [admission registry](../../protocol/schemas/admission.md): agreement on the transcript, secrecy of the challenge, possession of each key, no reflection and no unknown key share. The [Tamarin model](../../protocol/models/README.md) exists since 27 December 2026. Each lemma has a result. The possession of the encryption key and the secrecy of the challenge are verified in the two pairing runs since 1 January 2027, and in the admission run until the admitting device publishes the evidence. A dishonest person could send the `relationship_id` of an open pairing ([trace](../../protocol/models/README.md#trace-against-no_unknown_key_share)). The [pairing registry](../../protocol/schemas/pairing.md#transcript) now rejects a `relationship_id` that the device made or accepted before, and with this rule the model verifies the unknown key share for the bundle of the peer. A random device ID let a dishonest person put the device ID of another device in its own bundle, and the offer rules then blocked a later pairing with that device ([trace](../../protocol/models/README.md#copy-of-a-device-id)). The owner selected a device ID that is a hash of the public keys ([key bundle registry](../../protocol/schemas/key-bundle.md#device-id)). With this rule the model finds no copy, and `pact-trust` rejects a core with a different device ID. The model found a relay of the QR codes, and the pairing registry has a [check of the name](../../protocol/schemas/pairing.md#check-of-the-name) against it. The pairing screens of the trial ask for this check | Engineering | None |
| Specify the remote pairing of version 1: registry, threat analysis, Tamarin model and vectors. The owner added this scope on 26 December 2026. [ADR-053](0053-new-request-types.md#remote-pairing-in-version-1) has the list. The [registry](../../protocol/schemas/remote-pairing.md) is a draft, and the [threat analysis](../../protocol/threat-model/README.md#attacks-on-the-remote-pairing) and the model cover it. The [vectors](../../protocol/vectors/remote-pairing.txt) and the codec of its formats exist since 30 December 2026. Claude Code and Codex [reviewed the registry](../../protocol/threat-model/README.md#review-of-1-january-2027) on 1 January 2027, and the owner selected base32 for the commitment text. No person reviewed it. The test of the text in real chats is open, and the [registry](../../protocol/schemas/remote-pairing.md#open) lists the other open points | Engineering, and the owner for the test in real chats | None |
| Request types 7, 8 and 9. The owner added this scope on 26 December 2026. The request registry, the relationship policy and the vectors have them since 27 December 2026. The trial has types 8 and 9 since 30 December 2026. The [checks of ADR-053](0053-new-request-types.md#checks-before-acceptance) on two phones and with people, 4 and 5, are open. Check 6 is open for `call_check`. The wait has no test of a remote pairing that adds a type, because no build has one | Engineering, and the owner for the test on two phones | The delivery time of a call check, which the project measures first |
| Add the biometric key of [ADR-054](0054-biometric-approval-key.md): key usage 4, the pairing field and the two transcript elements of both paths, vectors, the model, and check 1 of ADR-054 on phones. The owner added this scope on 26 December 2026. The format, the vectors of the pairing in person and of the approval, and the [model](../../protocol/models/README.md#the-two-approval-keys) exist since 28 December 2026. Each case of [check 2](0054-biometric-approval-key.md#vectors-of-check-2) has a vector since 1 January 2027. Check 1 [passed](0054-biometric-approval-key.md#results-of-check-1) on an iPhone with Face ID on 29 December 2026. Both [trial builds](0054-biometric-approval-key.md#the-trial-build) offer the key on the phones since 31 December 2026, and a release build has no pairing. A revocation [ends the key](0054-biometric-approval-key.md#end-of-the-key-at-a-revocation) in the trial build and in the release check, which no release code calls yet. The check of a phone with the key in use, the Android part of check 1 and the user test are open | Engineering, and the owner for the test on phones | The open part of check 1 needs an Android phone. The remote path needs the remote pairing of ADR-053 |
| Implement the new registries in the release crates, with decoders and negative vectors | Engineering | None. The label change of decision 1 is done. The codecs and the checks of the pairing, of the [admission](../../crates/pact-protocol/src/admission.rs), of the [trust events and of the self-revocation](../../crates/pact-trust/src/identity.rs) are done, with [vectors](../../protocol/vectors/trust-events.txt). Since 1 January 2027 the [trust store](0048-release-journal.md#trust-records) verifies the bytes of a trust event or a self-revocation, stores them in the encrypted journal, and computes the [responder set hash](../../protocol/schemas/trust.md#responder-set). No release code opens a capsule, and no release application calls the trust store |
| Done on 28 December 2026. The owner selected no external reviewer: Claude Code and Codex do the [analysis of the frozen profile](../ARCHITECTURE.md#177-external-review) in separate sessions. The cost is that no independent cryptographer checks the composition, and Pact must say so | Owner | None. The analysis itself starts after the freeze |

## Results of B5

The [signing and boot check](../DEVICE-TEST-PLAN.md#signing-and-boot-check-b5) ran on 28 December 2026. Rust checked each signature with RustCrypto, libcrux and aws-lc-rs.

| Commit and case | Phone | Observed | Result |
| --- | --- | --- | --- |
| `6626b38f`, B5.1 | Pixel 8 Pro, Android 17 (`CP4A.261205.008.B2`), KeyMint 5, trusted execution environment | Two signatures of one message differ, and Rust accepts both. Keystore refuses a context with `UnsupportedOperationException`. The boot identifier exists | Pass |
| `6626b38f`, B5.1 | iPhone 17 Pro Max, iOS 27.2.1, Secure Enclave | Two signatures of one message differ. The Secure Enclave signs with the context `Pact-Sign-1`. Rust accepts all three signatures, but aws-lc-rs cannot check the one with a context. iOS refuses the boot identifier | Fail |
| `55e7a40b`, B5.1 | The same iPhone | As before, but the boot identifier exists and is the same in two starts of the application | Pass |
| B5.2 to B5.4 | Both phones | The owner decided not to run them. The Pixel is the network connection of the development computer | Not run |

On an emulator with Android 17 the boot identifier was the same after a lock of one minute and a clock change of one hour. It was different after a restart and after a cold start. The emulator is not a phone result: it does not sleep as a phone does.

The results have these effects:

- The empty context of decision 2 stays, because one of the two phones cannot sign with another one.
- Both providers gave different signatures for one message, so neither uses the deterministic variant.
- iOS needs a different boot identifier. ADR-055 has the replacement. No test on an iPhone shows its behavior after a clock change or a restart.

## Results of B1 to B4

The [Stage B apps](../DEVICE-TEST-PLAN.md#stage-b) ran on 29 December 2026 on an iPhone 17 Pro Max (iOS 27.2.1) and a Pixel 8 Pro (Android 17, `CP4A.261205.008.B2`). The Android app is from `fd733cd5`. The iPhone app is from `797cae91` with the fixes of [#350](https://github.com/po4yka/pact/pull/350). The Rust core, the protocol files and the Android exchange app are the same in both commits.

One person had both phones and answered the system prompts. A program on the development computer copied the packets over USB, compared the codes in each session and pressed most buttons of the apps. It also cancelled the prompt on the Pixel. The person also compared both codes by eye in one session for each direction. Thus these runs do not show how two people do the check.

| Case | Direction | Observed | Result |
| --- | --- | --- | --- |
| B1, first start | iPhone, without #350 | The app could not open its saved vault key, and no session started | Fail |
| B1, approval | Both | The phone that asked showed the approval, two valid signatures and a reply within five minutes | Pass |
| B1, decline | Both | The phone that asked showed the decline, with the same checks | Pass |
| B1, mismatch | One session | The host gave the Pixel an older offer of the iPhone. All 16 groups of the first code were different, and each phone ended the test | Pass |
| B1, cancelled prompt | Each phone | The session ended. The prompt was for a signature on the iPhone and for the vault on the Pixel | Pass |
| B1, lock | iPhone | The session ended after a lock with a signed reply on the screen | Pass |
| B1, lock | Pixel | The Pixel is the network connection of the development computer | Not run |
| B1, expired reply | Both | The phone that asked rejected the reply: the deadline has passed | Pass |
| B2, without enrollment | Both | The result said that there is no trusted display proof | Pass |
| B2, with enrollment or stale evidence | None | The Pixel reports that Android Protected Confirmation is unavailable. A phone that supports it is necessary | Blocked |
| B3 | Pixel asks and changes its key | The iPhone stopped the export of its reply and accepted the new key. The Pixel then accepted the reply that the host held, within its deadline | Pass |
| B3 | iPhone asks and changes its key | The Pixel stopped the export of its reply and accepted the new key. The iPhone opened the held reply after the deadline and rejected it | Pass |
| B3, held reply within its deadline | iPhone asks and changes its key | The prompts used the five minutes. The owner decided not to repeat the session | Not run |
| B4 | None | Admission needs three phones and quorum needs four | Blocked |

In the four sessions with an approval or a decline, 42 to 62 seconds passed from the request to the result. The program did not record the number of prompts, so this part of B1 is open.

The results have these effects:

- The iPhone could not open a saved key that needs user presence. #350 corrects this. The main application uses the same storage code, and no test on an iPhone shows its behavior.
- On the iPhone, the button for different codes is below the end of the screen. After a lock, the app does not say why the test ended.

## How to freeze

1. Done on 22 December 2026: the owner answered the 14 decisions and the four additional decisions, and this file and [§19](../ARCHITECTURE.md#19-decisions-to-finalize-before-production) record the answers.
2. Done on 23 December 2026: the trial and Stage B use only `Pact/Trial/…` labels for their own content. [ADR-043](0043-trial-data-recovery.md#upgrade-from-production-labels) gives the effect on stored data.
3. Complete the conditions above. Change the registries when a phone or the model gives a different result.
4. In one change, remove the word "candidate" from the registries and the profiles, and record the SHA-256 hash of each vector file here. Then the owner tags that commit.
5. Do the [analysis of the tagged commit](../ARCHITECTURE.md#177-external-review) with both agents. The [profile registry](../../crates/pact-types/src/profile.rs) stays closed until the [release conditions](../RELEASE-READINESS.md) are met.

After step 4, a change of a frozen byte is a new profile ([invariant 4](../INVARIANTS.md#invariants)).
