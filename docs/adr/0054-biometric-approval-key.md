<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-054: Optional biometric approval key

- Status: Draft. On 26 December 2026 the project owner answered the five [questions](#questions-for-the-owner) and accepted each recommended answer. The record stays a draft until the [checks before acceptance](#checks-before-acceptance) are done. The codec, the checks of the contact, the result fact, the model and the vectors of the valid messages exist since 28 December 2026. Each case of [check 2](#checks-before-acceptance) has a vector and a test since 1 January 2027, also the [end of the key at a revocation](#end-of-the-key-at-a-revocation). Since 30 December 2026 both applications have [platform layers](#platform-layers) with code for the key, and since 31 December 2026 their [trial builds](#the-trial-build) offer it. A release build has no pairing, so it offers no key. [Check 1](#results-of-check-1) passed on an iPhone with Face ID on 29 December 2026. Its repetition after a system update and its Android part are open.
- Date: 2026-12-26
- Register: no row yet. [Text for other documents](#text-for-other-documents) has the row for ARCHITECTURE.md §20.

## Problem

The approval keys and the management keys accept the biometrics or the device passcode, and a change of the biometric set does not disable them ([ARCHITECTURE.md §13.3](../ARCHITECTURE.md#133-keychain-and-biometrics), [§14.3](../ARCHITECTURE.md#143-authorization-of-each-operation)). The code does this: [iOS](../../apps/ios/Pact/DeviceTrialSigner.swift) uses `userPresence`, and [Android](../../apps/android/core/platform/src/main/kotlin/dev/po4yka/pact/core/platform/ApprovalKeyStore.kt) accepts a strong biometric or the device credential and keeps the key after a new enrollment.

Thus a person who has the phone and knows its passcode can sign an answer. That person can also add an own face or finger and sign with it. The contact sees no difference.

The current rule keeps the keys usable after a change of the biometrics. This record does not change that rule. It asks if a person can add a second key that stops after such a change, so that the contact can see the difference.

The question has a time limit. The pairing has to carry the new key, and the pairing bytes are part of the freeze.

## Decision

Version 1 gets an optional **biometric key**: a second approval signing bundle that works only with the current biometric set.

- The person turns it on. It is off by default.
- A phone that has it signs each approval with it, and the contact sees which key signed.
- The ordinary approval key stays. A change of the biometrics stops no request.

The key gives the contact **evidence**. It does not **prevent** an answer: a person with the passcode can still approve with the ordinary key, and the contact sees that. The [strict approval key](#alternatives-not-selected) prevents instead, at a much higher cost of recovery.

## What the key proves

An answer that the biometric key signed shows these things:

1. Both signatures are valid for the biometric key that this contact stored at a pairing. Rust checks this.
2. If the Pact application and the operating system of the other phone work as specified: at each of the two signatures the system accepted a biometric of that phone, and the system counted no change of the biometric set since the key was made. This is a property of the other phone. Pact does not check it.

An iPhone permits one alternate appearance for Face ID, and the Apple text does not say if adding it disables the key. [Check 1](#results-of-check-1) shows that it does, on iOS 27.2.1. Thus a person with the passcode cannot add an own face in this way and use the key.

It does not show these things:

- **Who used it.** Each stored biometric passes, also a finger of a second person that was enrolled before the key was made. For Face ID, the probability of a false match is higher for twins, for siblings who look alike and for children under 13 ([Apple](https://support.apple.com/en-us/102381)).
- **A free decision.** A forced face or finger signs too, and so can the finger of a sleeping person. Face ID asks for attention by default, but the person can turn this off, and a forced person can look at the phone.
- **Understanding or honesty.** It does not show that the person read the request, or that the request is honest ([§7.9](../ARCHITECTURE.md#79-what-the-protocol-does-not-do)).
- **The key policy, to the contact.** The pairing carries no attestation of the keys, so the contact gets no proof of how the other phone protects the key. Android key attestation could show that a key needs a biometric, but it has no field that shows that a new enrollment disables the key ([attestation](https://source.android.com/docs/security/features/keystore/attestation)). This record found no attestation of the access control of a Secure Enclave key. The claim is thus as good as the application and the system of the other phone. This is sufficient against a person who has the phone and the passcode but cannot change the application. It is not a check against a dishonest contact or a changed system ([§16.6](../ARCHITECTURE.md#166-assurance-profiles)).
- **Protection of the device list.** The management keys keep the passcode. A person with the passcode can still admit a phone to the identity or revoke one. An admitted phone has its own keys. The draft [ADR-053](#relation-to-other-work) also lets such a phone pair remotely. A thief who has the phone, its passcode and its messenger can thus add an own phone, and the biometric key of the first phone does not stop this.
- **Protection of stored data.** The vault still opens with the passcode: history, contacts and names.

## Design

The [owner decisions](#questions-for-the-owner) fix that version 1 gets the key, the separate action that approves with the ordinary key, the limit of the remote pairing, no refusal rule in version 1, and no biometric key for admission and revocation. The other details of this section are the proposal of this record.

### The key

It is a third composite signing bundle with a P-256 key and an ML-DSA-87 key, with `purpose` 4. A device has at most one. The phone makes it only when the person turns the option on.

| | iOS | Android |
| --- | --- | --- |
| Access rule | Secure Enclave key with `privateKeyUsage` and `biometryCurrentSet`, without a passcode path | `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)` and `setInvalidatedByBiometricEnrollment(true)` |
| Other rules | As for the ordinary approval key | As for the ordinary approval key: hardware, unlocked device, one authorization for each signature |

### Pairing

The key belongs to a relationship, which a pairing makes. It is not part of the device key bundle.

- The [offer](../../protocol/schemas/pairing.md#offer) gets one field, `biometric_bundle_hash`: null or 64 bytes. It is the [`signing_bundle_hash`](../../protocol/schemas/key-bundle.md#hashes) of the biometric bundle with key usage 4. The steps that carry the offer also carry the bundle, or null.
- The [transcript](../../protocol/schemas/pairing.md#transcript) gets two elements, the value of the initiator and the value of the responder. The 15 elements become 17. The remote pairing transcript gets the same two elements.
- A device accepts the bundle only if its hash is equal to the value in the offer. It rejects a key that is equal to another key of an offer, a device bundle or a stored contact, as the offer rules do for the other keys.
- The first answer proves possession, as for the trusted confirmation key ([CRYPTOGRAPHY.md §4.5](../CRYPTOGRAPHY.md#45-proof-of-possession-by-key-purpose)). Before that, the screen says that the phone reports this key.

The reason for the relationship: version 1 has no message that changes a bundle. In the device bundle, a new biometric key would need a new device identity. In the relationship, it needs one meeting with the action "Change the relationship". The identity and the other contacts stay.

Which action can set the stored value:

| Action | Rule |
| --- | --- |
| Pairing in person, each action | Adds, replaces or removes the key. The screen shows the change before the contact confirms |
| Remote pairing that makes a new contact | Adds a key, or none |
| Remote pairing that changes the relationship of a stored contact | The offer carries the stored value. A different value is a rejection |
| Remote pairing that adds a phone | The value is null |

The last two rows exist because the messenger that carries a remote pairing is usually on the same phone, behind the same passcode. For the same reason, a QR code that arrives as a forwarded image is a risk here too: Rust cannot see that it is not a meeting ([pairing sequence](../../protocol/schemas/pairing.md#sequence)). The screen that shows a changed key tells the contact to confirm only when the two phones are side by side.

A person who turns the option on after a pairing meets each contact who is to see the key, and uses "Change the relationship". A remote contact who cannot meet gets the key only as a new contact, with a new identity.

### Answers

- A phone whose relationship has the biometric key signs an approval with it. The message type stays 2, the key usage is 4, and `signing_bundle_hash` names the biometric bundle. The response body, its size and the number of prompts stay the same.
- A decline uses the ordinary approval key. A person whose biometrics fail can still decline.
- When the biometric key cannot sign, Pact sends nothing. The application offers a separate action that approves with the ordinary key, and says first that the contact will see that the biometric key was not used. The application does not change the key by itself (invariant 3 of [INVARIANTS.md](../INVARIANTS.md#invariants)).
- The contact accepts key usage 2 and 4 from a phone with a stored biometric key. It rejects key usage 4 from a relationship without one.
- A request still uses the ordinary approval key.
- A revocation or a self-revocation of the device also ends the biometric key. The key is not in the device bundle, so the [trust registry](../../protocol/schemas/trust.md#self-revocation) and the [key bundle registry](../../protocol/schemas/key-bundle.md#biometric-bundle) say this.

### What the contact sees

The result gets the fact "Authorization" of [ARCHITECTURE.md §16.5](../ARCHITECTURE.md#165-clear-results), which is in the [result model](../../crates/pact-protocol/src/outcome.rs). The model has the status `Stated` for it, with the `neutral` role: the other statuses cannot show a fact without the tone of a verified fact, an attention or a failure.

| Stored biometric key for this phone | Answer | Line | Role |
| --- | --- | --- | --- |
| No | Each | No line. The screen is the same as today | None |
| Yes | Approval with the biometric key | "Signed with the biometric key of this phone." | `neutral` |
| Yes | Approval with the ordinary key | "The biometric key of this phone was not used." | `attention`, and repeated before the list ([DESIGN.md §5.3](../DESIGN.md#53-result)) |
| Yes | Decline | No line | None |

The line with the biometric key is not green and has no success style, because Pact checks which key signed and not how the other phone protects it.

The attention line stays rare. It needs a phone that registered the key, an approval, and an answer without the key. The cause can be a changed biometric set, biometrics that fail, or another person with the passcode. Pact cannot tell these apart, so the text names no cause and has no urgency word ([DESIGN.md §6](../DESIGN.md#6-writing)).

A line that repeats for a known cause teaches the contact to ignore it. Thus the contact gets a local action, "Do not expect the biometric key of this phone". After it, an answer with the ordinary key has no line. The contact keeps the stored value, and the action sends nothing. The other phone cannot cause this action.

The contact details of a phone with a key say "This phone reports a biometric key." A pairing that changes the key says "This phone has a new biometric key." or "This phone reports no biometric key."

These English texts are drafts. They need all [languages](../../tools/languages.json) before a build shows them.

### A change of the biometric set and recovery

What disables the key:

- iOS: a finger is added or removed, or Face ID is enrolled again ([Apple](https://developer.apple.com/documentation/security/secaccesscontrolcreateflags/biometrycurrentset)). An alternate appearance or a reset of Face ID also disables it ([check 1](#results-of-check-1)).
- Android: a new biometric is enrolled, or all biometrics are deleted. The change cannot be undone ([Android](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder#setInvalidatedByBiometricEnrollment(boolean))).

The ordinary keys, the vault, the contacts and the open requests stay.

Recovery:

1. Pact says that the biometric key stopped, because the biometrics on this phone changed.
2. The person makes a new biometric key, or turns the option off.
3. The person meets each contact and uses "Change the relationship". This closes the open requests with that contact, as for each change of a relationship.
4. Until then, an approval to that contact uses the ordinary key, and the contact sees the attention line.

There is no remote replacement. The keys that could sign a replacement accept the passcode, and the person with the passcode is the adversary ([§11.8](../ARCHITECTURE.md#118-recovery-must-not-become-a-bypass)). A remote contact who cannot meet can stop the expectation, or make a new identity and pair again as a new contact with a new wait. The [registry](../../protocol/schemas/remote-pairing.md#existing-contacts) rejects the same identity as a new contact, also after the trust in it ended.

### A person without biometrics

Nothing changes for this person. The option stays off, the offer carries null, and contacts see no line and no mark. Pact offers the option only when Face ID or Touch ID, or a Class 3 biometric on Android, is enrolled. A person who later cannot use biometrics turns the option off. The contacts still expect the key until a meeting or their local action.

### Differences between iOS and Android

| Topic | iOS | Android |
| --- | --- | --- |
| Removal of one of several biometrics | A removed finger disables the key | Not in the documented causes |
| Which biometrics work | Face ID and Touch ID | Class 3 only. A Class 2 face unlock cannot use a key with one authorization for each use ([AOSP](https://source.android.com/docs/security/features/biometric)) |
| Face without an action of the person | Face ID asks for attention, and the person can turn this off | `BiometricPrompt` asks for a confirmation press by default, but this is a hint that the system can ignore ([Android](https://developer.android.com/reference/android/hardware/biometrics/BiometricPrompt.Builder)) |
| Evidence of the key policy for another device | None found | Attestation shows the type of authentication, not the reaction to an enrollment |
| Cause of a failure | The signature fails with a general error and no prompt ([check 1](#results-of-check-1)). `LAContext` gives a state hash of the biometric set, but the hash can also change with no change of the set (check 1) | `KeyPermanentlyInvalidatedException` ([Android](https://developer.android.com/reference/android/security/keystore/KeyPermanentlyInvalidatedException)). `BiometricKeyStore` reports it as its own exception |
| Theft protection of the system | [Stolen Device Protection](https://support.apple.com/en-us/120340), by default only away from familiar locations | [Identity Check](https://support.google.com/android/answer/15146908), on some phones and only outside trusted places |

The theft protections of the last row make it harder for a thief to use the passcode away from home. By default they do not apply at home, where a family member can know the passcode. Pact does not check them, so they do not replace the key.

## What must be decided before the freeze

After the freeze, a change of a frozen byte is a new profile. These items are frozen bytes or rules that the contact applies to them:

| Item | Change |
| --- | --- |
| [Signed object values](../../protocol/schemas/signed-object.md#value-tables) | Key usage 4, "biometric approval". Message type 2 permits key usage 2 or 4 |
| [Key bundle](../../protocol/schemas/key-bundle.md#devicekeybundlecore) | `DeviceKeyBundleCore` does not change. A composite bundle can have `purpose` 4 |
| Pairing offer and transcript, in person and remote | One field in the offer, two elements in the transcript, the bundle in the carried items |
| [Approval response](../../protocol/schemas/approval-response.md) | The body does not change. The biometric bundle can sign it |
| [Trust registry](../../protocol/schemas/trust.md#self-revocation) | No new bytes. A revocation also ends the biometric key |
| Request, trust state, events, admission, capsule and profiles | No change |

The [pairing codec](../../crates/pact-protocol/src/pairing.rs) and its vectors exist and change. The Tamarin model of the pairing must cover the two elements and show that a signature with key usage 4 cannot pass as a signature of another bundle.

These items are not frozen bytes and can change later: the fallback action, the result lines and the status, the local actions of the contact, and a local rule that refuses an approval without the key.

## Cost if version 1 only reserves a value

A reservation puts key usage 4 in the table, and a decoder of version 1 rejects it. It costs two lines and one negative vector. It keeps the number free. It does not make the feature cheaper later:

- The offer and the transcript have no field for the key. A new field changes signed bytes, so it needs new labels and a new profile, the approval of the owner, a way for two phones to agree on the version, new vectors, a new model run and a new external review.
- A phone of version 1 rejects an answer with key usage 4. Both people must update, and they must meet again.
- Two reserved transcript elements that must be null do not help. A phone of version 1 rejects a value in them.

If the application work does not fit in version 1, the better choice is to define the bytes and the check of the contact now, and to add the key creation later. No new profile is then necessary.

## Alternatives not selected

| Alternative | Cost or reason |
| --- | --- |
| **Strict approval key.** At setup the person makes the approval key itself work only with the current biometric set, without a second key | It prevents an approval by a person with the passcode, and it changes no frozen byte, so it can also come after the freeze. But each change of the biometrics stops each approval until the person has a new device identity and met each contact. The contact sees nothing |
| The biometric bundle in the device key bundle | The transcript does not change. But each new biometric key is a new device identity |
| Two signatures on each approval, one of each key | It shows both keys, but it needs four prompts and a second ML-DSA-87 signature of 4,627 bytes |
| Proof of possession of the biometric key at the pairing | It proves the key at the meeting, but each person with the key gets two more prompts at each pairing |
| The contact always refuses an approval without the key | No person has to read an attention line. But a change of the biometrics stops each approval to that contact until a meeting |
| A biometric flag that the application signs | A flag is not a proof ([§16.6](../ARCHITECTURE.md#166-assurance-profiles)), and it changes the response body |
| No key. The user guide recommends the theft protection of the system and a long passcode | No code. It does not help at home, and the contact sees nothing |

## Questions for the owner

The owner answered each question on 26 December 2026.

| # | Question | Decision | Cost of the decision, and what was not selected |
| ---: | --- | --- | --- |
| 1 | Does version 1 get the optional biometric key, with its pairing fields, before the freeze? | Yes | More work before the freeze: codec, vectors, model, key creation and texts on two platforms, and tests on phones. The answer depends on [check 1](#checks-before-acceptance): an alternate appearance disables the key, or Pact can detect it. The key stops at an alternate appearance on iOS 27.2.1 ([results](#results-of-check-1)). The Android part of the check is open. Not selected: a new profile later, or the strict approval key |
| 2 | Can a phone with the key approve with the ordinary key when the biometric key cannot sign? | Yes, as a separate action, and the contact sees it | A person with the passcode can still approve, and the contact sees that. Not selected: approval only with the biometric key for such a contact. Then each change of the biometrics stops each approval to that contact until a meeting |
| 3 | Can a remote pairing register the key? | Only when it makes a new contact | A stored contact gets or changes the key only in a meeting. Not selected: pairing in person only. It is simpler, but people who live far apart never get the key |
| 4 | Does version 1 let a contact refuse each approval without the biometric key? | No | The contact must read the attention line. The rule is local, so it can come later without a change of a frozen byte |
| 5 | Do admission and revocation of a phone need the biometric key too? | No | A person with the passcode can still add a phone or revoke one. Not selected: the biometric key for these actions. Then after a change of the biometrics the person cannot revoke a lost phone until new meetings, and the frozen key usage of an endorsement changes |

## Relation to other work

[ADR-053](0053-new-request-types.md) and the [draft registry](../../protocol/schemas/remote-pairing.md) put a remote pairing and three request types in version 1. This record uses their draft state of 26 December 2026. The biometric key applies to each request type. The rules for a remote pairing are in [Pairing](#pairing). Question 8 of ADR-053 gives the way past the key that [What the key proves](#what-the-key-proves) names.

## Checks before acceptance

1. On an iPhone and an Android phone, make the key and then add a biometric, remove it, remove all and enroll again. On iOS, also enroll Face ID again and add an alternate appearance. Record when the key still signs. If it signs after an alternate appearance, record if the [state hash](https://developer.apple.com/documentation/localauthentication/ladomainstatebiometry/statehash) of the biometrics (`domainState.biometry.stateHash` of `LAContext`) changed, so that the application can stop the use of the key itself. If neither changes, do not offer the option on an iPhone with Face ID. The SDK header `LADomainState.h` warns that this hash can, exceptionally, change between major versions of the system when the biometrics did not change. An application that stops the key for this reason can thus stop a good key after an update, and then the person must meet each contact again. Repeat the check after a system update. Confirm that both platforms give the ML-DSA-87 key this access rule.
2. Add vectors: an approval with key usage 4, a rejection of key usage 4 without a stored key, a repeated key, a remote pairing that changes the stored value, and a revocation that ends the biometric key. The [vectors of check 2](#vectors-of-check-2) exist.
3. Extend the Tamarin model as [What must be decided before the freeze](#what-must-be-decided-before-the-freeze) says.
4. In a user test, ask what the participants think that each of the two result lines proves.

## Vectors of check 2

A, B and C are the devices of [trust-events.txt](../../protocol/vectors/trust-events.txt). The [tests of the release check](../../crates/pact-protocol/src/signed/tests/bindings/revocation.rs) read the rows of that file that this table names.

| Case | Vector | Result |
| --- | --- | --- |
| Approval with key usage 4 | `approval with the biometric key of B` in `trust-events.txt`, with both signatures. [signed-response.txt](../../protocol/vectors/signed-response.txt) also has the bytes without signatures, as `approve with the biometric key` | Accepted with the stored bundle |
| Key usage 4 without a stored key | `approval with the biometric key of B`, for a contact that stored no bundle of B | Rejected |
| Repeated key | `biometric bundle of B with its approval keys` in `trust-events.txt` | Rejected next to the core of B |
| Remote pairing that changes the stored value | `contact change with another biometric key`, `contact change without the biometric key` and `contact added phone with a biometric key` in [remote-pairing.txt](../../protocol/vectors/remote-pairing.txt) | Rejected |
| Revocation that ends the key | `approval with the biometric key of B` after `self-revocation`, or after `revocation of B` | Rejected. `revocation`, which revokes C, keeps both pins of B |

## End of the key at a revocation

The biometric key is not in the device bundle, so nothing in the key itself shows that its device ended. The contact must take the key only for a device that it still trusts.

- **Release check.** [`PinnedSigningBundle::responder`](../../crates/pact-protocol/src/signed.rs) gives the pins of an answer, the ordinary and the biometric one together, only while the [trust record](../../crates/pact-trust/src/identity.rs) trusts the device and permits it to approve the request. After a revocation, a self-revocation or a conflict it gives none. Thus the contact also rejects an answer that was signed before and arrives later. No release code calls it yet. The [trust store](0048-release-journal.md#trust-records) stores the record, but not the biometric key.
- **Trial build.** A local block, a self-revocation, a revocation by the primary device and a forwarded event each block the stored contact. A blocked contact gets no request and no result, also for an answer that was signed before the block, and also after a restart. A new pairing is a new relationship, so an answer from before the block cannot pass in it, and it stores the key that the device offers then. No code changed for this; [tests](../../crates/pact-trial/src/tests/persistence/biometric.rs) now show it.

## Results of check 1

The [biometric key check](../DEVICE-TEST-PLAN.md#biometric-key-check-adr-054-check-1) ran on 29 December 2026 on an iPhone 17 Pro Max with iOS 27.2.1 and Face ID. The test was the one of commit `fa8f6d4e`, with one more line of output. The Secure Enclave made both keys, P-256 and ML-DSA-87, with this access rule.

| Case | Change before the run | Both keys | State hash of the biometrics | Result |
| --- | --- | --- | --- | --- |
| I1 | None | Sign after Face ID | The same as at `make` | Pass |
| I2 | An alternate appearance was added | Fail, without a prompt | Changed | Pass: the key stops |
| I3 | None | Fail, without a prompt | Changed | Pass |
| Control | New keys were made with both appearances | Sign after Face ID | The same as at `make` | Pass |
| I4 | Face ID was reset and not set up | The new keys fail, without a prompt | Not available: `LAError` -7, no biometric is enrolled | Pass |
| I5 | Face ID was set up again for the same person | The new keys fail, without a prompt | Changed | Pass |

- **Alternate appearance.** One person did the run, so the alternate appearance in I2 was a second scan of the same face, not the face of a second person. The keys failed before the phone looked at a face, thus the result does not depend on whose face it is.
- **Cause of a failure.** Each failure is the general error `CryptoTokenKit` -3. It does not name the biometrics. The key stops without the help of Pact, so Pact needs the state hash only to tell the person why.
- **Not run.** The repetition after a system update, an iPhone with Touch ID, and an Android phone. A rehearsal on an Android 17 emulator is not a result: a P-256 key in software behaved as the [test plan](../DEVICE-TEST-PLAN.md#android-phone) expects in A1 to A6, and the emulator could not make the ML-DSA-87 key.

## Platform layers

`BiometricApprovalKey` in [`PactPlatform`](../../apps/ios/Packages/PactPlatform/Sources/PactPlatform/BiometricApprovalKey.swift) and `BiometricKeyStore` in [`:core:platform`](../../apps/android/core/platform/src/main/kotlin/dev/po4yka/pact/core/platform/BiometricKeyStore.kt) make the key, sign with it, tell its state and delete it. The [trial build](#the-trial-build) calls them.

| Topic | iOS | Android |
| --- | --- | --- |
| Prompt | The layer shows one prompt for each signature, with no passcode button. The caller gives a new `LAContext` and can invalidate it | The caller shows one prompt for each signature and allows only a strong biometric |
| State without a prompt | Absent, ready, unconfirmed or ended | Absent, ready or ended |
| A key that ended | A signature that fails after a passed biometric check with `CryptoTokenKit` -3, or on iOS 27 and later with its error for an invalidated device key, while the state hash differs from the hash at the creation. The layer keeps this result. A phone with no enrolled biometric also has an ended key | `KeyPermanentlyInvalidatedException` becomes `BiometricKeyEndedException` |
| Cancel and lockout | Their own errors | Results of the prompt, not of the key store |
| A new key | Replaces an absent or ended key only, so that no call breaks a key that contacts hold | The same |

An unknown token error stops the signature and gives **unavailable**. On iOS 26 this includes the numeric value of the iOS 27 error `invalidatedDeviceKey`. The app keeps the key.

An iPhone has no tested way to tell without a prompt that a key ended. A changed state hash alone gives **unconfirmed**, because a system update can change the value ([check 1](#results-of-check-1)). The next signature tells: a good key signs and the layer stores the new hash, and an ended key fails. A caller offers a key in a pairing only when the state is **ready**. Before a pairing, the iOS application asks for one Face ID or Touch ID check of an **unconfirmed** key, which settles it (owner, 31 December 2026). A key that ended stops the pairing on both systems with its reason, so that the person makes a new key or turns the option off. A pairing without a word would remove the key that the contact stored.

The tests do not replace a phone:

- **Android.** The unit tests use a fake Keystore. The instrumented tests ran on an Android 17 emulator with KeyMint 4, which has no ML-DSA-87 and no trusted hardware: a second P-256 key in software stood for the ML-DSA-87 key, and the test told the store that the keys are in hardware. The stand-in has no ML-DSA-87 public key, so `create` and `publicKeys` did not run there. The store reported ready after the creation and after five wrong fingers, and ended after a new fingerprint, while the ordinary key and the wrapping key stayed. Android 17 answered five wrong fingers with its PIN screen, and a dismissal of that screen reached the application as a cancel, not as a lockout. Only a phone with KeyMint 5 shows the composite key, its security level and the prompt of a real sensor.
- **iOS.** The unit tests cover the decisions from the biometric state and from an error. The tests of the Keychain item run on a simulator with an enrolled biometric, so CI skips them. No test signs, because the simulator refuses a Secure Enclave key with `biometryCurrentSet` (error -1020). Only an iPhone shows that it makes the pair, that one passed prompt signs without a second one, that an ended key fails with `CryptoTokenKit` -3 also after a passed prompt, how often a system update changes the state hash, and what a good key answers to a signature that allows no prompt. If that answer differs from -3, the layer can tell without a prompt that a key ended. It is also not known whether a good key can fail with one of the two errors after a system update; the layer would then report it as ended.

To run the layer of iOS on a phone, do the build steps of the [biometric key check](../DEVICE-TEST-PLAN.md#iphone-with-face-id) and give `TEST_RUNNER_PACT_BIOMETRIC_CHECK` the value `app-make`, `app-sign` or `app-delete`. The Android check runs the Keystore code of the layer, but not `BiometricKeyStore.create`; on a phone with KeyMint 5 the instrumented test `BiometricKeyStoreDeviceTest` does.

## The trial build

The debug and trial builds of both applications have these parts. The checks of a phone with the key in use are open, so the feature is not complete.

| Part | Behaviour |
| --- | --- |
| Setting | Settings has the switch, off by default. It makes the key. Turning it off asks for a confirmation that says what follows, and then deletes the key (owner, 31 December 2026). A phone without a usable strong biometric says why the key is not offered |
| Pairing in person | The offer and the transcript carry the key, as [Pairing](#pairing) says. The review says what changes before the confirmation |
| Remote pairing of a new contact | The offer or the answer file carries the key bundle next to the card. The transcript that the two people compare binds it. This is a format of the trial path, not of the [remote pairing registry](../../protocol/schemas/remote-pairing.md). If the check of the key before it cannot read the key, the iOS application says only that the device cannot confirm the identity now |
| Answer | An approval to a contact that stored the key signs with it. A decline and a request use the ordinary key |
| Ordinary key | A separate action is there only when the biometric key cannot sign, or after it gave no signature for this request. Its confirmation says that the contact sees it. When the key cannot sign, the review says why and how the contact gets a key again: the key is off, the biometrics changed, the contact stored another key, Pact cannot use Face ID or Touch ID now (iOS), or the key cannot be read and the reason is not known (owner, 31 December 2026). A kept review of a stored key is read again when the person opens it, so that the reason is not old. A review that stays on the screen keeps its reason. The answer that the reasons name is refused for a contact in a device link. The trial build cannot remove a link, so such a contact cannot get a new key with that answer |
| Contact | The result has the lines of [What the contact sees](#what-the-contact-sees). The contact details say that the phone reports a key and have the action that stops the expectation. A new meeting sets the expectation again |
| Texts | All [languages](../../tools/languages.json) |

Pact compares the key of the phone with the key that the contact stored before it signs. A key that the phone replaced signs nothing. A blocked contact gets no request and no result, so its stored key is not used again ([end of the key at a revocation](#end-of-the-key-at-a-revocation)).

## Text for other documents

The row for [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register):

```text
| [ADR-054](adr/0054-biometric-approval-key.md) | Optional biometric approval key | Draft. Version 1 gets a second approval key that works only with the current biometric set, set at a pairing. The result shows which key signed. The checks before acceptance are open. |
```

The row for the table [Work that a decision does not replace](0049-protocol-freeze.md#work-that-a-decision-does-not-replace) of ADR-049:

```text
| Add the biometric key of [ADR-054](0054-biometric-approval-key.md): key usage 4, the pairing field and the two transcript elements of both paths, vectors, the model, and check 1 of ADR-054 on phones. The owner added this scope on 26 December 2026 | Engineering, and the owner for the test on phones | Check 1 needs both phones. The remote path needs the remote pairing of ADR-053 |
```

The change that implements the key also updates: ARCHITECTURE.md §13.3, §14.3 and §16.5; CRYPTOGRAPHY.md §4.1 and §4.5; DESIGN.md §3 and §5.3; the pairing, remote pairing, signed object, key bundle, approval response and trust registries; a new row in [ADR-049](0049-protocol-freeze.md#additional-decisions); and the user guide.
