<!-- SPDX-License-Identifier: MPL-2.0 -->

# Second device admission in Stage B

Use three separate installations. D1 is the broker. D2 is the new device. Carol is the contact. The scenario grants D2 permission to perform a test contact check. D1 remains the only management voter. Each installation has its own device-bound hardware signing keys, protected recipient seed and admission vault. No key is copied between devices.

1. Start each role. D1 and Carol exchange public cards and compare the complete fingerprint in person. Confirm the match, exchange their encrypted setup packets, then compare and confirm the second fingerprint. Repeat these two comparisons between D1 and D2. D2 and Carol do not meet.
2. Send D2's possession proof to D1. D1 checks both signing purposes, reviews the proposed D2 bundle and authorizes the admission. Deliver the event from D1 to Carol. Carol verifies the preceding policy, reviews D2 and authorizes disclosure. Return her signed consent to D1.
3. Send D1's private contact disclosure to D2. Return D2's submission to D1. Deliver D1's signed introduction to Carol. Send Carol's reply directly to D2. Each recipient creates its own fresh reference. The old D1 routes stay separate.
4. Each endpoint sends a direct challenge. Deliver each challenge to the other endpoint and return its acknowledgment. Either endpoint can answer first. Each endpoint activates its two routes when it has committed its answer and verified the answer to its own challenge.
5. D2 sends a signed contact check on the active route. Carol checks the signed deadline and chooses to confirm receipt or decline. Return her signed decision to D2. D2 verifies both signatures and shows the decision. The request and response retain the original contact relationship and policy. The request carries the admitted identity at version 2. The response addresses the same member as D1 and carries Carol’s version 1 head. This completes the trial.

## Direct decisions

The review shows the signed deadline and explains that D2 can show a signed answer to other people. To confirm receipt, select the confirmation action. Check the terms again. The final approval action ignores input for the first second. A decline goes directly to authorization. Both decisions require both signatures. Cancelling the admission sends no signed decision.

A completed check retains its decision on both endpoints. Resume on the same boot before expiry to see the saved decision. An exact retry of the request returns the same encrypted answer. Neither endpoint can change the decision or sign again.

## User presence

One synchronous admission command opens the protected vault key once for its record reads and commit. Each read still authenticates the current snapshot, anchor, routes and time. Only the calling thread can use this key for the same vault, salt and generation. An error, return or lock ends access. Other vault operations, recipient seeds and signing keys keep their own authorization checks.

For a contact check or response, expect three vault authorizations. The command signs and saves the message. The app then reads the packet and checks it again before the final file rename. The two signing keys can require separate prompts. The platform determines how many dialogs appear.

## Message checks

Use the [signed object registry](../../../protocol/schemas/signed-object.md) and the [event and possession rules](ADMISSION-EVENT.md). Each type from 5 through 13 requires both signatures of the verified management bundle. Type 14 uses both approval keys with possession purpose 3. Capsule tag 0 carries each addressed signed message. Tag 1 carries the admission event. Unknown types, mismatched fields and missing signatures stop the operation.

The public card contains the role and public card bytes. Each private setup contains the recipient generation (8 bytes, big endian), an inbound reference and a secret nonce (32 bytes each). HPKE binds the ordered public cards and the sender card hash. The second comparison includes a commitment to both decrypted setups, in role order. The device stores the confirmed link before using it. D1 confirms the two links independently. No setup reference is published in a card or in the admission event. Rust clears the saved offer, reply and private bindings in memory when it drops them. When the CBOR writer for these records needs more space, it clears the previous allocation before it releases it. This does not cover temporary copies in native providers.

| Type | Recipient and meaning |
| ---: | --- |
| 5 | Carol sends D1 explicit consent for the admitted D2 and this relationship. |
| 6 | D1 sends D2 the contact card, authenticated contact information, complete admission event and exact signed consent. |
| 7 | D2 addresses a signed offer to Carol. It binds the admission and consent context, a fresh pairing ID and its recipient binding. |
| 8 | D2 submits those exact signed offer bytes to D1 on the private setup link. |
| 9 | D1 delivers the exact signed offer to Carol over their original route. Carol checks both signers and the intended endpoints. |
| 10 | Carol replies directly on the offered reference. The reply binds the offer hash and her fresh independent binding. |
| 11 | Each endpoint sends a possession challenge. The signed body contains the full offer and reply transcript, an X-Wing encapsulation and its ciphertext. Inner HPKE uses the transcript hash as info and the recipient card hash as AAD. |
| 12 | Each endpoint signs the transcript and SHA-512 of the secret recovered from the peer's challenge. Only the expected digest is retained for its own challenge. |

The receiver selects the expected reference before opening a seed. Provisional routes allow only the direct setup operation. They cannot receive an approval or a governing event. Direct challenges require no further broker action. The recipient validates the transcript, signatures, local generation and preceding admission state at each transition. The ordinary contact check uses existing types 1 and 2.

## Recovery and redelivery

Each role can resume after a process restart on the same OS boot. Open the same protected vault and authorize access to the same signing keys. Compare the complete key set and the X-Wing public key with the stored card. Recover the step and outbox from the encrypted replay root. An empty transport directory is sufficient. The interactive deadline is five minutes from local reservation. Restart, retry and authorization prompts never renew it.

While D2 waits for Carol's response, select **Resend the saved test contact check** to export the original encrypted request again. This action requires no input file or new signature. It remains available after resume until the request expires or D2 accepts the response.

The direct contact check also has a signed UTC deadline. D2 starts its timer before the first signature. Carol starts hers when she receives the verified request. Each endpoint stores the signed expiry, the latest UTC reading and the earliest permitted end time since boot in the encrypted trial record. Elapsed time includes sleep. A later UTC reading can reduce the remaining interval. It cannot extend that interval. If a second UTC reading after a write shortens the window or advances the latest time, the endpoint saves the change and checks elapsed time again before release. At either limit, or if a clock moves backward, the check closes. The app checks both clocks after each prompt, on resume, before acceptance and before each export or retry. A trial record from version 1 can resume only if it contains no direct request. Cancel an older pending check and start a new trial.

To test recovery, terminate D1 after it commits the introduction and before D2 receives an acknowledgment. Reopen D1, select resume, and export the saved packet. Compare every byte with the first export. Resubmit the original encrypted offer or select the exact-input retry and verify the same result. An altered input fails. The Rust host regression opens the committed D1 vault in a separate process and compares its exported introduction byte for byte. An anonymous pipe supplies the test key store. The regression also recreates D2 while it awaits the final acknowledgment and completes a signed contact check.

Explicit cancellation clears the trial and its routes. A missing boot identifier, reboot, clock regression, expiry or invalidated route index closes the exchange. A fresh trial rotates the local recipient seed and requires new comparisons and consent. Native test providers exercise recovery and signing in the test suites. Successful hardware prompts and interoperability across three physical devices require a separate device run.
