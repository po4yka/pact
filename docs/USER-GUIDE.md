<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact user guide

Use test data only. Pact checks whether a device that you trust signed an answer to a specific question. It cannot tell who is on a call, whether a person is under pressure, or whether a payment is safe. Pact does not move money.

## Choose the right build

| What you want to do | Where to start |
| --- | --- |
| Try Pact on one phone | In a release build, open **Codes** to compare sample codes or **Examples** to check a sample reply. The payment preview checks a draft locally. These exercises create no trusted contact or signed request. |
| Exchange a test request | Use the main app on two phones with compatible trial builds. On Android, use a debug build. On iPhone, use a debug build with the trial framework. The separate Stage B test app uses a different procedure. |

For an exchange, set a screen lock on both phones. If you turn off the device passcode on iPhone or remove the screen lock on Android, even for a short time, the vault data, saved contacts and signing keys are lost and cannot be recovered. The device must support the signing keys. The local **Vault** and the saved contacts have separate locks. The guide and **Settings** show the build mode. In **Settings**, you can change haptic feedback for this run or open **About Pact**.

Pact has [31 languages](../tools/languages.json) and uses the language of the phone. To select a different language for Pact only, use the language setting of the app in the system settings. Two paired phones can use different languages. Codes, fingerprints, accounts and amounts look the same in each language. Pact does not translate the text that a person enters.

## Try Pact without a contact

1. On a new installation with an empty store, select **See an example**. To replay the five scenes later, open **Settings** → **How Pact works**. You can pause the example or go back one scene.
2. Select **Try sample codes**. Compare the two groups in each row. A tap marks your place only. Select **All rows match** or **The codes are different**. If they differ, choose the row. Check the explanation and try **New codes** for another example.
3. To learn how to read a result, select **Read a sample reply** at the end of the guide or in **Settings**. A signed refusal and a reply that Pact cannot verify have different meanings. Neither gives approval.
4. Select **Finish practice** to return to the place where you started the guided exercise. If you started in **Settings**, switching exercises keeps that return destination. In a trial build, **Open contacts** and **Open requests** take you to the saved directory or inbox. You still need to unlock it.

In local mode, open **Examples** to preview a payment. Select **Draft** on iPhone or **Preview a payment request** on Android. Check the recipient, amount, currency, account and purpose. Editing a field clears the previous preview. Pact cannot send the draft.

## Check the local recipient key

