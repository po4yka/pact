<!-- SPDX-License-Identifier: MPL-2.0 -->

# What works in Pact

This inventory describes the main apps after [#281](https://github.com/po4yka/pact/pull/281). Use the [user guide](USER-GUIDE.md) for instructions and the [roadmap](ROADMAP.md) for delivered and proposed work.

## Choose the build

| Build | What you can test |
| --- | --- |
| Main app, Release | The local vault and journal, build diagnostics, practice screens and a payment preview. The preview has no signature, request ID or send action. |
| Main app, trial | On iOS use Debug with the trial XCFramework. On Android use debug. Use test data only. The candidate journal is separate from the release vault. |
| [Stage B apps](../tools/compatibility/approval-exchange/README.md) | Separate development tools for checks on devices. They have their own sessions and formats. A test here does not establish compatibility with the main apps. |

In the availability column, **Both** means the feature is in each main app in both build modes. **Trial** means the feature needs the candidate exchange. The entries describe code paths. For observed behavior on hardware, use the [device test plan](DEVICE-TEST-PLAN.md) and record the build and result.

## Local features and requests

| Capability | Rust | iOS | Android | Availability |
| --- | --- | --- | --- | --- |
| Local vault and data key rotation | [Encrypted SQLite records](../crates/pact-vault/src) | Keychain and system authentication | Keystore and system authentication | Both |
| Old vault keys without a vault | [Reset after a confirmation](../crates/pact-vault/src/controller/setup.rs) | Vault → Delete old keys, after a new installation | No reset action. Case H7 checks a new installation | iOS only, in both build modes. The earlier vault cannot be recovered. |
| Local release journal | [Atomic schema upgrade](adr/0048-release-journal.md) | Vault → Local journal | Vault → Local journal | Both. Prepare, inspect and clean local storage. No public exchange or transfer of trial authority. |
| Clock and operation recovery | [Time checkpoints](../crates/pact-vault/src/journal/timing.rs) and [guidance](../crates/pact-ffi/src/lifecycle.rs) | Boot clock and journal actions | Boot clock and journal actions | Both. Only Rust can record a new timed operation. |
| Build diagnostics | [Profile registry](../crates/pact-types/src/profile.rs) | Preview and share | Preview and share | Both. Local device checks stay out of the report. |
| Contact details | [Local alias](../crates/pact-trial/src/persistent.rs) | Search, filter and edit. Compare a pasted fingerprint. | Search, filter and edit. Compare a pasted fingerprint. | Trial. The alias does not replace the device name and fingerprint. The list marks a new contact after pairing. |
| Find the contact of a received capsule | [Route lookup](adr/0051-delivery-hints.md) | Requests → paste, [share](adr/0056-ios-share-extension.md), `.pact` file | Requests → paste, share, `.pact` file | Trial. The lookup does not verify the sender. |
| Continue exchange | [Recovery tasks](../crates/pact-trial/src/recovery.rs) | Unlocked contacts | Unlocked contacts | Trial. Each transfer still needs a current check. |
| Local recipient key | [Verify or rotate the vault recipient seed](../crates/pact-ffi/src/vault.rs) | Vault → Key for incoming requests | Vault → Key for incoming requests | Both. This key is separate from the data encryption key and the trial journal. |
| [Guide and exercises](USER-GUIDE.md#try-pact-without-a-contact) | No signing operation | Replay from Settings, sample codes and replies | Replay from Settings, sample codes and replies | Both. Finish returns to the entry point. Trial actions for contacts and requests keep the normal access checks. |
| Languages | [Critical values](DESIGN.md#61-languages-and-formats) have one fixed format | 31 languages, system language setting | 31 languages, system language setting | Both. Arabic and Hebrew have a right-to-left layout. |
| Shortcuts | No signing operation | Open app or lock vault | Open app or lock vault | Both. The request shortcut needs the trial. |
| Review and repeat delivery | Saved decision and packet | Separate amount line and confirmation sheet | Payee first and scrollable terms in the confirmation dialog | Trial. Repeat delivery uses the saved request or reply. |
| Payment terms | [Shared draft validation](../crates/pact-ffi/src/approval.rs) | Local preview or trial request | Local preview or trial request | Release preview only. Trial can ask for a signed reply. |
| Remote pairing | [Invitation and confirmation files](../crates/pact-trial/src/remote.rs) | Contacts → Add a contact remotely | Contacts → Add a contact remotely | Trial. [Contact checks at once, more requests after 24 hours](USER-GUIDE.md#add-a-contact-remotely). |
| In-person pairing | [Two commitments, signed confirmations and proofs of possession](../crates/pact-trial/src/meeting.rs) | Five animated QR codes and a review of the permissions | Five animated QR codes and a review of the permissions | Trial. It uses the sequence of the [pairing registry](../protocol/schemas/pairing.md) with trial labels. An unfinished pairing continues after a lock or a restart. No check on physical phones yet. On a partially open iPhone Duo with enough space, the QR code and instructions occupy separate panels. |
| Pairing registry | [Codecs and checks](../crates/pact-protocol/src/pairing.rs) | None | None | Library only. No export of `pact-ffi` uses it, and no release build has a pairing screen. This includes the formats of the [remote pairing](../protocol/schemas/remote-pairing.md) of version 1. No code stores the state of a remote exchange or applies its wait. |
| Admission, trust events and self-revocation registries | [Admission checks](../crates/pact-protocol/src/admission.rs) and [trust store](../crates/pact-protocol/src/trust.rs) in the [encrypted journal](adr/0048-release-journal.md#trust-records) | None | None | Library only. The store verifies and keeps trust events and self-revocations. No export of `pact-ffi` uses it, no release code opens a capsule, and no release build has an admission screen. |
| Contacts, inbox and history | [Persistent exchange](../crates/pact-trial/src/persistent.rs) | Protected journal files | Protected journal files | Trial. One active request per contact. Full terms for up to 90 days. |
| Contact check or payment claim | [Deadline checks](../crates/pact-trial/src/deferred.rs) | Five minutes or 24 hours | Five minutes or 24 hours | Trial. The longer window depends on the device clock. |
| Family action or device proposal | [Typed terms](../crates/pact-protocol/src/action.rs) | Review and reply | Review and reply | Trial. Five minutes. Consent alone cannot change trust or execute an action. |
| Details confirmation or payment opinion | [Trial requests](../crates/pact-trial/src/details.rs) | Requests → the selected contact | Requests → the selected contact | Trial ([ADR-053](adr/0053-new-request-types.md)). The release does not exchange requests. |
| Call check | [Codec and policy](../crates/pact-protocol/src/request.rs) | None | None | Library only ([ADR-053](adr/0053-new-request-types.md)). The trial rejects this type. |
| Optional biometric approval key ([ADR-054](adr/0054-biometric-approval-key.md#platform-layers)) | [Pairing and answer checks](../crates/pact-protocol/src/pairing.rs) | [Setting](../apps/ios/Pact/BiometricKeySettings.swift), pairing and answers | [Setting](../apps/android/app/src/main/kotlin/dev/po4yka/pact/BiometricKeySetting.kt), pairing and answers | Trial. A release build does not pair. No check on a phone with the key in use. A revocation [ends the key](adr/0054-biometric-approval-key.md#end-of-the-key-at-a-revocation); the release check for this has no caller. |
| Local alert | A new verified request must commit first | Optional system alert | Optional notification channel | Trial. A tap opens Pact. |
| Remote alert | [Relationship and direction checks](../crates/pact-trial/src/notification.rs) | Optional CloudKit build, iPhone to iPhone | No remote sender | Trial. The sender must transfer the request separately. |

## Transfer and device changes

| Capability | Rust | iOS | Android | Availability |
| --- | --- | --- | --- | --- |
| Request and reply | [Capsule checks](../crates/pact-trial/src/capsule.rs) | Text, file, system share, foreground Bluetooth LE | Text, file, system share, foreground Bluetooth LE | Trial. For a mixed pair, Android shows the Bluetooth invitation and iOS scans it. |
| QR for a request or reply | [Multipart codec](../crates/pact-trial/src/qr/mod.rs) | Show and scan | Show and scan | Trial. A scan still needs normal verification. |
| Emergency copy | [Verify a public card and its self-revocation](../crates/pact-trial/src/emergency.rs) | Save PDF and scan | Save PDF and scan | Trial. A recipient checks the event against the original pin. |
| Trust history and linked phone permissions | [Verify and apply changes](../crates/pact-trial/src/trust.rs) | Trust history and permissions | Trust history and permissions | Trial. The primary can restrict or revoke its linked phone. Share each change manually. |
| Device receive generation | [Stage a common key](../crates/pact-trial/src/rotation/device.rs) | Change receive key | Change receive key | Trial. One confirmation per contact. Emergency closure has no overlap. |
| Pending count and request shortcut | Saved incoming reviews | Optional app icon count | Optional notification count | Trial. The shortcut opens Requests. The launcher controls badge display. |
| Block or revoke | [Device authority](../crates/pact-trial/src/revocation.rs) | Local block or signed self-revocation | Local block or signed self-revocation | Trial. A peer must receive and verify the event. |
| Remove a device | [Removal rules](../crates/pact-trial/src/removal.rs) | Contact details and blocked devices | Contact details and blocked devices | Trial. Deletes the local record and history. Only a new pairing can add the device again. |
| Link two phones | [Proof and signed link](../crates/pact-trial/src/devices.rs) | Exchange device files | Exchange device files | Trial. Each phone keeps its own keys and permissions. |
| Introduce a contact | [Consent and direct confirmation](../crates/pact-trial/src/introduction.rs) | Three-phone exchange | Three-phone exchange | Trial. The primary phone must know the contact in person. The new pair sees the origin of the link. |
| Local trust circle | [Check and apply evidence](../crates/pact-trial/src/circle.rs) | Select members and exchange files | Select members and exchange files | Trial. One local circle. Manual delivery of self-revocation evidence. |
| Change the receive key for one contact | [Offer, challenge and proof](../crates/pact-trial/src/rotation.rs) | Select one relationship | Select one relationship | Trial. After a device-wide change, each contact confirms the same generation. |
| Export, restore and replace a phone | [Archive and replacement](../crates/pact-trial/src/archive/replacement.rs) | Export or import an encrypted file | Export or import an encrypted file | Trial. Restore history under a fresh identity. Check the separate self-revocation and pair again. |

## How to check a change

1. Check the [Rust API](../crates/pact-ffi/src/lib.rs) and the [trial API](../crates/pact-trial/src/lib.rs) separately. A generated binding alone does not make a feature available.
2. Trace the user action in [PactRequests](../apps/ios/Packages/PactRequests/Sources/PactRequests) and [the Android request module](../apps/android/feature/request/src). Check the [iOS](../apps/ios/README.md) and [Android](../apps/android/README.md) build instructions.
3. Check the [profile registry](../crates/pact-types/src/profile.rs) and the [admission policy](adr/0040-release-payment-preview.md). Update this table when a build gains or loses a path. Keep the [release evidence](RELEASE-READINESS.md) separate.

A trial update can change the journal or archive format. Older builds can reject newer records. Do not downgrade a trial installation with saved data. Never promote trial contacts or decisions to trusted release data.
