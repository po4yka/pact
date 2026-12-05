<!-- SPDX-License-Identifier: MPL-2.0 -->

# Stage B contact check on iOS

Use `Pact Test` for one test contact check with two devices in person. This separate Debug project uses the candidate protocol and a temporary pairing. It does not access the Pact vault. The Pact release target does not link this code.

## Build

Use the pinned Rust toolchain, both ARM64 iOS targets and Xcode 27.2. Run these commands from the repository root. Set `SIM` to the identifier of an existing iOS 27 simulator.

```bash
build-gate -- apps/ios/Exchange/build.sh
build-gate -- xcodebuild -project apps/ios/Exchange/Exchange.xcodeproj -scheme Stage \
    -jobs 4 -destination "id=$SIM" -parallel-testing-enabled NO test
```

The script builds the separate [exchange crate](../../../tools/compatibility/approval-exchange/). It generates the Swift bindings and the matching static library in `Bridge/build`. Run it again after each Rust change. The simulator app refuses to sign. The test target alone uses temporary software keys to check approval, decline and replay through UniFFI. Tests also check session cancellation and file handling.

For a positive test, open `Exchange.xcodeproj` and run the `Stage` scheme on a development iPhone. The iPhone needs a passcode and Secure Enclave support for both P-256 and ML-DSA-87. Each key use requires user presence. Only the current session keeps the encrypted key handles in memory. When the app enters the background or loses access to protected data, it retires the pairing and cancels active prompts. Do not switch apps to copy a packet.

## Exchange

Connect both devices to a trusted development host by USB. The host can keep copies of packets. Use test data only. Set `PHONE` to the iPhone identifier. Use a private host directory for `PACKET`. Do not use the clipboard or an online file service.

Use these commands in Bash to read `out` from one iPhone or write `in` on the other. Select the correct phone and packet for each command.

```bash
container=(--domain-type appDataContainer --domain-identifier dev.po4yka.pact.exchange)
xcrun devicectl device copy from --device "$PHONE" "${container[@]}" \
    --source Library/Caches/Exchange/out --destination "$PACKET"
xcrun devicectl device copy to --device "$PHONE" "${container[@]}" \
    --source "$PACKET" --destination Library/Caches/Exchange/in
```

1. Start pairing on each device. Exchange the offers. Read the other device's offer.
2. Compare the full codes on both screens in person. End the test if any character differs. Confirm the match on each screen.
3. Exchange introductions. Read the other device's introduction. Compare the second codes in full and confirm the match on each screen.
4. Ask for a contact check on one device. Transfer its request. On the other device, read the request and check the device identifier and deadline. Decline the check or confirm it on the second screen. Authorize both signing operations.
5. Transfer the reply. On the device that asked, verify the reply before the deadline. Read the result and the evidence that Rust verified. End the test on both devices and remove the test packets from the host.

An iPhone cannot issue Android Protected Confirmation evidence. Face ID or a passcode authorizes local key use. It does not attest to what the user saw.

## Check an Android confirmation key

If the Android tester registered a confirmation key, verify the known local test APK on your own trusted host. Prepare the 32-byte SHA-256 digest of its signing certificate as described in [Independent inputs](../../../tools/compatibility/approval-exchange/ATTESTATION.md#independent-inputs). Never use a digest from the other tester.

Before you read the introduction in step 3, copy the binary digest from the private directory on your host.

```bash
xcrun devicectl device copy to --device "$PHONE" "${container[@]}" \
    --source apk --destination Library/Caches/Exchange/apk
```

Select **Fetch Google list and check Android key**. This action fetches the Google revocation list over HTTPS and discloses the network address of the iPhone to Google. Rust must validate the registered key and the evidence before it reports a trusted display result. If the other device did not register a key, select **Read their introduction**. That action needs no network or APK digest.
