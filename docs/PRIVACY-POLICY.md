<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact privacy policy (draft)

**Unpublished draft for review.** The original draft is dated 20 December 2026. This text is not legal advice. Before publication, the owner of the developer accounts must complete these steps.

1. Fill in the legal name, postal and contact addresses, effective date and age. Resolve each decision in square brackets.
2. Remove each paragraph, row or section marked **Trial build only** for a function that the published build omits. For each function that ships, remove the label and update the summary, rights and store answers. Check links after these edits.
3. Compare the text with the signed builds and [store answers](#store-answers-for-the-current-release-build). Confirm the data practices of each service and SDK. Get legal review for the countries of distribution.
4. Publish only the policy at a stable public URL in English and Russian. The apps have [31 languages](../tools/languages.json). Decide whether the policy needs more translations. Add the link to each app and its store listing. See the [App Review Guidelines §5.1.1](https://developer.apple.com/app-store/review/guidelines/#privacy) and [Google Play User Data policy](https://support.google.com/googleplay/android-developer/answer/10144311).

The policy starts at the next heading. It covers the [main apps](IMPLEMENTATION-STATUS.md#choose-the-build). The [payment preview](adr/0040-release-payment-preview.md), [trial journal](adr/0039-persistent-requests.md), [file transfers](adr/0042-offline-carriers.md), [remote pairing](adr/0046-remote-contacts.md), [alerts](adr/0044-request-alerts.md) and [Android scanner](adr/0047-android-qr-decoders.md) have different data flows.

---

## Privacy policy

Effective date: [date]

Pact is an app for iPhone and Android. This policy explains what Pact does with your data and who can see it.

**Who is responsible.** [Legal name of the developer], [postal address]. Contact us at [contact address].

### Summary

- The release build has a local vault, an optional local journal, build diagnostics, practice screens and a payment preview. It cannot pair phones, send requests or sign replies.
- You do not need a Pact account. We operate no Pact server. The release build does not send us app data automatically. It includes no analytics or advertising.
- We do not sell your data or track you across apps or websites.

### Data that stays on your device

Pact encrypts the records in your local vault. It uses the iPhone Keychain or Android Keystore to protect access to keys on this device. The vault key and the key for incoming requests have separate functions. Pact excludes the vault files from system backups. On Android, it also excludes them from system transfers to other devices. We cannot restore your vault if you lose your phone.

You can prepare a local journal inside the vault. Its screen shows the storage format, event count and available space. Removing closed packet contents does not erase the event records. This journal does not import trial contacts.

The practice screens use sample data. The payment preview checks the amount, currency, account and text you enter on your phone. It does not save the draft in request history, sign it, send it or move money.

**Trial build only.** Use test data. A separate encrypted journal stores paired device names, identifiers, public keys, trust history, requests, replies and results. It also contains secret data for receiving messages. The system protects the signing keys separately. Full terms of completed requests stay in history for up to 90 days. You can clear completed entries earlier. You can also remove a saved device with its requests and history, unless Pact needs the record to keep a revoked device out or to check a link between two phones, or an earlier version of the app blocked the device. These actions do not delete copies on other phones or in exported archives.

### Device features that Pact uses

| Feature | What Pact uses it for | What other people or services can see |
| --- | --- | --- |
| Biometrics or device passcode | The system checks your biometric data or passcode to open protected data. Pact receives the result | Pact does not receive or send your biometric data or passcode |
| Camera (**Trial build only**) | Scan QR codes on the device without saving images | The scanner processes images on the phone. On Android, check the scanner settings below for diagnostic data |
| Bluetooth (**Trial build only**) | Transfer a file while both apps are open. Pact does not use Bluetooth to find your location | Pact encrypts the file for transfer to the other phone. A nearby observer can detect the transfer and estimate its size |
| Local notifications (**Trial build only**) | Announce a new verified request without names or terms | People near your phone can see the alert. If you enable the count, they may also see how many requests need a decision |
| Build report (both builds) | Show the app version, build mode, vault formats and public profile information | If you choose to share the report, the selected app receives the text you reviewed. Device check results stay on your phone |
| Exchange files (**Trial build only**) | Open, save or send a file that you select | A file provider or another app can keep a copy |

Pact does not use your location, address book, microphone or photo library.

### Data that you send to other people

In either build, you can share the text of a build report from **Settings** → **Diagnostics**. Review the text and select a recipient. The receiving app or person can keep a copy.

**Trial build only.** You choose how to exchange data, for example by QR code, Bluetooth, file or messenger. Keep pairing codes and Bluetooth invitations private.

- **Requests and replies.** Pact encrypts their content end to end for the paired device. Your contact can read and share the signed terms and decision. A signed reply can approve or refuse a request.
- **Public data.** The first two files in remote pairing reveal the device name, stable identifier and public keys to anyone who can read them. A signed revocation can also be public, even in a file with the same extension as an encrypted request. A device link or permission change can reveal which devices belong together.
- **The carrier.** A messenger, mail service or file service can see public data. It can also learn the accounts involved, the time, the size and that you used Pact. It can link transfers and keep copies under its own privacy policy.
- **Recovery.** Anyone with the encrypted archive and its recovery key can read the saved history. Keep them separate. A printed emergency copy contains public device data and a signed revocation. Anyone with the copy can distribute the revocation. An archive cannot restore signing keys or permissions.

### iCloud alerts (iPhone, optional)

**Trial build only.** This option needs a special iPhone build. Alerts are off by default in both directions. You and your contact enable each direction separately. The sender must still send the request through another channel. An alert cannot open or approve it.

- The receiving phone subscribes to a random tag for that direction. The sending phone writes the tag to the public CloudKit database for Pact. The record contains no name or request terms. Apple adds a time and an identifier for the creator's iCloud account in the Pact container.
- Apple can see the accounts, tags and times. The [Apple Privacy Policy](https://www.apple.com/legal/privacy/) applies. Pact keeps alert settings and the account identifier in the Keychain on the phone.
- We can see the records in Apple's CloudKit Console. We use them only for alerts. Other Pact users can read the tags, times and creator identifiers and can link activity across records. Anyone with a tag can cause unwanted alerts.
- Pact asks Apple to delete each record after it saves it. When you stop receiving alerts, Pact requests removal of the subscription. Pact retries failed deletions with the original iCloud account and a network connection. If you remove the app, records and subscriptions can remain. Turning alerts off cannot erase the tag on the other phone. Ask the sender to stop using it.

### Caller advice (iPhone, optional)

**Trial build only.** This option needs a special iPhone build. It works only if you turn on **Impersonation Risk Detection** in the iPhone settings and allow Pact to ask. When you review a payment claim that you can approve, Pact asks Apple for a risk level. Your iPhone sends Apple an assessment that it makes, the type of the action and how Pact used the result. Apple combines the assessment with information about your Apple Account. The [Apple notice](https://www.apple.com/legal/privacy/data/en/trust-insights/) describes this. Pact gets only the level. Pact shows advice for a medium or high level. Pact does not save the level or send it to your contact.

### Android QR scanner

**Trial build only.** [Decision: keep the text that matches the verified scanner configuration. Remove this section if the app has no scanner.]

On devices with Google Play services, Pact can use the bundled Google ML Kit scanner. Pact uses ZXing if the services are unavailable or ML Kit fails. Both scanners process images and QR content on the device.

- *Variant A, reporting blocked.* Pact blocks network access for the app and blocks the scanner's connection to the Google Play services telemetry service.
- *Variant B, default reporting.* Google receives device and app details, an installation identifier, scanner settings and version, input and output sizes, timing, events and error codes. Google uses these data for diagnostics and usage analytics. The connection also reveals the network address of the device. See the [ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).

### Children

Pact is not intended for children under [age]. If you think we received data from a child, contact us at [contact address].

### Security

Pact uses encryption and system access controls to protect local records. No system is free of risk.

**Trial build only.** The system asks you to authorize a signed reply. A verified signature identifies the paired device. It cannot tell you who held the phone or whether the person acted freely.

### Your rights

Depending on where you live, you may have the right to access, correct, delete or export your personal data and to complain to a data protection authority.

- You control the local data. Removing the app deletes its local files. On iPhone, the system can keep the keys of the deleted app. They cannot restore the deleted data. If you install Pact again and **Vault** shows **Delete old keys**, select it. This deletes only the old keys of the local vault. [Decision: verify on physical phones which key entries survive removal. Include the keys of the trial journal and the iCloud alert settings on iPhone, and all keys on Android.]
- **Trial build only.** Remove saved files and archives separately. Contact the recipient or carrier about copies they keep.
- **Trial build only.** For iCloud alerts, turn off the subscription before you remove the app. Contact us about records that remain in the public database. Contact Apple about data Apple retains.
- To exercise your rights or ask a question, contact us at [contact address].

### Changes

If this policy changes, we publish the new text at this address with a new effective date.

---

## Store answers for the current release build

This section is for the owner. Do not publish it with the policy. These proposed answers were prepared for revision `4bb76b18`. The feature descriptions above reflect the main apps through `57a8314d`. Review them again for the local journal and user-initiated sharing of build reports in the current main apps. They assume the [current release boundary](RELEASE-READINESS.md#verify-the-current-release-boundary). Check the final artifacts, permissions, privacy manifests, SDKs and data flows before submission.

| Form | Current release | If the build changes |
| --- | --- | --- |
| App Store, App Privacy | Data Not Collected | For iCloud alerts, treat the CloudKit creator identifier as a User ID linked to an account for App Functionality. Review tags and timestamps for activity data. A random tag does not anonymize the creator. Apply [Apple's definitions](https://developer.apple.com/app-store/app-privacy-details/) to the records that the developer can access |
| App Store, Tracking | No | Review if the app or an SDK starts tracking |
| Play Console, Data safety | No data collected or shared | For ML Kit with reporting, assess Device or other IDs, App info and performance, and App activity under [Google's definitions](https://support.google.com/googleplay/android-developer/answer/10787469). Check the exact SDK version and configuration against the [ML Kit disclosure](https://developers.google.com/ml-kit/android-data-disclosure) |
| Play Console, privacy policy URL | Required | Keep the link current |
| Play Console, Financial features | No financial features. The preview checks a draft locally and moves no money | Review any change to payment functions |

Variant A describes the Android debug build. Repeat the checks in [ADR-047](adr/0047-android-qr-decoders.md#network-access-and-telemetry) on the shipping build before relying on blocked reporting. Neither text authorizes a release. Apply the [scanner release conditions](PLATFORM-STACK.md#39-camera-and-qr-decoding).

The export compliance answers are separate ([ARCHITECTURE.md §16.8](ARCHITECTURE.md#168-distribution-of-the-application)).
