<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact privacy policy (draft)

**Status: draft for review, 20 December 2026. It is not published, and it is not legal advice.** The App Store and Google Play require a privacy policy for each app, with a URL in App Store Connect and the Play Console and a link in the app. Before publication, the owner of the developer accounts:

1. Fills each placeholder in square brackets: the legal name, the contact address, the effective date, and the decisions marked **Decision**.
2. Removes each section marked **Trial build only** for a function that the published build does not have, or keeps it when the function ships.
3. Checks the text against the release build and against [the store answers](#store-answers-for-the-current-release-build) below, and has it reviewed by a lawyer for each country of distribution.
4. Publishes it at a stable URL, in English and Russian, the two languages of the apps.

The policy text starts at the next heading. It describes the release build unless a section says otherwise. The facts come from [ARCHITECTURE.md §16](ARCHITECTURE.md#16-carriers-privacy-and-user-interface), [ADR-044](adr/0044-request-alerts.md), [ADR-047](adr/0047-android-qr-decoders.md) and the code of the two apps.

---

## Privacy policy

Effective date: [date]

Pact is an app for iPhone and Android. It helps you verify the people you trust and confirm a specific request with them. This policy explains which data Pact handles, where the data stays, and who can see it.

**Who is responsible.** [Legal name of the developer], [postal address]. Contact: [contact address].

### Summary

- Pact has no account, no server and no analytics. We, the developer, receive no data from the app, except in the optional iCloud alerts described [below](#icloud-alerts-iphone-optional).
- Your contacts, requests, replies and keys are stored on your device, encrypted.
- What you send to a contact goes through a channel that you choose, for example a messenger, a file or a QR code. The content is encrypted end to end. The service that carries it can see that you sent something, to whom and when.
- Pact has no advertising, does not track you across apps or websites, and does not sell or share data.

### Data that stays on your device

Pact stores these data in an encrypted vault on your device:

- the contacts that you paired with Pact, with their device names, public keys and the history of their devices;
- your requests and replies, their terms (for example an amount, an account and a purpose) and their results;
- the keys of your device. The private keys stay in the secure hardware of the device (the Secure Enclave on iPhone, the Android Keystore on Android) where the device supports it.

The vault is excluded from iCloud and Google backups and from device-to-device transfer. A request keeps its full terms in the history for at most [number] days ([ADR-039](adr/0039-persistent-requests.md)).

We cannot read, recover or delete the data on your device. If you lose the device, Pact cannot restore the vault from a server. You can use the recovery steps of the app.

### Device features that Pact uses

Pact asks for a permission only when you use the function that needs it. You can change each permission in the system settings.

| Feature | What Pact uses it for | What leaves the device |
| --- | --- | --- |
| Face ID, Touch ID, fingerprint, face unlock or device passcode | To open the vault and to authorize a reply. The system checks you, and Pact gets only the result | Nothing |
| Camera (**Trial build only** today) | To scan QR codes for pairing and for transfers. Pact decodes the image on the device and saves no image | Nothing; see [Android QR scanner](#android-qr-scanner) |
| Bluetooth (**Trial build only** today) | To transfer a file between two nearby phones while both apps are open. On Android, Pact does not use Bluetooth to find your location | Encrypted Pact data to the other phone. A person nearby with radio equipment can detect the transfer |
| Notifications (**Trial build only** today) | To tell you that a new request arrived. The text never contains a name, an amount or other request data | Nothing |
| Files and the share sheet | To send and receive Pact files through the app that you select | The file, through the app that you select |

Pact does not use your location, your address book, your microphone or your photo library.

### Data that you send to other people

When you pair with a person, or send a request or a reply, Pact creates encrypted data for that person. You decide how it travels: a QR code on the screen, a nearby Bluetooth transfer, a file, or a message in another app.

- **The person.** The device of your contact receives the name of your device, your public keys and the content that you send. A shared change of trust, for example the removal of a lost phone, can be read by each person who receives it.
- **The carrier.** A messenger, a mail service or a file service that carries the data cannot read its content. It can see the accounts of the sender and the recipient, the time, the size, and that the data comes from Pact. Its own privacy policy applies. Some carriers keep this information or give it to authorities.
- **A saved copy.** A recovery copy that you print or save contains data that a person with the copy can use. Keep it as the app instructs.

### iCloud alerts (iPhone, optional)

**Trial build only.** **Decision:** keep this section if the published build has iCloud alerts.

Alerts between two iPhones are off by default. When you and a contact turn them on, Pact uses Apple CloudKit in the public database of the Pact iCloud container:

- Your iPhone saves a short record that contains only a random tag for that contact. CloudKit adds the time and an identifier of your iCloud account for the Pact container. The record contains no name and no request data.
- Apple processes these data under the [Apple Privacy Policy](https://www.apple.com/legal/privacy/).
- We, the developer, can see the records in the CloudKit tools of Apple. We do not use them for any purpose other than the alert.
- Other users of Pact can read the records of the public database. A person who knows your tag can send you unwanted alerts. An alert never opens or approves a request.
- Pact asks CloudKit to delete each record after it is sent, and it removes your subscriptions when you turn alerts off. The time of deletion depends on Apple.

You can turn alerts off at any time in the app.

### Android QR scanner

**Trial build only.** **Decision:** select one of the two texts, or remove the section if the published build does not use Google ML Kit.

- *Variant A: ML Kit with its network access blocked.* On Android devices with Google Play services, Pact reads QR codes with the on-device Google ML Kit barcode scanner. Pact blocks the network access of the scanner, so it sends no data to Google. The image and the content of the code stay on the device. On other devices Pact uses the open-source ZXing library.
- *Variant B: ML Kit with its default reporting.* On Android devices with Google Play services, Pact reads QR codes with the on-device Google ML Kit barcode scanner. The image and the content of the code stay on the device. ML Kit sends Google information about the device and the app, and performance metrics of the scanner, for diagnostics and usage analytics. The connection also shows Google the network address of the device. See the [ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).

### Children

Pact is not directed to children under [13]. We do not knowingly receive data from children, because we receive no data from the app.

### Security

Pact encrypts the vault and the data that it sends, and it uses the secure hardware of the device. No system is free of risk. A result in Pact shows that the paired device approved the request. It does not show who holds the phone.

### Your rights

Depending on where you live, you can have the right to access, correct, delete or export your personal data, and to complain to a data protection authority.

- The data in the app stays on your device, and you control it there. To delete it, delete the app. [**Decision:** state whether the app also removes the keys in the system keychain, or how the user removes them.]
- For iCloud alerts, turn the alerts off in the app. For data that Apple keeps, contact Apple.
- For data that a carrier keeps, contact that carrier.
- For each other question, contact us at [contact address].

### Changes

If this policy changes, we publish the new text at this address with a new effective date, and the app links to it.

---

## Store answers for the current release build

This section is for the owner and is not part of the policy. It records the answers that match the release build of `main` on 20 December 2026. In that build the camera, Bluetooth, notifications, iCloud alerts and ML Kit compile only in Debug.

| Form | Answer | Changes when |
| --- | --- | --- |
| App Store, App Privacy | Data Not Collected | iCloud alerts ship: *Identifiers, User ID* (the CloudKit record creator), App Functionality, not linked to the identity of the user, not used for tracking. Confirm the "linked" answer with the definitions of Apple |
| App Store, Tracking | No | — |
| Play Console, Data safety | No data collected or shared | ML Kit ships with variant B: *App info and performance* (diagnostics, crash logs) and *Device or other IDs*, collected, by the ML Kit SDK |
| Play Console, privacy policy URL | Required for each app | — |
| Play Console, Financial features | No financial features: Pact shows payment terms for a check but moves no money | The app starts a payment |

The export compliance answers are separate ([ARCHITECTURE.md §16.8](ARCHITECTURE.md#168-distribution-of-the-application)).
