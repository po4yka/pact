<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-056: Share extension on iOS

- Status: Accepted by the project owner on 28 December 2026 for version 1. The code is a candidate for the trial. The [checks](#checks) on an iPhone are open.
- Date: 2026-12-28
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Problem

On Android a messenger can share a message with Pact. On an iPhone the user must copy the message, open Pact and paste it ([ADR-051](0051-delivery-hints.md)). The copy also puts the message on the pasteboard, where another application can ask to read it.

## Decision

The target `PactShare` is a share extension with its own process and the bundle ID `dev.po4yka.pact.share`. It accepts plain text only. The system already opens a `.pact` file directly in Pact.

1. The extension reads the shared text and looks for exactly one capsule, with the [decoder of the application](../../apps/ios/Packages/PactRequests/Sources/PactHandover/CapsuleText.swift).
2. It writes only the encrypted bytes of the capsule to `shared.pact` in the App Group `group.dev.po4yka.pact`. The other text of the message is not kept. The file has the protection class Complete and is not in a backup. A new capsule replaces an old one that Pact did not take, and the user gets no notice of it.
3. It tells the user to open Pact. iOS gives a share extension no supported method to open its application.
4. When Pact becomes active, it reads the file with the limits of an opened file and shows the sender as for each other capsule. Pact does not open the capsule before the user selects **Check message**. The file stays until the user checks or discards the message, so a lock or an end of the session does not lose it. Pact deletes a file that it cannot read.
5. When Pact cannot take the capsule, for example because the screen is recorded, the file stays for the next activation. When another message waits, the shared one comes after it. Pact shows no alert in these cases and does not leave the current screen.

The extension does not link the Rust core. It has no key, no vault, no contact and no network code. It has the Enhanced Security entitlements of the application, and `tools/check_enhanced_security.py` checks both files.

Only the Debug configuration contains the extension, because only the trial can receive a capsule. `tools/check_release_artifacts.py` refuses a release application with an extension.

## Threats

The text comes from an attacker. Assume that an attacker can take control of the extension process with it.

| Attack | Protection | Remains |
| --- | --- | --- |
| A crafted text attacks the decoder | Swift with strict memory safety, one length limit, no Rust and no decryption in the extension. The core checks the capsule again | The system loads the whole text before the limit applies. A very large text can stop the extension |
| The extension replaces the capsule | Pact verifies each capsule in Rust for the selected contact. The file grants no trust | It can remove a message or give a different one, as a messenger can |
| The extension puts a link or a large file at the path | The reader refuses links and files above 68 KiB | None known |
| The extension reads the keys of Pact | It has no access to the Keychain items of the application, because they are not in the App Group. The signing keys need the Secure Enclave and the application | None known |
| The extension adds a Keychain item with the name of an item of Pact | An App Group is also a [Keychain access group](https://developer.apple.com/documentation/security/sharing-access-to-keychain-items-among-a-collection-of-apps), and a search without a group finds its items. The vault and the trial journal refuse an item of an App Group | It can stop Pact from opening its data until the item is removed |
| Pact writes a secret into an item of the extension | The trial journal changes only the item that it checked, by its persistent reference. The vault only adds items, and these go to the group of the application | None known |
| The extension changes the [boot number](0055-ios-boot-identifier.md) | A different number closes the time limits. To keep them open after a restart, the extension must write back the number from before it | An attacker with control of the extension before and after a restart can do this. The monotonic clock starts again, so Rust refuses the time until the phone runs longer than at the last saved value |
| The user shares a message of Pact with Pact | The lookup finds no contact for it | None known |

## Alternatives

- **No extension.** The user can always paste. This stays possible and is the fallback of the extension.
- **A Pact URL scheme.** [ARCHITECTURE.md §8.3](../ARCHITECTURE.md#83-capsule-representations) does not recommend a capsule in a URL.
- **Verify in the extension.** Then the extension needs the contacts and the keys. A process that starts with text of an attacker must not have them.

## Checks

1. Unit tests: the file has only the capsule, a new capsule replaces the old one, and a text without exactly one capsule writes nothing.
2. Unit tests in the application: a lock keeps the message, a second message comes after the first, and bytes without a message are deleted once.
3. Unit tests in the application: an item of the App Group is refused as a vault key and as the trial identity. They need a device passcode.
4. On a simulator with iOS 27.3 on 28 December 2026, Safari shared a message with the extension. Pact opened **Requests** with "Unlock to review the file." The message still waited after an unlock that failed. A text without a message wrote no file.
5. Open: share a message from a messenger on an iPhone, and see the correct sender in Pact.
