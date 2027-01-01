<!-- SPDX-License-Identifier: MPL-2.0 -->

# Remote pairing: draft registry

This is a draft for [Stage A](../../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol). It defines how two people who cannot meet pair their devices in version 1. On 26 December 2026 the owner included this path in version 1 and selected the full commitment in a verified chat ([ADR-053](../../docs/adr/0053-new-request-types.md#remote-pairing-in-version-1)). The crate `pact-protocol` implements its formats and the checks of their bytes, and the [vectors](../vectors/remote-pairing.txt) fix these bytes. No code keeps the state of an exchange or applies the wait of 24 hours, and no release build has a screen for this path. The [Tamarin model](../models/README.md) verifies a part of its properties. The [trial procedure](../../docs/adr/0046-remote-contacts.md) uses other files, codes and signatures.

This page contains only the differences from the [pairing registry](pairing.md). All rules of that registry apply, except where this page replaces them. Use the [encoding rules of the signed object](signed-object.md#encoding-rules). Role 1 is the initiator and role 2 is the responder.

## Verified chat

The commitments go through a **verified chat**. A chat is verified if both people compared its keys before this pairing with the function of the messenger, for example the safety number of Signal. An old chat without this comparison is not sufficient. After a change of its keys, for example with a new phone, the chat is not verified until both people compare the keys again. The chat must be authentic. It does not have to be secret, because a commitment contains no secret.

The two people compare the keys in person, or through a different chat that is already verified. A comparison during the call or in the chat that asks for the pairing is not sufficient, because an impostor can do it. The chat has exactly two people. Before step 1, the application tells each person to remove unknown linked devices from the account of the messenger.

Each person selects the remote path before the first step. Rust cannot see where a text comes from. Thus the application MUST ask the user to confirm the source before Rust accepts the text. The question names the person: did this person make the code, and did it come from your verified chat with this person? A forwarded or copied commitment of a different person does not satisfy steps 1 and 3. An edit of the text removes this confirmation.

The [check of the name](pairing.md#check-of-the-name) also applies. Here the name in the offer must be the name of the person in the verified chat.

The files can go through any carrier. The carrier SHOULD be end-to-end encrypted, because it can read files 1 and 2 ([Limits](#limits)). Before each of these files, the application MUST tell the user what the carrier can read. A different chat for the files hides them from the service of the verified chat. It does not stop an attacker who can write in the verified chat, because no rule checks the source of a file.

## Sequence

| Step | From | Carrier | Content |
| ---: | --- | --- | --- |
| 1 | Initiator | Text, verified chat | The commitment `[1, 5, pairing_id, offer_hash]` |
| 2 | Initiator | File, kind 1 | Its offer, bundle core, biometric bundle or null, identity state and identity policy |
| 3 | Responder | Text, verified chat | The commitment `[1, 6, pairing_id, offer_hash]` |
| 4 | Responder | File, kind 2 | The same five items of the responder |
| 5 | Initiator | File, kind 3 | Capsules with message types 13 and 14 |
| 6 | Responder | File, kind 4 | Capsules with message types 13, 14 and 12 |
| 7 | Initiator | File, kind 5 | Capsule with message type 12 |

Steps 1 and 2 can arrive in any order, and also steps 3 and 4. A device signs nothing before it has the text and the file of the peer and they agree. The responder makes its offer only after the text and the file of the initiator agree.

A device has at most one open exchange with each person. If both people started one, each device rejects the text of the other device (rule 3 below). The person who sent the later text then ends the own exchange and continues as the responder.

One text in each direction is sufficient in this draft. The trial compares a second pair of codes, because its first pair does not cover the encrypted introductions. Here the commitment covers the bundle hash and thus each key, and steps 5 to 7 prove the possession of the management key, the approval key and the encryption key. The [model](../models/README.md#steps-5-to-7-and-the-second-check-of-the-trial) confirms this for the bundle, the management key and the approval key. It has no result for the encryption key. No step proves the possession of a [biometric key](pairing.md#messages) or of a key for the trusted confirmation. The first answer with such a key is the proof.

The initiator stores the contact in the transaction that saves file 5, after it verified the three messages of the responder. The responder stores the contact after it verified file 5. A saved contact on one phone does not show that the other phone has it.

## Commitment text

```text
text = "pactpair1:" || base32(C([1, code, pairing_id, offer_hash]))
```

`code` is 5 for the initiator and 6 for the responder. The base32 has the alphabet `A` to `Z` and `2` to `7` of [RFC 4648, section 6](https://www.rfc-editor.org/rfc/rfc4648#section-6), only capital letters and no padding. The commitment has 103 bytes, so the text has exactly 175 characters. `offer_hash` is the hash of the [offer](pairing.md#offer), with the same label as in person.

The [pairing in person](pairing.md#sequence) uses the codes 1 and 2, and the [device admission](admission.md#sequence) uses 3 and 4. A decoder of one path MUST reject the codes of the other two. This stops a mix of the paths by mistake. It does not stop an attacker, who can build a commitment with any code. The verified chat, the direct scan and the label of the [transcript](#transcript) give that protection.

Rules for the receiver:

1. The user can paste a complete message. The characters with the Unicode property `White_Space` separate its words, and exactly one word starts with `pactpair1:`. No such word, or more than one, is a rejection. The complete message has at most 4096 bytes in UTF-8.
2. The word has exactly 175 characters. Another length, a small letter after the prefix, another character outside the alphabet or an unused bit that is not zero is a rejection. The screen MUST NOT accept a part of the text or a comparison by eye.
3. The initiator accepts only code 6, and the responder accepts only code 5. Its own code is a rejection: the text is reflected, or both people started an exchange.
4. The initiator accepts only its own `pairing_id`. The responder takes the `pairing_id` from the first text that it accepts, and from then on this value is used. The responder rejects a text with a value that it used in an earlier exchange, also if that exchange ended. The application then tells the user to ask the person to start again. An exact copy of the accepted text of an open exchange has no effect.
5. The hash of the offer in the file must be equal to `offer_hash`, and the offer must have the same `pairing_id`. If they are different, the device rejects the file and keeps the text, and the exchange stays at its step. A file that arrives before the text waits for it, and a later file of the same kind replaces a file that waits. The user confirmed the source of the text, and nobody confirmed the source of the file. If a wrong file removed the text, an attacker in the carrier of the files could send such a file, and rule 7 would then not find a second commitment.
6. After the text and the file agree, the offer and the bundle core fix the peer of this exchange. The identity state and the identity policy are fixed when the type 13 check passes. Until then, a file of kind 1 or 2 with the same offer and bundle core can replace them. An exact copy has no effect. A different offer or bundle core for this `pairing_id` is a rejection.
7. The accepted commitment is the first one that passes rules 1 to 4 after the user confirmed its source. After that, a different commitment of the peer can show an attack, with the same `pairing_id` or with another one. The device rejects it, keeps the accepted one, and tells the user to stop and to speak to the person in a different way. The cause can also be that the person started again. If the person confirms this, the user ends the exchange and starts a new one.

### The text in messengers

The first candidate used base64url, and a messenger can change such a text. On 1 January 2027 the owner selected base32 for this reason. The evidence is from the source code of the messengers that [ADR-046](../../docs/adr/0046-remote-contacts.md#two-checks-over-a-separate-channel) names, and from generated commitments with random `pairing_id` and `offer_hash`:

| Messenger and source | Rule for an outgoing text | base64url | base32 |
| --- | --- | --- | --- |
| Telegram for Android, [`parsePattern`](https://github.com/DrKLO/Telegram/blob/6121048fa201/TMessagesProj/src/main/java/org/telegram/messenger/MediaDataController.java#L7750) | Removes the markers of `__text__`, also inside a word | 1,223 of 3,000,000 texts changed, or 1 in 2,450. A new copy of the same text changes again | 0 of 3,000,000 |
| Telegram Desktop, [`lib_ui`](https://github.com/desktop-app/lib_ui/blob/6d7d3a327a10/ui/widgets/fields/input_field.cpp) | The same, but only between separators. The character `-` is a separator | 0 of 3,000,000, but possible | 0 of 3,000,000 |
| Telegram for iOS, [`convertMarkdownToAttributes`](https://github.com/TelegramMessenger/Telegram-iOS/blob/4334a025cfdf/submodules/TextFormat/Sources/ChatTextInputAttributes.swift#L1177) | The same, but only after a space | 0 of 20,000 | 0 of 20,000 |
| Signal, the input fields for [Android](https://github.com/signalapp/Signal-Android/tree/c05596c69b6a), [iOS](https://github.com/signalapp/Signal-iOS/tree/8bbac7867195) and [Desktop](https://github.com/signalapp/Signal-Desktop/tree/2ad75a9dd52d) | No Markdown. Spaces at the ends are removed. Desktop replaces some emoticons, and each one has a character that is not in the two alphabets | No rule applies | No rule applies |
| iMessage | No public source. A text view of macOS keeps a pasted text. It replaces `--` with a dash if a person types it | 2.9% of 20,000 texts contain `--` | No text contains `-` |

The link detector of Apple found no link, telephone number, address or date in 20,000 texts of each form. A link would not change the text. A line that the screen wraps gets no line break in the copied text.

These results come from copies of the named functions and not from the applications. No text went through a real chat, and no other messenger was checked. The [test in real chats](../../docs/DEVICE-TEST-PLAN.md#commitment-text-in-messengers) is open.

## File

```text
file = C([1, kind, [item, ...]])
```

| Kind | Items | Number |
| ---: | --- | ---: |
| 1, 2 | Offer, bundle core, biometric bundle or null, identity state, identity policy | 5 |
| 3 | Capsules with types 13 and 14, in this order | 2 |
| 4 | Capsules with types 13, 14 and 12, in this order | 3 |
| 5 | Capsule with type 12 | 1 |

Each item is a byte string with the exact bytes. An offer without a biometric bundle has null in the place of the bundle. The file has at most 32 KiB. The decoder checks this limit first, and rejects an unknown kind, a different number of items and trailing bytes. The decoder of each item has a limit that no correct item reaches: 384 bytes for the offer, 7168 for the bundle core, 2688 for the biometric bundle, 2048 for the identity state and 64 for the identity policy. A capsule has only the limit of the file.

The file is not signed. `kind` helps the application to select the step, and it proves nothing. The initiator accepts only the kinds 2 and 4, and the responder accepts only the kinds 1, 3 and 5. Each other kind is a rejection. Thus a user who selects the own file in the shared chat gets an error at once. This rule finds a mistake and not an attack. The receiver uses the content only after the checks of this page and of the [pairing registry](pairing.md). Before the device verified the first signed messages of the peer (kind 3 or 4), the screen MUST NOT show the name or the keys of the peer as verified.

## Transcript

The transcript has the 17 elements of the [pairing transcript](pairing.md#transcript) with a different label:

```text
transcript      = C(["Pact/RemotePairing/1", ...])
transcript_hash = SHA512(transcript)
```

Elements 1 to 16 have the same meaning and the same rules. Element 14 is the hash of a policy that obeys the [permitted requests](#permitted-requests) below.

Both people sign this transcript, so they agree that the pairing was remote. Each device builds the transcript with the label of the path that its user selected, and compares the exact bytes. If one device used the remote path and the other device used the path in person, the type 13 check fails.

## Messages

Types 13, 14 and 12 have the bodies, the key usages and the checks of the [pairing messages](pairing.md#messages), with the transcript of this page. `transcript_hash` separates types 14 and 12 from the same messages of a pairing in person. There is no new message type, and no key signs a statement outside the [signed object](signed-object.md).

The [variant with four prompts](../../docs/adr/0049-protocol-freeze.md#decisions) of decision 5 applies to both paths or to neither.

## Permitted requests

The [relationship policy](trust.md#relationship-policy) of a remote pairing has these limits:

- `intents` contains type 1 and can contain the types 2, 7, 8 and 9. The [request registry](approval-request.md) defines them.
- A device MUST reject a remote transcript whose policy contains any other type, for example 3, 4 or 5. It does this before it signs.
- `deferred_intents` obeys the common rule of the trust registry. It is strictly ascending, as `intents`.

The [wait of 24 hours](../../docs/adr/0053-new-request-types.md#remote-contacts) is a local rule and is not in the policy. It belongs to the contact and starts when the device stores the first phone of the contact. The device then stores the remote method, the UTC time, the boot identifier and the elapsed time. The actions "Add a device" and "Change the relationship" do not shorten it. If one of them gives the contact a type of 2, 7, 8 or 9 that no current relationship with this contact permits, the wait of the contact starts again. The device stores the new start in the same transaction as the relationship, and these four types close until the wait ends. If they add no type, the wait does not change. Only a completed pairing in person removes the remote method.

In the same boot, the UTC clock and the elapsed time must both reach 24 hours. After a restart, only UTC is available. A UTC reading that is earlier than the last stored reading keeps the wait closed. The device checks the wait at each use and does not store that it ended, so a corrected clock can close it again.

## Existing contacts

This table replaces the three actions of the [offer rules](pairing.md#offer) for a remote pairing:

| Action | Permitted | Rule |
| --- | --- | --- |
| New contact | Yes | Each value of the peer must be unknown, as in person. The offer can have a biometric bundle |
| Change the relationship | Only if the current relationship is remote | The device, the bundle hash, the identity state and the `biometric_bundle_hash` are the stored ones. A different biometric value, also null, is a rejection |
| Add a device | Only if the contact is remote | The rules of the action in person apply: the stored identity state lists the phone with its bundle hash. This state comes from an earlier pairing with a phone of this person or from an accepted [admission](admission.md) ([question 8](../../docs/adr/0053-new-request-types.md#questions-for-the-owner)). The phone also needs both commitments. It has the requests that are open for the contact. Its `biometric_bundle_hash` must be null |
| Replace the contact | No | "This is my new phone" is an easy pretext for an attacker |

The messenger that carries a remote pairing is usually on the same phone, behind the same passcode. Thus only a meeting can add, replace or remove the biometric key of a stored contact ([ADR-054](../../docs/adr/0054-biometric-approval-key.md#pairing)).

A contact is remote if no phone of this person has a pairing in person. A revoked phone also counts. If one phone has it, each other phone of this person also needs a pairing in person. A completed pairing in person of one phone thus closes each request type of the remote relationships with the other phones, until they also pair in person. These phones stay paired and not revoked, so each of them then uses the action "Change the relationship" in person. A remote pairing MUST NOT change a relationship from a pairing in person. A pairing in person can change a remote relationship with the action "Change the relationship".

A remote contact who lost the only phone has a new identity, so the pairing makes a new contact with a new wait. The old contact stays trusted until the user ends it. Thus the application asks if this person already has a contact. It compares the file of the person with the stored values before it gives advice:

| Values in the file | Advice of the application |
| --- | --- |
| The device ID of a phone of a remote contact, and this phone is paired and not revoked | Select "Change the relationship". Do not end the trust |
| The `member` of a remote contact, and a phone that the stored identity state lists and that is not paired | Select "Add a device". Do not end the trust |
| Any other stored `member`, device ID, bundle hash or key, for example of a contact from a pairing in person | The pairing is a rejection. Do not end the trust, and speak to the person in a different way. Another person can copy a `member`. A contact from a pairing in person can add or change a phone only in person |
| No stored value, and the old contact is remote | End the trust in the old contact |
| No stored value, and the old contact is from a pairing in person | Keep the old contact, and speak to the person in a different way. An attacker could otherwise push out the real contact |

In the first two rows, a higher version of the identity state first needs the trust events between the two states. In the first row, a different biometric value needs a meeting.

After the trust ended, the stored values stay rejected. Thus a wrong advice in the first three rows would block the phone until the person makes a new identity.

The [trust registry](trust.md#self-revocation) can tell a contact to select "Replace the contact", if the self-revocation of the first phone arrived before the admission of the second phone. A remote contact cannot do this. The user ends the old contact, and the second phone starts a new identity. A new phone usually also changes the keys of the messenger, so the two people must first verify a chat again.

## End of an exchange

- An exchange that is not complete ends 24 hours after its start. For the initiator, the start is the creation of its offer. For the responder, it is the acceptance of the text of the initiator. A file 1 that waits for its text is deleted 24 hours after the device stored it, by the same rules. The device measures this time with its own clock. No file contains a time, so a late file only finds an exchange that ended.
- In the same boot, the exchange ends when the UTC clock or the elapsed time reaches 24 hours. It also ends when the elapsed time is earlier than at the start. After a restart, only UTC is available. In each case, a UTC reading that is earlier than the last stored reading ends the exchange.
- The user can end an exchange that is not complete at any time.
- The end deletes the pending challenge and the provisional routes. The device MUST NOT use the `pairing_id`, the nonce or the route again. Each device keeps the `pairing_id` values that it used.
- A device keeps the exact bytes of its text and of each of its files until the exchange ends, and a resend uses them. The last file is not sufficient: if the carrier changed the identity state in file 1 or 2, the peer finds this only with the next file, and then needs file 1 or 2 again. A resend needs no new signature.
- Each signed message of an exchange uses the identity state of the file 1 or 2 that this device sent. If an admission or a permission change gives a new own state before the end, the exchange continues with the earlier state. The device sends this trust event to the person only after the exchange. If a stored contact gets the event earlier in a different way, the check in the next point rejects the peer and changes no contact. A revocation of this device or of another own device ends the exchange. If the device already sent file 4, the person can have a contact with the earlier state, in which the revoked device is active. The application then offers at once to send the revocation to this person.
- The device repeats the checks of [existing contacts](#existing-contacts) in the transaction that stores the contact.
- A rejection of a file or a text changes no contact.

### Stored state

A lock or a restart of the application does not end an exchange. A device stores the state in one transaction before it shows or sends a text or a file, and before it reports a text or a file as accepted or as waiting. The state has: its role, the person and the action that the user selected, its text and its files, the texts and files of the peer that it accepted or that wait, the answers of the user about the source and the name, `relationship_id`, the relationship policy, its challenge, and the readings of the clocks. The challenge is a secret, so only the encrypted store can contain it.

### A lost file 5

The initiator stores the contact before the responder has file 5. If this file is lost, only one phone has the contact. An attacker in the carrier of the files can cause this.

- The initiator keeps file 5 for 24 hours after it stored the contact, and the user can send it again. The exchange of the responder started before that time, so it does not end later.
- If the exchange of the responder ended, the two people start a new exchange. The person whose phone has the contact selects "Change the relationship". The other person selects the same action as before.
- "Change the relationship" needs the stored `biometric_bundle_hash`. Thus a responder that sent file 4 keeps the public biometric bundle of that exchange after its end, or the fact that it offered none. It keeps it with the name and the `member` of the person, and the user can select this unfinished pairing for the new exchange. It deletes them when a pairing with this person is complete, or when the user deletes the unfinished pairing. In the new exchange, the device offers the same value, also if the biometric key [stopped](../../docs/adr/0054-biometric-approval-key.md#a-change-of-the-biometric-set-and-recovery) since then.
- "Change the relationship" also needs the stored identity state. If the own state of that responder changed after file 4, the other person first needs the trust events between the two states. The application of the responder offers to send them.
- If the new exchange adds no request type to the stored contact, the wait of that phone does not change ([permitted requests](#permitted-requests)). The wait of the other phone follows the same rules: it starts when that phone stores the first phone of the contact.

## Limits

- An attacker who can write in the verified chat as the other person can pair as that person. Examples are a stolen account and a device that the attacker linked to the account.
- A person who has the phone of a remote contact, its passcode and its messenger can admit another phone and add it remotely. This can be a thief, or a person who had the phone for a short time and returned it. The owner accepted this risk for both ([question 8](../../docs/adr/0053-new-request-types.md#questions-for-the-owner)).
- The pairing does not show who holds the phone. It shows that the verified chat and the keys belong together.
- The carrier of files 1 and 2 can read the names, members, routes and public keys. A carrier that sees both chats can connect the two commitments with these files.
- People who never compared the keys of a chat cannot use this path. They must meet once, or compare the keys through a different verified chat. Version 1 has no path with a mutual witness ([question 7](../../docs/adr/0053-new-request-types.md#questions-for-the-owner)).
- A text of 175 characters is not for a voice call. This path has no short code.

## Open

- The [results that the model does not have](../models/README.md#what-the-results-show).
- The [test of the text in real chats](../../docs/DEVICE-TEST-PLAN.md#commitment-text-in-messengers), with Signal, Telegram and iMessage. The owner does it, because it needs accounts and two people.
- The names of the file type. The proposal is the extension `.pactpair`, the MIME type `application/vnd.pact.pair` and the iOS type `dev.po4yka.pact.pair`. It has the pattern of `.pactdevice` ([ADR-042](../../docs/adr/0042-offline-carriers.md#files)) and `.pactinvite` ([ADR-046](../../docs/adr/0046-remote-contacts.md#boundaries-and-format)), and the word of the prefix `pactpair1:`. The trial keeps `.pactinvite` for its own format. A carrier can change a name or a type, so the device selects the format only from the content. The names do not change frozen bytes. The owner confirms them before the first build that registers them.

Claude Code and Codex reviewed this page on 1 January 2027. The [threat analysis](../threat-model/README.md#review-of-1-january-2027) has the findings and what the review did not cover. No person has reviewed it.
