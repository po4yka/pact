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

Steps 1 and 2 can arrive in any order, and also steps 3 and 4. A device signs nothing before it has the text and the file of the peer and they agree.

One text in each direction is sufficient in this draft. The trial compares a second pair of codes, because its first pair does not cover the encrypted introductions. Here the commitment covers the bundle hash and thus each key, and steps 5 to 7 prove the possession of these keys. The [model](../models/README.md#steps-5-to-7-and-the-second-check-of-the-trial) confirms this for the bundle, the management key and the approval key. It has no result for the encryption key.

The initiator stores the contact in the transaction that saves file 5, after it verified the three messages of the responder. The responder stores the contact after it verified file 5. A saved contact on one phone does not show that the other phone has it.

## Commitment text

```text
text = "pactpair1:" || base64url(C([1, code, pairing_id, offer_hash]))
```

`code` is 5 for the initiator and 6 for the responder. The base64url has no padding. The commitment has 103 bytes, so the text has exactly 148 characters. `offer_hash` is the hash of the [offer](pairing.md#offer), with the same label as in person.

The [pairing in person](pairing.md#sequence) uses the codes 1 and 2, and the [device admission](admission.md#sequence) uses 3 and 4. A decoder of one path MUST reject the codes of the other two. This stops a mix of the paths by mistake. It does not stop an attacker, who can build a commitment with any code. The verified chat, the direct scan and the label of the [transcript](#transcript) give that protection.

Rules for the receiver:

1. The user can paste a complete message. The characters with the Unicode property `White_Space` separate its words, and exactly one word starts with `pactpair1:`. No such word, or more than one, is a rejection. The message has at most 4 KiB.
2. The word has exactly 148 characters. Another length, a character outside base64url or an unused bit that is not zero is a rejection. The screen MUST NOT accept a part of the text or a comparison by eye.
3. The initiator accepts only code 6, and the responder accepts only code 5. Its own code is a reflected text and a rejection.
4. The initiator accepts only its own `pairing_id`.
5. The hash of the offer in the file must be equal to `offer_hash`, and the offer must have the same `pairing_id`. If they are different, the device accepts neither the text nor the file, and the exchange stays at its step.
6. After the text and the file agree, the offer and the bundle core fix the peer of this exchange. The identity state and the identity policy are fixed when the type 13 check passes. Until then, a file of kind 1 or 2 with the same offer and bundle core can replace them. An exact copy has no effect. A different offer or bundle core for this `pairing_id` is a rejection.
7. A second, different commitment for this `pairing_id` can show an attack. The device rejects it and tells the user to stop and to speak to the person in a different way.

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

Each item is a byte string with the exact bytes. An offer without a biometric bundle has null in the place of the bundle. The file has at most 32 KiB. The decoder checks this limit first, and rejects an unknown kind, a different number of items and trailing bytes. Each item keeps the limit of its own registry.

The file is not signed. `kind` helps the application to select the step, and it proves nothing. The receiver uses the content only after the checks of this page and of the [pairing registry](pairing.md). Before the device verified the first signed messages of the peer (kind 3 or 4), the screen MUST NOT show the name or the keys of the peer as verified.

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
- `deferred_intents` obeys the common rule of the trust registry.

The [wait of 24 hours](../../docs/adr/0053-new-request-types.md#remote-contacts) is a local rule and is not in the policy. It belongs to the contact and starts when the device stores the first phone of the contact. The device then stores the remote method, the UTC time, the boot identifier and the elapsed time. The actions "Add a device" and "Change the relationship" do not shorten it. If one of them gives the contact a type of 2, 7, 8 or 9 that no current relationship with this contact permits, the wait of the contact starts again. The device stores the new start in the same transaction as the relationship, and these four types close until the wait ends. If they add no type, the wait does not change. Only a completed pairing in person removes the remote method.

In the same boot, the UTC clock and the elapsed time must both reach 24 hours. After a restart, only UTC is available. A UTC reading that is earlier than the last stored reading keeps the wait closed. The device checks the wait at each use and does not store that it ended, so a corrected clock can close it again.

## Existing contacts

This table replaces the three actions of the [offer rules](pairing.md#offer) for a remote pairing:

| Action | Permitted | Rule |
| --- | --- | --- |
| New contact | Yes | Each value of the peer must be unknown, as in person. The offer can have a biometric bundle |
| Change the relationship | Only if the current relationship is remote | The device, the bundle hash, the identity state and the `biometric_bundle_hash` are the stored ones. A different biometric value, also null, is a rejection |
| Add a device | Only if the contact is remote | The rules of the action in person apply: the stored identity state lists the phone with its bundle hash, after an accepted [admission](admission.md). The phone also needs both commitments. It has the requests that are open for the contact. Its `biometric_bundle_hash` must be null |
| Replace the contact | No | "This is my new phone" is an easy pretext for an attacker |

The messenger that carries a remote pairing is usually on the same phone, behind the same passcode. Thus only a meeting can add, replace or remove the biometric key of a stored contact ([ADR-054](../../docs/adr/0054-biometric-approval-key.md#pairing)).

A contact is remote if no phone of this person has a pairing in person. A revoked phone also counts. If one phone has it, each other phone of this person also needs a pairing in person. A completed pairing in person of one phone thus ends the remote relationships with the other phones, until they also pair in person. A remote pairing MUST NOT change a relationship from a pairing in person. A pairing in person can change a remote relationship with the action "Change the relationship".

A remote contact who lost the only phone has a new identity, so the pairing makes a new contact with a new wait. The old contact stays trusted until the user ends it. Thus the application asks if this person already has a contact. If the old contact is remote, it tells the user to end the trust in it. If the old contact is from a pairing in person, it tells the user to keep it and to speak to the person in a different way. An attacker could otherwise push out the real contact.

The [trust registry](trust.md#self-revocation) can tell a contact to select "Replace the contact", if the self-revocation of the first phone arrived before the admission of the second phone. A remote contact cannot do this. The user ends the old contact, and the second phone starts a new identity. A new phone usually also changes the keys of the messenger, so the two people must first verify a chat again.

## End of an exchange

- An exchange that is not complete ends 24 hours after the device created its offer. The device measures this time with its own clock. No file contains a time, so a late file only finds an exchange that ended.
- In the same boot, the exchange ends when the UTC clock or the elapsed time reaches 24 hours. It also ends when the elapsed time is earlier than at the creation of the offer. After a restart, only UTC is available. In each case, a UTC reading that is earlier than the last stored reading ends the exchange.
- The end deletes the pending challenge and the provisional routes. The device MUST NOT use the `pairing_id`, the nonce or the route again.
- A device keeps the exact bytes of its last text and file, and a resend uses them. A resend needs no new signature.
- A rejection of a file or a text changes no contact.

## Limits

- An attacker who can write in the verified chat as the other person can pair as that person. Examples are a stolen account and a device that the attacker linked to the account.
- A person who has the phone of a remote contact, its passcode and its messenger can admit another phone and add it remotely. This can be a thief, or a person who had the phone for a short time and returned it. The owner accepted this risk for both ([question 8](../../docs/adr/0053-new-request-types.md#questions-for-the-owner)).
- The pairing does not show who holds the phone. It shows that the verified chat and the keys belong together.
- The carrier of files 1 and 2 can read the names, members, routes and public keys. A carrier that sees both chats can connect the two commitments with these files.
- People who never compared the keys of a chat cannot use this path. They must meet once, or compare the keys through a different verified chat. Version 1 has no path with a mutual witness ([question 7](../../docs/adr/0053-new-request-types.md#questions-for-the-owner)).
- A text of 148 characters is not for a voice call. This path has no short code.

## Open

- The [results that the model does not have](../models/README.md#what-the-results-show).
- An independent review of this page. No person or tool other than the author has reviewed it.
- A test that each supported messenger keeps the text. Some messengers use `_` for formatting. A changed text gives a rejection and not a false match, but the user cannot continue. If a messenger changes the text, use base32: 165 characters without `_` and `-`.
- The file extension and the MIME type. The trial uses `.pactinvite` for its own format. They do not change frozen bytes.
