<!-- SPDX-License-Identifier: MPL-2.0 -->

# 46. Remote contact checks and a mutual witness

Status: candidate for debug and trial builds only. Use test data. This procedure does not change the [release requirements](../ARCHITECTURE.md#6-device-pairing). It does not implement a short code protocol.

## Add a contact

Open **Contacts**, unlock the saved contacts and select **Add a contact remotely**. Use an in-person pairing when you can meet. Never scan a forwarded image as an in-person code.

1. Anna selects **Create invitation**. She sends the file to Boris in a private chat. Boris opens the file with Pact or selects **Open a .pactinvite file**. If an app does not offer Pact, save the file first. Do not put it in a group or a public link.
2. Boris shares his reply file with Anna in the same chat. Anna opens it in Pact. Both phones now show the other device and a fingerprint. The names come from the devices. Neither device has a trusted route yet.
3. Choose **one** of the verification procedures below. With no independent chat or mutual witness, select **Continue later**. The encrypted journal keeps one exchange for up to 24 hours. Unlock it again to resume. Cancellation is local. It cannot recall a file that another app holds.
4. Exchange the next two files in the original chat. Each phone must open the file from the other phone. Follow the second check below.
5. Check the device and the method. Confirm only if you intend to allow contact checks. Authorize both pairs of signing keys. Send the signed file to the other person. Each person must open the other signed file. Keep your file available until the other person has it. **Finish sharing** removes the local copy for redelivery. A saved contact on your phone does not prove that the other person saved yours.
6. Select the saved contact and send a contact check. To change to in-person trust later, close open requests on both phones. Pair in person with the same devices. Compare both codes. Pact retires the old route and preserves the history. A different card cannot replace the old one by this procedure.

If a file or a code fails, check the step and the intended device. An error can lock the journal. Unlock it again. If codes differ, stop and reach the person independently. Never accept an unexpected invitation to replace a contact during a payment request.

### Two checks over a separate channel

Use a different private chat that both people checked before the invitation. Open the old conversation yourself. Do not use an account link from the invitation chat. For example, exchange files in a Telegram secret chat and compare the codes in an independently verified Signal chat.

At each check, both people select **Send my code separately**. Send the exact text from your own Pact. Paste the code from the other person. Select the chat you used for check 1. Use the same chat for check 2. The two directions have different codes. Pact compares all bytes. Never send a code back as an answer. The app cannot authenticate the chat or detect a false statement about its source.

- **Signal**. Open the private chat, tap the name and select **View Safety Number**. Use the conversation for checks only if you previously verified that number with the intended person. Stop after a change. Use **+** to attach a file for delivery. [Signal safety numbers](https://support.signal.org/hc/en-us/articles/360007060632-What-is-a-safety-number-and-why-do-I-see-that-it-changed) and [attachments](https://support.signal.org/hc/en-us/articles/360007060212-Send-a-message).
- **Telegram**. Open the profile, select **…**, then **Start Secret Chat** for file delivery. Attach the file inside that conversation. For verification use an existing secret chat on its original device only after an independent check of the encryption key visualization. A new secret chat and a cloud chat cannot establish that earlier check. [Telegram secret chats](https://telegram.org/faq#secret-chats).
- **iMessage**. On Apple devices, open Messages, tap the name and select **Verify Contact**. For the checks use a previously verified conversation with Contact Key Verification. Stop on a key warning. The Android instructions explain the steps for the Apple device. They do not add an iMessage client. [Apple instructions](https://support.apple.com/en-ie/118246).

### A mutual witness

Anna and Boris can instead choose a person who paired with both devices in person. Each must have an active in-person pin for the witness.

1. At check 1, either person selects **Ask a mutual contact** and sends the request file to the witness.
2. The witness opens **Introduce two people** and selects the request file. Pact resolves both fingerprints from local active pins. The witness must check both names and fingerprints and obtain consent from both people before signing.
3. The witness sends the same signed file to Anna and Boris. Each selects that witness and opens the signed file. A forwarded file alone cannot select a witness.
4. Exchange the encrypted introductions. In this path the witness signature binds the cards. The two endpoint signatures cover the second transcript. Each user must review the witness and device before signing.

A dishonest or compromised witness can misidentify a person. If the local device receives a revocation of the selected witness before completion, it cancels the exchange. The user can create a new invitation immediately. A later revocation does not retroactively revoke a separate contact. Review affected contacts and revoke them locally if necessary.

## Boundaries and format

- The file extension is `.pactinvite`. The MIME type is `application/vnd.pact.invite`. The maximum length is 32 KiB. The parser requires one canonical CBOR array with six fields. They are the domain `Pact/Invite/1`, kind, 32-byte id, UTC expiry in milliseconds, parent bytes and content. Reject trailing bytes. The shared file does not contain a private key, archive key or contact list.
- Kind 1 carries an offer with a random id and an empty parent. Kind 2 carries a fresh id and the digest of the offer. Both carry a public device card. The card includes a stable identifier, public keys and device name. A carrier or recipient can retain the card and correlate exchanges. The files do not conceal traffic metadata.
- The context is the SHA-512 digest of the ordered array of `Pact/Remote/ContactCheck/1`, the offer bytes and the answer bytes. Kinds 3 and 4 use the offer id, expiry and context. Kind 3 carries the trial encrypted introduction. Each check covers the context, sender role and the corresponding full pairing digest. The second digest includes the decrypted enrollments. The code uses `Pact/Compare/1`. The receipt uses `Pact/RemoteConfirm/1`. Kind 4 carries composite approval and management signatures. Verify both against the exact peer card and the expected role. No code can replace a receipt.
- Kind 5 carries both ordered card digests and the context. Kind 6 identifies the witness card and contains a composite management signature over the complete kind 5 request. Check the selected pin again before completion. A remote contact cannot endorse another contact or link a device.
- The local journal preserves the outgoing bytes, comparison state and deadline. When Pact lists recovery actions, it saves the time of the check for an unfinished invitation. If the invitation has expired or the clock went back, Pact removes the unfinished exchange. The journal reads versions 1 to 3. Version 4 wraps each pin with its remote verification or the previous relationship and its verification. It keeps the device continuity fields from version 3 and appends the pending exchange. A consumed offer id cannot start another exchange. A clock before the last saved reading or an expired deadline ends the attempt. This trial depends on the local wall clock. No server distributes revocations or proves time.
- Rust limits both directions to contact checks. Payment claims, family proposals and device changes need an in-person route. The contact list shows the verification method and the local time of acceptance. Results and local history show the original method, even after an in-person upgrade. An exported archive omits the method and witness. The contact-link fact cannot claim an in-person comparison for a remote route. Archives carry no active remote trust.

## Acceptance

Run both directions on iOS and Android, including a mixed pair. Test an app restart between each step, cancellation of the share sheet, a lost final file, a duplicate receipt, a wrong witness, a clock change and an in-person upgrade. Test each chat with and without a registered file handler. Check VoiceOver, TalkBack, large text and Russian. A simulator or a local test cannot certify delivery by a particular messenger. Production use requires protocol review, verification of the key confirmation model and hardware acceptance.
