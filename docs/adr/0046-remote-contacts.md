<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-046: Remote contact checks and a mutual witness

- Status: Candidate for debug and trial builds only. Use test data. This procedure does not change the [release requirements](../ARCHITECTURE.md#6-device-pairing). It does not implement a short code protocol.
- Date: 2026-12-19
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Add a contact

Open **Contacts**, unlock the saved contacts and select **Add a contact remotely**. Use an in-person pairing when you can meet. Never scan a forwarded image as an in-person code.

Before you send a file, agree on a private conversation for files. Select a different, previously verified service for both checks, or choose **Ask a mutual contact**. Select **Use these channels**. Both people must agree on the same procedure. The selection is a local reminder. Pact cannot authenticate the chat or see delivery. **Another private channel** is for a different file service. Do not use it to select the verification chat again.

1. **Invitation and reply.** Anna selects **Create invitation**, chooses the channels and selects **Send invitation**. Boris opens the attachment with Pact and selects **Review received file**. If Pact is missing from the menu, save the attachment, unlock Contacts and select **Open a .pactinvite file**. Boris selects the same channels and **Send reply**. Anna selects **Open reply**. After Anna tells Boris that she opened the reply, he selects **They opened my reply**. A device name comes from its owner. Neither device has a trusted route yet.
2. **Verification.** Follow the first check below or use a mutual witness. Before this check you can select **Change channels or method**. If you cannot verify the other person, pause or meet in person.
3. **Introduction.** Return to the original file chat. Each person selects **Send introduction file**, then **Open their introduction**.
4. **Signature.** Follow the second check in the same independent chat. With a witness, review the witness instead. Check the device and fingerprint. Sign only if you intend to allow contact checks.
5. **Confirmation.** Select **Send signed confirmation** in the original file chat and **Open their confirmation** in Pact. Each person must do both. A saved contact on your phone does not prove that the other person saved yours. If necessary, use **Send confirmation again** before the deadline. **Close exchange** removes the local copy for repeat delivery after confirmation. It keeps the contact.

### Pause, recover or stop

- Select **Continue later**. The encrypted journal keeps one exchange for up to 24 hours. Unlock Contacts and select **Continue exchange** to resume. Closing a share menu does not advance the exchange.
- Send only to the intended person. Never put the invitation in a group or a public link. The file names identify the purpose (for example, `Pact-Invite`, `Pact-Reply` and `Pact-Confirmation`). A name does not prove origin. If you receive the wrong file, ask for the original attachment. Use **Did they miss the previous step?** to send the previous file or code again in its own chat.
- Cancellation is local. It cannot recall files held by another app. After expiry, create a new invitation. A rejected operation can lock the journal. Unlock it again and check the saved step. If verification fails, stop and contact the person independently. Never accept an unexpected invitation to replace a contact during a payment request.
- To upgrade later, [pair in person](0038-candidate-decisions-and-trial-path.md#pairing-sequence) with the same devices, and select **A new contact**. Pact closes an open request, retires the old route and preserves the history. A different card cannot replace the old one by this procedure.

### Two checks over a separate channel

Use a different private chat that both people checked before the invitation. Open the old conversation yourself. Do not use an account link from the invitation chat. For example, exchange files in a Telegram secret chat and compare the codes in an independently verified Signal chat.

At each check, both people select **Send my code 1** or **Send my code 2**. Send the exact text from your own Pact. Paste the entire message from the other person, including `pact-check1:` or `pact-check2:`. Confirm the source of this specific code. Editing the text clears this confirmation. Use the same chat for check 2. The two directions have different codes. Pact compares all bytes. Never send a code back as an answer. The app cannot authenticate the chat or detect a false statement about its source.

- **Signal**. Open the private chat, tap the name and select **View Safety Number**. Use the conversation for checks only if you previously verified that number with the intended person. Stop after a change. Never paste the Signal safety number into Pact. Use **+** to attach a file for delivery. [Signal safety numbers](https://support.signal.org/hc/en-us/articles/360007060632-What-is-a-safety-number-and-why-do-I-see-that-it-changed) and [attachments](https://support.signal.org/hc/en-us/articles/360007060212-Send-a-message).
- **Telegram**. Open the profile, select **…**, then **Start Secret Chat** for file delivery. Save the file and attach it inside that conversation. Selecting Telegram in a share menu does not select the secret chat. For verification use an existing secret chat on its original device only after an independent check of the encryption key visualization. A new secret chat and a cloud chat cannot establish that earlier check. [Telegram secret chats](https://telegram.org/faq#secret-chats).
- **iMessage**. On Apple devices, open Messages, tap the name and select **Verify Contact**. For the checks use a previously verified conversation with Contact Key Verification. Both people must have enabled this feature. Stop on a key warning or a switch to SMS, MMS or RCS. On Android, select **I have a separate Apple device** to see this choice. They do not add an iMessage client. [Apple instructions](https://support.apple.com/en-ie/118246).

### A mutual witness

Anna and Boris can instead choose a person who paired with both devices in person. Each must have an active in-person pin for the witness. Pact excludes devices with suspended access or permission for contact checks only.

1. At check 1, either person selects **Ask a mutual contact** and sends the request file to the witness.
2. The witness opens **Introduce two people** and selects the request file. Pact resolves both fingerprints from local active pins. The witness must check both names and fingerprints and obtain consent from both people before signing.
3. The witness sends the same signed file to Anna and Boris. Each selects that witness and opens the signed file. A forwarded file alone cannot select a witness.
4. Exchange the encrypted introductions. In this path the witness signature binds the cards. The two endpoint signatures cover the second transcript. Each user must review the witness and device before signing.

A dishonest or compromised witness can misidentify a person. If the local device receives a revocation of the selected witness before completion, it cancels the exchange. The user can create a new invitation immediately. A later revocation does not retroactively revoke a separate contact. Review affected contacts and revoke them locally if necessary.

## Boundaries and format

- The file extension is `.pactinvite`. The MIME type is `application/vnd.pact.invite`. The maximum length is 32 KiB. The parser requires one canonical CBOR array with six fields. They are the domain `Pact/Trial/Invite/1`, kind, 32-byte id, UTC expiry in milliseconds, parent bytes and content. Reject trailing bytes. The shared file does not contain a private key, archive key or contact list.
- Kind 1 carries an offer with a random id and an empty parent. Kind 2 carries a fresh id and the digest of the offer. Both carry a public device card. The card includes a stable identifier, public keys and device name. A carrier or recipient can retain the card and correlate exchanges. The files do not conceal traffic metadata.
- The context is the SHA-512 digest of the ordered array of `Pact/Trial/Remote/ContactCheck/1`, the offer bytes and the answer bytes. Kinds 3 and 4 use the offer id, expiry and context. Kind 3 carries the trial encrypted introduction. Each check covers the context, sender role and the corresponding full pairing digest. The second digest includes the decrypted enrollments. The code uses `Pact/Trial/Compare/1`. The receipt uses `Pact/Trial/RemoteConfirm/1`. Kind 4 carries composite approval and management signatures. Verify both against the exact peer card and the expected role. No code can replace a receipt.
- Kind 5 carries both ordered card digests and the context. Kind 6 identifies the witness card and contains a composite management signature over the complete kind 5 request. Check the selected pin again before completion. A remote contact cannot endorse another contact or link a device.
- The local journal preserves the outgoing bytes, comparison state and deadline. The pending record still accepts the original 11 fields. A local plan adds the delivery service, verification choice and reply acknowledgment as three trailing fields. These hints are absent from the shared files and do not grant trust. Older clients cannot read the extended pending record. When Pact lists recovery actions, it saves the time of the check for an unfinished invitation. If the invitation has expired or the clock went back, Pact removes the unfinished exchange. This change added layout version 4 of the journal. Later changes added [versions 5 to 7](0052-trust-and-offline-recovery.md#storage-and-tests). Version 4 wraps each pin with its remote verification or the previous relationship and its verification. It keeps the device continuity fields from version 3 and appends the pending exchange. A consumed offer id cannot start another exchange. A clock before the last saved reading or an expired deadline ends the attempt. This trial depends on the local wall clock. No server distributes revocations or proves time. The numbers in this file are layout versions: a current journal stores each number plus 16 ([upgrade](0043-trial-data-recovery.md#upgrade-from-production-labels)).
- Rust limits both directions to contact checks. Payment claims, family proposals and device changes need an in-person route. The contact list shows the verification method and the local time of acceptance. Results and local history show the original method, even after an in-person upgrade. An exported archive omits the method and witness. The contact-link fact cannot claim an in-person comparison for a remote route. Archives carry no active remote trust.

## Acceptance

Run both directions on iOS and Android, including a mixed pair. Test an app restart between each step, cancellation of the share sheet, a lost final file, a duplicate receipt, a wrong witness, a clock change and an in-person upgrade. Test each chat with and without a registered file handler. Check VoiceOver, TalkBack, large text, the keyboard, Russian and English. Check the reading order, the selected channel, the heading at each step and recovery after an invalid paste. Try a reflected code, a previous code, a long replacement, an incorrect attachment and a missing witness. Verify that closing the exchange requires confirmation and that the saved contact remains. Do not record real names, fingerprints or codes in test reports. A simulator or a local test cannot certify delivery by a particular messenger. Production use requires protocol review, verification of the key confirmation model and hardware acceptance.
