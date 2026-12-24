<!-- SPDX-License-Identifier: MPL-2.0 -->

# Stage B contact check

These separate development apps exchange one test request and one signed decision. They cannot authorize a payment or establish a permanent contact. Use two devices in person and a trusted USB host. Follow the [Android instructions](../../../apps/android/README.md#stage-b-test-exchange) and the [iOS instructions](../../../apps/ios/Exchange/README.md) to build the apps and transfer packets between their private directories.

The separate [quorum trial](QUORUM.md) uses four participants. It cannot run in a contact check session.

The [second device admission trial](ADMISSION.md) uses three installations. D1 introduces D2 to one selected contact. The two endpoints confirm their keys directly. Each role can resume its original exchange from its own vault.

## Run one check

1. Start a new session on each device. To test [Android Protected Confirmation](ATTESTATION.md), use Android as the responder and select enrollment before pairing. On iOS, supply the independently verified APK certificate digest and explicitly request the Google status list. Google sees the network address of the verifier.
2. Exchange public offers. Compare every character of the first fingerprint on both screens. Confirm the match on each device.
3. Exchange encrypted introductions. Compare every character of the second fingerprint. Confirm the match on each device. If either comparison fails, end both sessions.
4. Send a test contact check. Read it on the paired device and confirm or decline it. Each device must authorize two signatures. If the responder enrolled a confirmation key, it must also confirm the decision on the Android trusted display.
5. Return the encrypted reply before the five-minute deadline. Read the decision, the identity of the paired device, the timing result and the proof status on the requesting device. End both sessions.

## Change a recipient key

After pairing, copy three encrypted packets in order. The key owner exports the offer. Its peer reads the offer and exports a challenge. The owner reads the challenge and exports a proof. The peer reads the proof before it can use the successor. Each device authorizes management signatures. There is no new fingerprint comparison. The apps use the same private test files. No relay or network service is required.

To test a late reply, first export a signed response. Keep that packet on the trusted host. Rotate the requester's key and deliver the offer to the responder. The responder must stop all exports of the stored reply. Complete the update. The requester can accept the earlier copy only during overlap and before the request expires. End the session to start a new request.

## Security limits

The first comparison covers both offers in hash order. Each contains a temporary device ID, a fresh attestation nonce, separate management and approval verification keys and an X-Wing public key. HPKE protects each introduction and binds it to both offers and the sender. The second comparison also covers the introductions, including the routing secrets and any confirmation key and certificates. Both comparisons require the users. Neither file transfer nor a matching key alone establishes trust.

The resulting member, bundle, policy and trust head apply only to this session. The paired devices can [rotate X-Wing](../../../docs/RECIPIENT-KEY-LIFECYCLE.md#stage-b-remote-update) with separate hardware management keys. This grants no remote revocation or persistent trust. Closing or locking the app invalidates the session. A restarted app cannot resume an exchange.

The Rust core verifies the [candidate response](../../../protocol/schemas/approval-response.md) and both signatures. It checks local elapsed time and UTC. The SQLite journal stores sealed capsules before release or acceptance. Rust checks the exact committed bytes and the deadline before the app publishes a packet. An exported copy cannot be recalled. The receiving app must check the deadline again. A failed check ends the exchange.

## Verification

Run `cargo test --locked` in this directory. Host tests use temporary software keys and a private test certificate authority. The application verifier accepts only the pinned Google roots. No test root or software signer is available to the apps.

Run `python3 check_dependencies.py` with Python 3.11 or later and the pinned cargo-deny and cargo-vet. The cargo-deny check uses the workspace policy. The cargo-vet check uses the store in `supply-chain/`. Only the separate Stage B graph permits ISC for ring 0.17.14, rustls-webpki 0.103.17 and untrusted 0.9.0. Vault key management permits BSD-3-Clause for curve25519-dalek 5.1.0 and x25519-dalek 3.0.0. These license permissions are not code audits.

A simulator or host test cannot verify hardware key support, prompt behavior, a live Google attestation chain or the two-device exchange. [Stages A and B](../../../docs/ARCHITECTURE.md#18-implementation-sequence) must finish before production use. Each test app uses vault v2 and its platform storage adapter. The slot ABI and both generated interfaces link to the same library. A new session rotates the local key and removes all previous test routes. The main Pact application is a separate installation.
