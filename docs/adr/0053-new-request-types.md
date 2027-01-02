<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-053: Request types for a call, new details and a second opinion

- Status: Candidate. On 26 December 2026 the owner decided all eight [questions](#questions-for-the-owner), and on 27 December 2026 the wait after an added request type and the risk of a returned phone. The [request registry](../../protocol/schemas/approval-request.md) has the three types, and the release crates have their codec, policy rules and [vectors](../../protocol/vectors/README.md). Since 30 December 2026 the trial offers `details_confirmation` and `payment_opinion` on both platforms and applies the wait of a remote contact. It still rejects `call_check`. The texts and the remote pairing registry are drafts. It has a wider scope than [ARCHITECTURE.md §2.1](../ARCHITECTURE.md#21-primary-scenarios), more requests for the remote contacts of [ADR-046](0046-remote-contacts.md), and a [remote pairing in version 1](#remote-pairing-in-version-1).
- Date: 2026-12-26
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Problem

Pact has no typed question for three situations:

1. **A call with a familiar voice.** A [contact check](../../protocol/schemas/approval-request.md#structured-intent) has an empty map. It confirms that the paired device answered. It does not say that its user is in the call.
2. **New details.** A person writes "this is my new number" or "send it to my new account". No request can confirm such a value.
3. **A request for money from a party that is not a contact**, for example a person who claims to work for a bank. A payment request asks a contact "did you request this transfer?". It cannot ask a different contact for an opinion.

## Proposed types

Values 7 to 9 are the first free values of the [intent type table](../../protocol/schemas/approval-request.md#value-tables). Each map obeys the encoding rules of that registry. The request already names the responder, so the maps have no `speaker` field.

| Value | Intent type | What an approval confirms | Freshness |
| ---: | --- | --- | --- |
| 7 | `call_check` | "I am in a call of this kind with the requester" | Interactive only |
| 8 | `details_confirmation` | "This number or account is mine" | Interactive or deferred |
| 9 | `payment_opinion` | "I read these terms and do not object to this transfer" | Interactive or deferred |

### `call_check`

| Key | Field | Type | Rule |
| ---: | --- | --- | --- |
| 1 | `channel` | unsigned integer | 1 for a voice call, 2 for a video call |

A message is not a channel. The requester can read a message hours after it was sent, so "I am writing to you" has no clear time. For a message, use a payment request or `details_confirmation`.

### `details_confirmation`

| Key | Field | Type | Rule |
| ---: | --- | --- | --- |
| 1 | `kind` | unsigned integer | 1 for a phone number, 2 for a bank account |
| 2 | `value` | text | Kind 1: `+` and 1 to 15 ASCII digits, and the first digit is not 0. Kind 2: 1 to 34 ASCII letters and digits, the same as `account` of the beneficiary |

An approval changes no contact and saves no number. A transfer to the new account still needs its own payment request. Email addresses and messenger names are not included: they need rules for characters that look the same and for the name of the service.

### `payment_opinion`

| Key | Field | Type | Rule |
| ---: | --- | --- | --- |
| 1 | `amount_minor` | unsigned integer | As in `claim_confirmation` |
| 2 | `currency` | text | As in `claim_confirmation` |
| 3 | `beneficiary` | map | The beneficiary map |
| 4 | `purpose` | text | Critical text |
| 5 | `claimed_requester` | text | Who asks for the money, in the words of the user. The rules of `subject` in [action approval](../../protocol/schemas/approval-request.md#action-approval) apply, with the limit of 128 bytes |
| 6 | `formatting_rules` | unsigned integer | Exactly 1 |

The answer is an opinion. It gives no permission, and the requester makes the decision. The application tells the user to select a person who is not the one that asks for the money. Pact cannot check this, because `claimed_requester` is text. The deferred profile is useful here: a delay is part of the [usual advice against impersonation](../ARCHITECTURE.md#12-relation-to-the-original-family-totp-idea).

## Remote contacts

The owner accepted this section on 26 December 2026. It changes the limit of [ADR-046](0046-remote-contacts.md), which permitted contact checks only. People who live far apart cannot use Pact for a payment or a call under that limit. The trial builds have applied the new limit since 30 December 2026. A release build does not exchange requests.

| Request | Paired in person | Remote, during the wait | Remote, after the wait |
| --- | --- | --- | --- |
| `contact_check` | Yes | Yes | Yes |
| `claim_confirmation`, `call_check`, `details_confirmation`, `payment_opinion` | Yes | No | Yes |
| `action_approval`, `device_admission`, `device_revocation` | Yes | No | No |

The wait is 24 hours. An attacker can persuade a person to add a remote contact during a call and use this contact at once. A false "bank employee" could then confirm the call and not object to the transfer. Thus one wait applies to all four types, and not only to the payment request. One day gives the person time to speak to somebody in a different way. No measurement supports this exact value, and the [technology review](../research/2026-11-30-technology-review.md) found no measured effect of payment delays.

The types of the last row stay with an in-person pairing. A pickup of a child or a handover of keys cannot be undone, and a device proposal concerns the trusted devices.

Rules of the wait:

1. Each phone counts from its own stored time of acceptance. Rust applies the wait to a request that the phone signs and to a request that it receives. The later phone decides when both directions work.
2. The wait is a local rule. No message carries it, and no message can shorten it.
3. No button ends the wait. An in-person pairing of the same devices ends it at once. Each request type of the remote relationships with the other phones of this contact then closes, until these phones also pair in person.
4. In the same boot, the UTC clock and the elapsed time must both reach 24 hours. After a restart, only UTC is available. A UTC reading that is earlier than the last stored reading keeps the wait closed. The stored reading moves in [steps of one minute](0045-device-continuity.md#deferred-checks-and-claims). The phone checks the wait at each use.
5. The contact shows the date and time when the other requests open. A request that arrives too early shows the same date and time, and Pact sends no answer.
6. A result keeps the fact that the keys were not verified in person.
7. The wait belongs to the contact and not to one phone. A second phone of a remote contact gets no wait of its own: it has the requests that are open for the contact at that time.
8. An added request type starts a new wait. The owner decided this on 27 December 2026. A type is added if a remote pairing gives the contact a type of 2, 7, 8 or 9 that no current relationship with this contact permits, with "Change the relationship" or with "Add a device". Rule 7 has one wait for the contact, so all four types close until the new wait ends. A remote pairing that adds no type does not start the wait.

In the trial, the rules are the same for a check through a separate chat and for a mutual witness, because a witness can also be deceived. Version 1 has no path with a witness. The trial does not group the phones of one remote person: each phone is a separate contact with its own wait. This is stricter than rule 7.

## Text on the screens

These English drafts follow the [writing rules](../DESIGN.md#6-writing). The final text needs all [languages](../../tools/languages.json) before a build can show it.

| Type | Question on the review screen | Approve button | Result after an approval |
| --- | --- | --- | --- |
| `call_check` | Are you in a video call with the user of this device? | Confirm that I am in this call | The device confirmed a video call with you. This does not identify the person in the call. |
| `details_confirmation` | Is this your phone number? | Confirm that this is my number | The device confirmed this phone number. Pact did not change the contact. |
| `payment_opinion` | Do you object to this transfer? | Answer that I do not object | The device does not object to this transfer. This is an opinion. It does not show that the request for money is real. |

The decline button of `payment_opinion` is "Advise against this transfer". The other two types keep "Decline request". A decline does not prove fraud. The result screen shows the current advice after a decline: stop, and contact the person in a way that is already known.

## Limits

- **Relay.** An attacker can call Anna as Boris and call Boris as Anna at the same time. Boris then truthfully confirms a call, and Anna gets an approval. A spoken code does not help, because the attacker can repeat it. Thus no text can say that the caller is verified. This is the relay limit of the [threat model](../ARCHITECTURE.md#32-adversaries-and-protection-limits).
- **False confidence.** The person who gives an opinion can be wrong or deceived. The result must not look like a permission to pay.
- **A patient attacker.** The wait stops the use of a new remote contact in the same call. It does not stop an attacker who returns the next day. A person who moves the phone clock forward and restarts the phone can also shorten the wait. A phone that gives no boot identifier uses an identifier of the application process. On such a phone, a restart of the application counts as a restart of the phone.
- **A stolen chat.** A remote pairing is only as good as the chat that carries the commitment. An attacker who controls this chat can pair as the other person.
- **A second phone of a thief or of a person who returned the phone.** A thief who has the phone of a remote contact and its passcode can admit another phone and pair it remotely with each remote contact. After the wait of the contact, this phone can answer at once. A self-revocation of the first phone does not remove it. A person who had the phone for a short time and returned it can do the same, with access to the verified chat at that time or later. The owner of the phone can miss this, because the phone is not lost. The project owner accepted the risk of a thief with question 8, and the risk of a returned phone on 27 December 2026.
- **Disclosure.** An opinion shows the payment to one more person. Each signed approval is [transferable](../ARCHITECTURE.md#164-history-and-transferability-of-proofs).
- **Delivery time.** A call check needs a transfer in each direction in five minutes, during the call. Only a carrier that works when the two people are apart counts. Bluetooth LE and QR codes need the two phones in one place. No measurement exists. If two phones cannot do this, the type has no use without a faster carrier.

## Effect on the protocol

- **Both phones need the new version.** An older decoder rejects an unknown intent type as malformed input.
- **Existing contacts must pair again.** The [relationship policy](../../protocol/schemas/trust.md#relationship-policy) pins the permitted types at the pairing. Before 30 December 2026 the trial pinned types 1 to 5; it now pins types 1 to 5, 8 and 9. The same two devices can pair again in person and change only the policy ([additional decision 3](0049-protocol-freeze.md#additional-decisions)).
- **Deferred types.** The policy accepted only types 1 and 2 in `deferred_intents`. It now also accepts types 8 and 9.
- **Linked phones.** The approval value 1 of a [device entry](../../protocol/schemas/trust.md) permits all intent types. It then includes the new types without a new event. Value 2 still permits only `contact_check`.
- **Remote contacts.** Both people signed a context with the label `Pact/Trial/Remote/ContactCheck/1`, so an old confirmation MUST NOT permit more. The wider set needs a new label and a relationship policy with the types 1, 2, 7, 8 and 9. The current policy hash of a remote contact is the transcript digest, and it lists no types. An existing remote contact keeps contact checks only until the two people meet, or remove the contact on both phones and repeat the remote procedure. In the trial, the label `Pact/Trial/Remote/Requests/1` fixes the set of types 1, 2, 8 and 9, and the trial pins no policy for a remote contact.
- **Time of the change.** Do it before step 4 of the [protocol freeze](0049-protocol-freeze.md#how-to-freeze). After that step, a change of a frozen byte is a new profile.

## Remote pairing in version 1

On 26 December 2026 the owner included the remote pairing in version 1. The trial procedure of [ADR-046](0046-remote-contacts.md) cannot go into version 1 without a change. It signs a statement outside the [signed object](../CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object), it signs no list of permitted requests, and no model covers it. The work in the table is a [condition of the freeze](0049-protocol-freeze.md#work-that-a-decision-does-not-replace), so the freeze waits for it.

On the same day the owner selected the mechanism: the full commitment in a verified chat. The [remote pairing registry](../../protocol/schemas/remote-pairing.md) is a draft of rows 1 to 7. The [threat analysis](../../protocol/threat-model/README.md#attacks-on-the-remote-pairing) is row 8. The [Tamarin model](../../protocol/models/README.md) is row 9. It verifies the agreement on the path, and each lemma of the remote run has a result. The agreement on the persons needs the [check of the name](../../protocol/schemas/pairing.md#check-of-the-name). The [vectors](../../protocol/vectors/remote-pairing.txt) of row 10 exist since 30 December 2026.

The basis is the [pairing registry](../../protocol/schemas/pairing.md#sequence). In person, steps 1 and 3 show a commitment to the offer in a QR code. The remote path sends the same commitment as text through a chat that both people verified before. With its prefix the text has 175 characters, and the user copies it. It had 148 characters until 1 January 2027, when the owner selected base32, because [a messenger can change base64url](../../protocol/schemas/remote-pairing.md#the-text-in-messengers). It contains the full SHA-512 hash, so an attacker cannot search for a different offer with the same value. Thus the path needs no protocol for a short code. The chat must be authentic, but it does not have to be secret.

| # | Specify before the freeze | Proposed content |
| ---: | --- | --- |
| 1 | Commitment text | The exact text form of `[1, code, pairing_id, offer_hash]`, its prefix and its length. The codes 5 and 6 are different from the codes in person. A device rejects a shortened text, its own text and a wrong code |
| 2 | Sequence | The carrier and the order of each step, one text in each direction, and a resend after a lost file. The trial has a second check. Steps 5 to 7 of the registry prove the same keys with signatures, and the model must confirm that they replace this check |
| 3 | Transcript | A separate label, for example `Pact/RemotePairing/1`. Both people then sign that the pairing was remote, and a remote pairing cannot pass as a pairing in person |
| 4 | Signatures | Message types 13, 14 and 12 in the signed object replace the separate trial statement. No new message type is necessary |
| 5 | Permitted requests | The signed relationship policy lists only types 1, 2, 7, 8 and 9. With the remote label, a decoder rejects types 3, 4 and 5 |
| 6 | Existing contacts | A remote pairing MUST NOT replace a contact or change a relationship from an in-person pairing. It can add a phone only to a remote contact, and only if the stored identity state of the contact lists this phone. "This is my new phone" is an easy pretext. A remote contact who lost the phone becomes a new contact with a new wait, and the screen tells the user to end the trust in the old remote contact. For an old contact from an in-person pairing, the screen tells the user to keep it and to speak to the person in a different way. An in-person pairing can upgrade a remote contact with the action "Change the relationship" |
| 7 | Lifetime | The end of an unfinished exchange (24 hours in the trial), one use of each `pairing_id`, and the result of a clock change |
| 8 | Threat analysis | A stolen chat account, a device that an attacker linked to the chat, a forwarded commitment, a mix of the two paths, and the metadata that the file chat can see |
| 9 | Tamarin model | The attacker controls the file chat, and can read but not change the verified chat. Prove the properties of the in-person pairing and the agreement of both people on the path |
| 10 | Vectors | The text, both offers, the transcript and the three messages. Negative cases: each rejection of rows 1, 5 and 6, and a transcript with the label of the other path |

The stored clock state of the wait, the screens, the registration of the file type, the privacy policy and the device tests do not change frozen bytes. They stay conditions of the release.

## Questions for the owner

The owner decided all questions on 26 December 2026. The last column keeps the cost and the alternative that was not selected.

| # | Question | Decision | Cost or alternative |
| ---: | --- | --- | --- |
| 1 | Does version 1 get these types? | Yes, all three. Each type must pass the checks below, and the freeze waits for them | More vectors, screens and translations before the freeze. If the answer to a call check cannot arrive in five minutes, the freeze waits for a faster carrier or a new decision. The recommendation was to keep only the types that pass, and to reserve the other values |
| 2 | Which type comes first? | `call_check`, then `payment_opinion`, then `details_confirmation` | The first type depends on the delivery time, so the measurement comes first. If it fails, continue with `payment_opinion` |
| 3 | What can a remote contact do? | The table in [Remote contacts](#remote-contacts), with one wait of 24 hours. An added request type starts the wait again | A new label, a stored clock state and a repeat of the procedure for each existing remote contact. Not selected: a wait of 72 hours, a different wait for each type, and the current limit |
| 4 | Which status role does an approved opinion have? | `neutral`, without the success haptic | A different result style for one type. The alternative is the usual `Completed` status, which can look like a permission to pay |
| 5 | Does version 1 get the remote procedure? | Yes. The recommendation was to decide after the trial | The freeze waits for the list in [Remote pairing in version 1](#remote-pairing-in-version-1) |
| 6 | How does the remote pairing check the keys? | The full commitment as text in a chat that both people verified before | People cannot read 175 characters aloud, so a call cannot carry the check. Not selected: a short code with CPace, the earlier plan of [§6.3](../ARCHITECTURE.md#63-short-codes). On 26 December 2026 a search found no RFC, only [draft 21](https://datatracker.ietf.org/doc/draft-irtf-cfrg-cpace/) of April 2026. A familiar voice also does not verify a call |
| 7 | Does version 1 get the path with a mutual witness? | No. Version 1 has only the path through a verified chat, and the trial keeps the witness | People without such a chat must meet. The alternative needs a signed witness message, a model with three parties and a change of [decision 8](0049-protocol-freeze.md#decisions), which reserves the message types 5 to 11 |
| 8 | Can the second phone of a remote contact pair remotely? | Yes, with the commitment in a verified chat and without a new wait. The stored identity state must already list the bundle hash of the phone. On 1 January 2027 the owner decided that this state can come from an accepted admission or from the first pairing with this contact. Before that, this row permitted only an admission | A thief, or a person who had the first phone and its passcode for a short time, can add a phone without a meeting ([Limits](#limits)). Not selected: a pairing in person, which was the recommendation, and a wait of 24 hours for the second phone |

## Alternatives not selected

- **A new field in `contact_check`.** Remote contacts and restricted linked phones can send contact checks. They would get the wider meaning without a decision.
- **A question in free text.** The answer would have no fixed meaning, and [text from a remote party](../ARCHITECTURE.md#73-intent-example) must not control the confirmation screen.
- **`action_approval` for an opinion.** That type approves an exact action. An opinion approves nothing.

A saved phone number with a call button is a separate proposal. It needs no protocol change.

## Checks before acceptance

1. Done on 27 December 2026. Add positive and negative vectors for each map: an unknown `channel` or `kind`, a number without `+`, a missing field, a text above its limit, and a deferred `call_check`.
2. Done on 1 January 2027. Test that a policy without a type rejects this type in each direction. The [trial tests of the types](../../crates/pact-trial/src/tests/persistence/request_types.rs) show that each of two met phones refuses to sign and to accept a `details_confirmation` or a `payment_opinion`. No build can exchange a `call_check`: the trial rejects it with each policy, and the [policy tests](../../crates/pact-trust/src/state/tests.rs) cover its value.
3. Test the wait for a remote contact: one second before and after its end, a different time of acceptance on each phone, a restart, a clock change in each direction, an in-person pairing during the wait, a second phone during and after the wait, and a remote pairing that adds a type. Done on 1 January 2027 for the cases that a build can run, in the [wait tests](../../crates/pact-trial/src/tests/persistence/wait.rs). The trial does not group the phones of one person, so these tests show a separate wait for each phone and not rule 7. Open: a remote pairing that adds a type (rule 8). No build has a remote pairing that changes a relationship or adds a device to a contact. The change that adds one also adds the tests of rules 7 and 8. In the trial, a new remote pairing can give the same phone more types only after the removal of the contact on both phones, and a test shows that this starts a new wait.
4. On two phones in a real call, measure the time from the creation of the request to the result, with each carrier. The five minutes start at the creation, before the system prompts. The [device test plan](../DEVICE-TEST-PLAN.md#call-check-delivery-time) has the procedure and the decision rule.
5. Do the [scenarios M1 to M3](../research/2026-12-16-user-test-protocol.md#69-m1-to-m3-what-a-result-proves) of the user test: a relayed call, a request for an opinion and a new remote contact during a call. Check what the participants think that each result proves.
6. In the change that implements a type, update ARCHITECTURE §2.1, §6, §7.1, §9.3, §11.1 and §11.5, ADR-046, the request and trust schemas, the pairing registry, DESIGN, the user guide and the implementation status. Done for `details_confirmation` and `payment_opinion`. §11.1, §11.5 and the pairing registry are about pairing and recovery and need no text for these two types. Open for `call_check`, which no screen offers.
