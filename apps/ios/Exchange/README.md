<!-- SPDX-License-Identifier: MPL-2.0 -->

# Stage B exchange on iOS

Use `Pact Test` for a contact check with two devices, a [quorum test](#quorum-test) with four devices, or a [second-device admission](#second-device-admission) with three devices. Meet in person. This separate Debug project uses the candidate protocol and a temporary pairing. It uses vault v2 in its own protected sandbox and Keychain group. A new session replaces the old test key and routes. The Pact release target does not link this code.

For the main app, use the [framework selection](../README.md#select-a-build) and [trial setup](../../../docs/USER-GUIDE.md#trial-setup). Record these runs separately from [Stage B device checks](../../../docs/DEVICE-TEST-PLAN.md#stage-b).

## Build

Use the pinned Rust toolchain, both ARM64 iOS targets and Xcode 27.2. Run these commands from the repository root. Set `SIM` to the identifier of an existing iOS 26.0 or later simulator.

```bash
build-gate -- apps/ios/Exchange/build.sh
build-gate -- xcodebuild -project apps/ios/Exchange/Exchange.xcodeproj -scheme Stage \
    -jobs 2 -destination "id=$SIM" -parallel-testing-enabled NO test
```

The script builds the separate [exchange crate](../../../tools/compatibility/approval-exchange/). It generates the Swift bindings and the matching static library in `Bridge/build`. Run it again after each Rust change. The simulator app refuses to sign. The test target alone uses temporary software keys to check approval, decline and replay through UniFFI. Tests also exchange management signatures, change recipient keys, deliver an earlier offline reply, and check session cancellation and file handling. They use a test clock to keep the previous key available. The quorum test runs four independent sessions for each combination of scope and circle.

For a positive test, open `Exchange.xcodeproj` and run the `Stage` scheme on a development iPhone. The iPhone needs a passcode and Secure Enclave support for both P-256 and ML-DSA-87. Each key use requires user presence. For contact checks and quorum tests, only the current session keeps the encrypted key handles in memory. When the app enters the background or loses access to protected data, it retires the pairing and cancels active prompts. Do not switch apps to copy a packet.

## Exchange

Connect the devices to a trusted development host by USB. The host can keep copies of packets. Use test data only. Set `PHONE` to the iPhone identifier. Use a private host directory for `PACKET`. Do not use the clipboard or an online file service.

Use these commands in Bash to read `out` from one iPhone or write `in` on the other. Select the correct phone and packet for each command.

```bash
container=(--domain-type appDataContainer --domain-identifier dev.po4yka.pact.exchange)
xcrun devicectl device copy from --device "$PHONE" "${container[@]}" \
    --source Library/Caches/Exchange/out --destination "$PACKET"
xcrun devicectl device copy to --device "$PHONE" "${container[@]}" \
    --source "$PACKET" --destination Library/Caches/Exchange/in
```

## Contact check

The upper half of the seal marks the first comparison. The lower half marks the second. Only a full manual comparison can establish a match. The result shows the decision, the signature checks, the time check and the presence or absence of trusted display evidence separately.

1. Select **Contact check** and start pairing on each device. Exchange the offers. Read the other device's offer.
2. Compare the full codes on both screens in person. End the test if any character differs. Confirm the match on each screen.
3. Exchange introductions. Read the other device's introduction. Compare the second codes in full and confirm the match on each screen.
4. Ask for a contact check on one device. Transfer its request. On the other device, read the request and check the device identifier and deadline. Decline the check or confirm it on the second screen. Authorize both signing operations.
5. Transfer the reply. On the device that asked, verify the reply before the deadline. Read the result and the evidence that Rust verified. End the test on both devices and remove the test packets from the host.

An iPhone cannot issue Android Protected Confirmation evidence. Face ID or a passcode authorizes local key use. It does not attest to what the user saw.

## Update a recipient key

After step 3, either tester can replace the local X-Wing recipient key. For the offline delivery test below, the device that asked replaces its key after step 4. Keep both apps open. The update uses a separate pair of management signing keys. Authorize the prompts on each device.

Each update step removes the previous `out`. Copy the required packets before you continue.

1. On the device that owns the key, select **Rotate and sign key offer**. Read the warning, then select **Rotate and sign key offer** again to confirm. Copy its `out` to the contact's `in`.
2. On the contact device, expand **Contact key update** during a review. Select **Check key offer and sign challenge**. Copy the challenge from its `out` to the owner's `in`.
3. On the owner's device, select **Check challenge and sign proof**. Copy the proof from its `out` to the contact's `in`. Select **I copied the proof**.
4. On the contact device, select **Verify proof and update contact key**. Check this device in person to see that it accepted the proof. The owner cannot confirm delivery from a local export.

If you started after pairing, continue with step 4 of the contact check to test the new key. If the contact reads a valid proposal during review, the request closes without a reply. End the test on both devices and start a fresh pairing. Do the same if either device cannot tell whether the key changed.

### Deliver a reply that was already exported

At the end of step 4 of the contact check, copy the responder's `out` to a private file on the host. Select **Export saved reply again**. Compare the two copies byte for byte. Keep the first copy separate from the update packets.

Update the key of the device that asked. Once the responder has verified the key proposal, it cannot export the saved reply again. It cannot recall a copy already on the host. After the update, copy the first reply to the requesting device's `in` and select **Verify their reply**.

The device must still have permission to receive on the previous key. This permission ends within 24 hours. A reboot, uncertain boot evidence or another rotation can end it earlier. The five-minute request deadline still applies. If the session ends, pair again. Delete the host copies when the test ends.

## Check an Android confirmation key

If the Android tester registered a confirmation key, verify the known local test APK on your own trusted host. Prepare the 32-byte SHA-256 digest of its signing certificate as described in [Independent inputs](../../../tools/compatibility/approval-exchange/ATTESTATION.md#independent-inputs). Never use a digest from the other tester.

Before you read the introduction in step 3, copy the binary digest from the private directory on your host.

```bash
xcrun devicectl device copy to --device "$PHONE" "${container[@]}" \
    --source apk --destination Library/Caches/Exchange/apk
```

Select **Fetch Google list and check Android key**. This action fetches the Google revocation list over HTTPS and discloses the network address of the iPhone to Google. Rust must validate the registered key and the evidence before it reports a trusted display result. If the other device did not register a key, select **Read their introduction**. That action needs no network or APK digest.

## Quorum test

The four devices test one policy change. Collector and Voter are devices of one test identity. Both must sign to remove Voter's test approval permission in version 2. The change applies to the whole test identity or only to its relationship with Relay. The test cannot approve a payment. Contact checks and Android Protected Confirmation are unavailable in this mode.

1. Select **Quorum** on each device. Assign each role once. Select the same scope and circle on all four devices. For a forwarding test, select **Whole test identity** and turn on **Relay has a common circle**. This means Relay has the test identity and Reader in the same circle.
2. Select **Start quorum test**. Use the [USB commands](#exchange) to copy each device's card from `out` to a separate file on the host. On each device, copy one of the other three cards to `in`, then select **Read next card**. Repeat for the other two cards. Do not import your own card or read the same card twice.
3. Check the four roles, scope and circle in person. Compare every character of the first code on all four screens. If the codes or settings differ, end all four tests. Otherwise confirm the match on each device.
4. Repeat the transfer with the four encrypted introductions. Each device sends the same introduction file to all three peers. Select **Read next introduction** for each peer. Compare the complete second code and settings in person and confirm the match as in step 3.
5. Review the device and the scope of the change. On Collector and Voter, select **Vote to remove test permission**. Read the terms, then select **Vote to remove test permission** again to confirm. Authorize the management signatures. Collector keeps its own vote locally. Transfer Voter's `out` to Collector. Select **Verify vote and apply event** on Collector.
6. On Collector, select **Export for Voter** and transfer `out` to Voter. Then select **Export for Relay** and transfer the new `out` to Relay. On each recipient select **Verify and apply event**. An export cannot confirm delivery. Copy each packet before the next operation replaces or removes it.
7. For identity scope with a common circle, select **Forward to Reader** on Relay. Transfer its `out` to Reader. Select **Verify and apply event** on Reader. For relationship scope or without a common circle, Relay cannot forward the event.
8. To check a duplicate, copy the same event packet to the same recipient and select **Verify another copy**. A duplicate makes no further policy change. A conflict blocks further operations. End the test on all four devices and delete host copies.

## Second-device admission

Use three test devices. D1 is the existing device, D2 is the new device and Carol is the contact. D1 first authenticates its link to Carol. It then authenticates its private setup link to D2. D2 and Carol do not pair in person.

1. Select **Second device**. Choose the role of this phone and start admission. Follow the step shown for this device. Copy each outgoing file from `out` to the intended peer’s `in` using the [USB transfer instructions](#exchange).
2. On each link to D1, read the public cards and compare the complete first code on both screens. Confirm the match. Exchange the encrypted setups and compare and confirm the complete second code. Cancel locally if any character differs.
3. On D1, review the admission of D2 for test contact checks. D2 receives no authority to manage the identity. Carol decides whether D1 may share her contact details and verified keys with D2. Confirm each decision separately and authorize the signing prompts.
4. Deliver D2’s offer through D1 to Carol. After the introduction, transfer the encrypted reply, challenges and acknowledgments directly between Carol and D2. Follow the direct contact check on the two devices. Local confirmation gives no delivery receipt for a peer.
5. To test recovery, save a copy of an exported encrypted packet on the USB host. Terminate and reopen the test app. Select **Second device** and **Resume from vault** within the original five minutes on the same OS boot. Unlock the vault and select **Export saved packet again**. Compare the host files with `cmp`. The bytes must match. To retry an earlier inbound transfer, copy its original file back to `in` and use the saved-reply action when it is available. Continue from the restored step.
6. To close the exchange, select **Cancel admission on this device** and confirm. Repeat on each device. Resuming or exporting from a cancelled exchange must fail.

The admission uses a dedicated vault and Keychain service. The four Secure Enclave key handles use a nonsynchronizable Keychain item with device-only passcode protection and user presence. Locking the admission releases the live controller. Explicit cancellation closes the saved exchange and deletes its signing handles. A new test needs fresh keys. A host unit test exercises exact setup redelivery through a new controller with software test keys and the same vault database. Positive hardware signing and prompt checks require a passcode-equipped iPhone.