In either build, open **Vault** and select **Key for incoming requests** to check the local recipient key. Use **Check recipient key storage** to check that it matches the vault. **Rotate recipient key** changes that local key. It does not change the key that protects stored data or update a trial contact. For a paired phone, use [Change a receive key](#change-a-receive-key).

## Local journal and diagnostics

In either build, unlock **Vault** and open **Local journal**. Check the format before you prepare the journal. Preparation upgrades a vault in an earlier format to the current format. Older versions of Pact can lose access to this vault. You cannot undo the change in the app. You can leave without making a change.

After preparation, check the record count, the available space and the space kept for open requests. An empty journal is expected on a new installation. The journal can show saved restrictions, trust changes and operations. It does not import trial contacts or enable public exchange. If an update has an uncertain result, reopen the vault and check the saved state before you retry.

To remove closed packet contents early, review the cleanup warning and confirm. This includes recent closed operations. Open requests and replies that can still be delivered stay available. Cleanup preserves the records and decisions. It can free space but cannot reduce the record count. Automatic cleanup runs on journal activity or unlock at least 90 days after the deadline.

To share information about the build, open **Settings** and select **Diagnostics**. Review the report before you open the share menu. It contains versions, build mode, supported vault formats and public profile information. It excludes contacts, keys, messages and the results of device checks.

## Trial setup

For the build steps, see [iOS](../apps/ios/README.md) or [Android](../apps/android/README.md). The rest of this guide describes the trial. Use the same trial version on both phones. Older builds can reject newer saved data. Do not downgrade a phone with trial data.

If you open an invitation without a screen lock, set the lock and open the invitation again. If screen recording is on, stop it first. Pact hides contacts and requests during a recording. Pact does not queue blocked imports for the next session.

## Pair two phones in person

1. Meet the other person. On both phones, open **Contacts**. Select **Unlock contacts and requests**. Authenticate.
2. Select **Pair with a contact**. If you have saved contacts, answer **Who are you pairing with?**:
   - **A new contact**: the person is not in your list.
   - **A contact who has a new phone**: select the contact. At the end, Pact blocks the earlier phone of this contact.
   - **A contact with the same phone**: select the contact. The new link replaces the earlier link. The history stays.
3. Before the first pairing, enter the name that your contacts will see. You cannot change it later.
4. One person selects **Show the first code**. The other person selects **Scan the first code** and permits the camera. Agree on this before you start. Scan only the screen of the phone in front of you, not a photo or a forwarded image. Do not pair over a video call: Pact cannot tell if the code is on a phone near you or in a video call. The codes prove nothing about a person who is not there.
5. The two phones show five codes in turn. After each scan, the phone that scanned shows the next code. Each screen shows the number of the code, for example **Code 3 of 5**.
6. When Pact asks **Add this contact?**, read the name of the other phone and the list of permitted requests. Close the pairing if this is not the name of the person in front of you: that person can show you the code of somebody else. If you replace a contact, the screen names that contact. Continue only if you scanned the codes directly. Select **Confirm the pairing**, and answer each system prompt. The first phone confirms two times: before code 3 (four prompts) and before code 5 (two prompts). The other phone confirms one time, before code 4 (six prompts).
7. The first phone shows the last code. When the other phone shows **Contact added**, select **The other phone has scanned it**. If you close this screen earlier, the code is not lost: open **Pair with a contact** again to show it.

If a code does not fit the step, Pact says so and shows the same step again. If this occurs again with code 2, your answer in step 2 can be wrong: close the pairing and start again with the correct answer. If you cancel a prompt, you can confirm again. If Pact locks or restarts, the step stays: unlock Pact, open **Pair with a contact** again, and continue. **Close pairing** drops an unfinished pairing on this phone. Then drop it on the other phone too, and start again.

After the pairing, Pact returns to the list and marks the entry as **New contact**. The device reports its own name. The saved contact identifies a particular device. Check its identifier when two phones have the same name. [Prepare for loss](#prepare-for-loss) while you still have access to the phone.

## Add a contact remotely

If you cannot meet, open **Contacts** and select **Add a contact remotely**. Exchange the invitation and reply files in a private chat. The files contain public device details. Use **How to choose a chat** for Signal, Telegram secret chats and iMessage.

Use a separate conversation that you verified earlier for both code checks, or ask a mutual contact who paired with both devices in person. Stop if a code differs. Exchange the signed confirmation files and open the other person's file on each phone. The invitation expires after 24 hours. Use the same build on both phones. A remote pairing that you started with an earlier build cannot finish: close it on both phones and start again. See the [steps for both phones and the witness](adr/0046-remote-contacts.md).

A remote contact can exchange contact checks at once. Payment requests, confirmations of a number or an account and requests for a payment opinion open 24 hours after your phone accepts the contact. Each phone counts from its own acceptance, and no button ends the wait. Pact shows the date and time when these requests open. Family requests need a meeting in person. To use all requests at once, finish open requests and [pair the same devices in person](#pair-two-phones-in-person). A remote contact that you added with an earlier build keeps contact checks only. To change this, pair the same devices in person, or remove the contact on both phones and add it again. [Removal](#remove-or-unblock-a-device) deletes the requests and the history of that contact.

## Find a contact and resume work

Unlock saved contacts. Search by device name, fingerprint or local name. Filter the list by the requests that each device can receive. A paused device needs attention before you can use it again. The device shows how you verified it and that it is paused. Select **Trust history and permissions** or **Resume key change** below it to open the reason. On iPhone, a revoked device shows only that it is revoked, with the same row to the trust history.

If Pact locks after a screenshot, a screen recording or five minutes in the background, the lock screen of the directory tells you the reason. Unlock to continue. A change of screen orientation, theme or text size does not lock Pact.

Check the pairing method in the contact list. On iPhone, the trust status and the method are below the card of the contact. An open request shows on the card. Compare the original name and fingerprint before you select a device. Select **Copy** to copy the full fingerprint without spaces. Select the button with two arrows to see the fingerprint in large rows. There you can mark your place, and copy one row or a part of it. You can also compare a full code that your contact sent you: copy the code from the message, then select **Compare a copied code** on Android, or **Paste** next to it on iPhone. Pact shows the rows that are different. A match does not change the status of the contact, because another person can change a code in a message. On iPhone, Pact does not send the copy to your other devices. On Android, the system hides the copy in its preview. The app where you paste it can read it. Select **Open requests** on the correct phone to open its inbox. Open the details to set a local name if two names look similar. Use a short name with single spaces. The local name stays in the local trial journal. It does not change the signed name, permissions or fingerprint. Clear the field to remove the local name. When you block the device, Pact also removes the local name.

### Remove or unblock a device

A blocked device leaves the contact list and moves to **Blocked devices** in **Contacts**. Select **Blocked devices** to open the list. On Android, **Copy** is there too. There is no direct unblock action. If you blocked a device by mistake, select **Remove from this phone** there. Do the same with your phone on the other device. Then [pair again in person](#pair-two-phones-in-person).

To delete a contact that you did not block, open its details and select **Remove from this phone**. Removal deletes the device with its requests, history and local name on this phone. It ends open requests. The other person gets no message. **Recovered data** and exported files can still contain the old records. Each phone keeps up to 64 devices, and blocked devices count until you remove them.

Pact does not remove a device with a signed revocation, because the record keeps that device out. It also keeps a device that is part of a [link between two phones](#link-your-phones), and a device that you blocked before an update replaced your contacts. The other phone follows the same rules. If it cannot remove your phone, you cannot pair again.

Check the list of saved operations after a restart. Open an item to review the request, check an available reply or continue a device procedure. A saved reply does not prove delivery. Use **Send this request** or **Send this answer** only if the other person needs the original packet and Pact still permits the transfer. Pact offers the saved packet for transfer. The original deadline still applies. If the old route can only receive a reply, wait for that reply. Cancelling on your phone does not cancel a review on another phone.

If the result of a decision is unknown, do not sign again. For saved requests, select **Back to requests**, then **Unlock and check history**. Pact shows the matching entry when it can identify one incoming request. If it cannot, it shows a warning and the available history. Check the device, request and time. If you cannot find the result, do not assume that Pact saved or sent the answer.

## Send a question and check the answer

1. Open **Contacts**, unlock the saved contacts and select **Open requests** on the card of the other phone. Each contact can have one open request. Select the contact again after a lock to resume.
2. Select **Send a contact check**. It asks the other phone to confirm that it is still the phone that you paired with. It does not identify the person who holds the phone. Check the recipient, complete the system prompts and send the message. Signing and delivery are separate steps.
3. On the other phone, open **Requests** and [import the message](#transfer-a-request-or-reply). Open the incoming request. Check the sender, how you met, the deadline and all terms. Decline an unexpected request.
4. If you approve, check the terms again and confirm. For a payment request, scroll through all the terms. Check the payee and account even when the amount looks correct. If you decline, the phone goes directly to authorization. The phone can ask for authorization twice. Both approval and refusal require signatures. Send the signed answer back.
5. On the first phone, the open request shows the time that is left. After the deadline, you cannot send the request again. Open the same contact and import the reply. Read **Result**. Check the device, decision, freshness and key data. A signed refusal is a decision. An invalid or expired reply gives no approval. If the details differ or a warning remains, stop and call the person on a known number.

The usual deadline is five minutes. For a contact check, you can select **Send a 24-hour contact check**. For a payment request, a confirmation of a number or an account and a request for an opinion, select **Allow 24 hours to reply** before signing. A delayed result depends on the phone clock. Check the delay before you rely on it. A reply cannot extend the deadline.

### Other questions

| Question | iPhone | Android | What to check |
| --- | --- | --- | --- |
| Did you ask for this payment? | **Payment request** | **Payment request** | Amount, currency, payee, account and purpose. You can type or paste the account with spaces. Pact removes them before you sign. A reply confirms or denies the claim. |
| May I pick up a child or hand over keys? | **Ask for approval** | **Ask for approval** | The requester will do the action. Check the person, place and time. Pact shows the time of your phone and UTC. |
| Is this your number or account? | **Ask to confirm a number or account** | **Ask to confirm a number or account** | The number or the account, character by character. An approval changes no contact and saves no number. |
| Do you object to this transfer? | **Ask for a payment opinion** | **Ask for a payment opinion** | The terms of the transfer and who asks for the money. Ask a person who is not the one asking. |
| May I add or revoke a device? | **Ask for approval** | **Ask for approval** | Compare the full device and key bundle fingerprints with the owner through an independent channel. A reply records consent only. Use a separate procedure to link or revoke a phone. |

Family and device proposals always have a five-minute window. A future date in a proposal does not extend that window.

The answer to a request for a payment opinion is an opinion. It gives no permission to pay, and it does not show that the request for money is real. If the other device advises against the transfer, stop and contact the person in a way you already know. A contact that you paired in person with an earlier build cannot receive these two new requests until you pair again.

### Transfer a request or reply

- **QR.** Show the QR codes on the send screen. On the other phone, select **Open requests** on the card of the sender in **Contacts**. Scan the request or, if you have a pending request, scan the reply. Keep the screens in view until all parts arrive. If you start a different message, close the scanner first. You must still review a request and sign your decision.
- **Text.** Check the device name and fingerprint. Select **Send as text** on iPhone or **Share text** on Android and choose a messenger. This step does not confirm delivery. The message starts with a short note in the language of your app. The note tells the reader how to open the message. On the receiving phone, copy the whole message. In Pact, open **Requests** and unlock the saved contacts. On iPhone, select **Receive a request or an answer** and use the paste button. On Android, select **Paste from a message**. On Android, you can also share the message to Pact and select **Open shared data**.
- **File.** Share or save a `.pact` file. Open it in Pact on the receiving phone. A file of the same type can contain a public signed revocation. If Pact asks to apply a revocation when you expect a request, discard the file. After you confirm a revocation, Pact looks for a matching device card in the saved contacts. The signed event determines which device to block, regardless of the current selection.
- **Bluetooth.** Select send on one phone and receive on the other. Show the Bluetooth code on Android and scan it on iPhone. With two phones on the same platform, either phone can show it. Keep the code private and both apps open. If the transfer stops, start again with a new code.

You can also share the text of a message from a messenger: select Pact in the share menu. On iPhone, then open Pact yourself. Pact finds the saved contact for a pasted message, a shared message or an opened file and shows the name and the fingerprint. This step does not verify the sender. Check the contact, then select **Check message**. If you paste a message while its contact is open, Pact checks the message at once. If no contact matches, ask the sender for a new message.

A messenger can see who exchanged a message and when. Keep signed answers private. A recipient can share them with others. Cancelling a request stops acceptance on your phone. It cannot recall a copy you sent. If you close a request that you received without an answer, the other person gets no reply. You cannot open that request again. History keeps a record.

To check the revocation code of a contact who lost a phone, open **Contacts** and select **Check a revocation code**. This row is there when Pact has a saved device. Paste the code or, in a trial build, select **Open a .pact file**. For a printed emergency copy, select **Scan emergency copy** in a trial build, save the `.pact` file, then open it on the same screen. Before you apply a signed revocation, compare the device name and full identifier on the confirmation screen with the device you want to block. Cancel if they differ. Pact checks the signed data and the saved contact again when you confirm. A preview alone does not change trust. You can copy the identifier on the confirmation screen. If you used **Check a revocation code**, the screen shows **Revoked** after Pact blocks the device. This changes only this phone, thus check the code on your other phones too.

### Identify a trial file

Check the intended action and the other device before opening a file. The filename cannot prove who sent it.

| Extension | What to expect | Where to use it |
| --- | --- | --- |
| `.pact` | A request, reply or public signed revocation | [Transfer a request or reply](#transfer-a-request-or-reply). Check the action before you confirm a revocation. |
| `.pactinvite` | A step in a remote exchange | [Add a contact remotely](#add-a-contact-remotely) |
| `.pactdevice` | A device, trust or circle update | [Manage more than one phone](#manage-more-than-one-phone). Select the matching operation. |
| `.pactarchive` | An encrypted archive | [Replace a lost phone](#replace-a-lost-phone). Keep the recovery key separate. |
| `.pdf` | A printable emergency copy | [Check the emergency codes](#keep-and-check-a-paper-copy). Anyone with a copy can distribute the revocation. |

### Notifications and history

The trial shortcut opens **Requests**. Unlock the saved contacts and choose a contact in **Contacts** before you prepare a request. The shortcut cannot select a recipient or sign.

The count of incoming requests that need a decision is off by default. On iPhone, in the unlocked directory, open **Manage devices and recovery** → **Notifications** and select **Show requests awaiting review on the app icon**. On Android, allow notifications, then select **Enable the count for this session**. The launcher can show a number or a dot on a new alert. The count can be visible outside Pact until lock. Do not use it to establish delivery.

On iPhone, open the saved directory in **Requests**. Select **Manage devices and recovery** → **Notifications**, then **Allow request notifications**. On Android, unlock the saved contacts in **Requests** and select **Enable request notifications** at the bottom. A local alert can appear after Pact checks and saves a new request. Tap the alert to open Pact and unlock as usual. No alert can approve a request.

An [optional iCloud build](../apps/ios/README.md#optional-icloud-trial) also supports alerts between two iPhones. Read the disclosure before you enable either direction. An alert can arrive before the request or fail to arrive. Send the actual message separately. Android has no remote push.

In the directory, select the clock at the top (**History** on iPhone, **Request history** on Android) to check completed decisions. Pact keeps the full terms for up to 90 days. You can clear the completed entries on this phone. This does not clear copies on another phone or in an exported archive.

## Prepare for loss

In **Settings**, select **If you lose your phone**. In the trial, select **Open Contacts** and unlock the directory. **Contacts** also has the **If you lose your phone** row, and **Manage devices and recovery** contains the archive.

After pairing, keep three items in separate safe places away from your phone. Use **Contacts**.

| Item | How to make it | Why to keep it separate |
| --- | --- | --- |
| Signed revocation for this phone | Select **Prepare a revocation code**. On iPhone, then select **Create a revocation for this device**. Sign and save the `.pact` file. | Anyone with this file can cause contacts to revoke this phone. The archive does not contain the file. |
| Encrypted archive | Open **Manage devices and recovery** and select **Create encrypted archive**. Save the `.pactarchive` file. Pact shows the recovery key only after it saves the file. If you cancel the save, or if the save fails, create a new archive. | It contains historical data. It cannot restore signing keys, pending requests or permissions. |
| Recovery key | Write down all 64 characters before you select **I stored the key**. The key has four numbered rows. Do not enter the row numbers when you restore. You enter the key in the same four rows, or you paste the full key into one row. Pact shows the row and the position of a character that is not valid. You can use another app to store the key. If Pact locks before you store it, create a new archive. | Anyone with both the key and the archive can read the data. |

### Keep and check a paper copy

1. Select **Prepare a revocation code** and create the signed revocation for this phone. Select **Save printable emergency copy**. The same screen shows the device identifier of the phone under **This phone**. Keep a copy of it away from the phone as the trusted record for step 3. Anyone with the pages can distribute the revocation.
2. Use a trusted printer. Keep all pages together. Remove temporary files and store the paper separately from the archive and its key.
3. Open **Contacts** on another trial phone. Unlock the directory. Select **Manage devices and recovery**, then **Scan emergency copy**. Paper that an earlier iPhone version printed names **Lost device** instead of this screen. No pairing is needed. Scan all codes from one set. Compare the verified device identifier with a trusted record. For a test, stop here.
4. After loss, share the recovered revocation or save it as a `.pact` file, only if the identifier matches. Each recipient must check and apply the event. The paper cannot restore data or authorize a replacement.

### Replace a lost phone

1. Tell your contacts about the loss through a known channel. If you cannot supply the signed revocation, ask them to block the old phone locally. In **Contacts**, check the name and identifier of the lost phone. Open **Contact details and history** and select **Block this device**. Confirm only for that phone.
2. On a fresh installation, open the saved contacts **before you pair**. Open **Manage devices and recovery**. Select **Restore archive**. On iPhone, select **Open encrypted archive**. Select the file, enter the key and confirm. If the restore fails, the key stays on the screen, so that you can correct it. On iPhone Duo, keep the same display open while you enter the key. Changing displays can clear the field. Pact creates a new identity. An iPhone then shows the recovered data. On Android, reopen **Contacts** and authenticate. Later, open **Manage devices and recovery** and select **Recovered data** to see the historical records and the replacement steps.
3. If the archive contains the old device card, compare the old and new device identifiers under **Replace a lost phone**. Select **Check the old revocation file** and open the separate `.pact` file. Share the verified file with the old phone's contacts. Each contact must receive, verify and apply it. An archive without a device card, or from a build before 2 January 2027, cannot guide this check.
4. Pair again in person. If you have no usable archive, you can still pair the new phone in person. The list of contacts to pair again cannot tell you who blocked the old phone.

## Manage more than one phone

### Link your phones

Pair the two phones you own in person. In **Contacts**, open **Manage devices and recovery** → **Link my devices**. On Android, select the other phone before you open the menu. On iPhone, select it on the **Link my devices** screen.

1. On the new phone, select **New phone · Create proof**. Authorize the proof and send the `.pactdevice` file to your primary phone.
2. On the primary phone, select **Primary phone · Open proof**. Check the new phone's fingerprint, sign the link and return the signed file.
3. On the new phone, select **Open a signed link** and verify it. Each phone keeps its own keys and permissions.

### Manage the linked phone

1. Open **Manage devices and recovery** → **Trust history and permissions**. Check both device identifiers. The primary phone can restrict the secondary to contact checks, allow requests on existing pairings again or permanently revoke the secondary. A change can end open requests. Sign only the intended change.
2. Send the signed file to each contact that knows both phones. For a change of permissions, also send it to the secondary. Ask the primary phone to send a missing change again from history. Either linked phone can send the original link again. Other contacts can read the history but cannot export it. The file reveals an association between devices.
3. Each recipient must first accept the signed link, version 2. For later versions, select **Open a trust update** on iPhone or **Check a trust update** on Android. Check both phones and the change before you confirm. If a version is missing, ask for the indicated version. Check later saved changes too. They can take effect when the gap closes.
4. For a conflict or possible rollback, stop and verify the history with the owner through an independent channel. A consistent local history cannot prove that the owner has sent every change. A local block affects only this installation. If you blocked a lost secondary on the primary, you can still sign the permanent revocation from history.

### Introduce one contact to the linked phone

The primary phone must have paired with the contact in person. On the primary phone select the linked phone. On the other two phones select the primary phone. On Android, make this selection before you open **Manage devices and recovery**. Then select **Introduce a linked phone**. On iPhone, make the selection on the **Introduce a linked phone** screen. Check the recipient and fingerprint for each file. Complete the exchange within five minutes.

1. On the primary phone, choose one contact and send the request for consent. The contact returns consent to share their name, device identifier and public keys with the linked phone.
2. Send the contact's card to the linked phone. Return its offer to the primary phone, then forward the offer to the contact.
3. The contact and linked phone exchange the last three files directly. The contact sends a challenge, the linked phone returns a proof and the contact sends the final file to the linked phone.

**Resume introduction** retrieves the saved step, even if another phone is selected. Check the destination again. If the last file was lost, send it again before expiry. After expiry, start again on the primary phone with fresh consent. An introduced contact has no in-person comparison with the linked phone and cannot introduce another phone through that relationship.

### Share a revocation

In **Contacts**, open **Manage devices and recovery** → **Trust circle**. Add only contacts who know one another. Both sides must include the other participant and the phone in question. Select **Exchange updates with the selected phone**, then choose the other member whose status you want to check. Ask for a revocation or forward a signed revocation that you have. Share the file only with the intended recipient. This reveals an association between phones.

The recipient opens the update from the selected sender, checks the affected phone and decides whether to apply the revocation. A local block cannot serve as a signed revocation. A missing event gives no assurance that the phone is still trusted. Removing a member cannot recall files.

### Change a receive key

Finish outstanding requests first. Open **Manage devices and recovery** → **Change receive key**, then select the contact. Check the fingerprint. Create and send an offer. The contact opens it and returns a challenge. Open the challenge and send the proof back. The contact opens the proof to finish.

When the other phone accepts the offer, it cancels open requests for that contact and stops sending saved replies. It cannot recall a reply that has already left the phone. If requests pause, reopen the key change for that contact. Send the saved file again or reopen the same offer if Pact asks for it. Check that the contact got the proof before you start another change. You can still send requests to other contacts.

### Change the receive key for all contacts

Finish outstanding requests and incoming key changes before a planned change. Open **Manage devices and recovery** → **Change receive key**. Choose the change for all contacts. For an emergency, select **Stop previous keys now** on iPhone or **Emergency key change** on Android. Emergency closure ends open exchanges without a grace period.

Complete the offer, challenge and proof separately with each waiting contact. If you are waiting for a reply after a planned change, you can still scan or open it before the cutoff and the original deadline. You can also cancel the request. You cannot send its old file again. Deliver the proof even after a phone leaves the waiting list. Use the same steps for new contacts after a device-wide change. Complete the change on one phone before changing the other. If both phones discard the old route before the exchange, they can lose the channel.

## If something goes wrong

| What you see | What to do |
| --- | --- |
| The directory locked | Unlock it and select the contact again. A 24-hour deadline does not keep Pact unlocked. |
| **Result unknown** | Do not sign again. Unlock the saved requests and check the history. If the outcome is still unknown, stop. |
| A file is rejected | Check the recipient, file type and step. Open `.pactdevice` files in the matching device or circle screen. Ask for the original file again. |
| The request expired, or the request or answer is no longer available | Start a fresh request, or ask the other person for one. Check all details again. |
| On iPhone, Pact cannot find the earlier vault data | iOS can keep the keys after you delete Pact. The earlier vault cannot be recovered. Select **Delete old keys**, confirm it, and create a new vault. |
| The phone cannot sign | Check the device lock and authorization settings. If the required hardware is unavailable, stop the trial on this phone. |
