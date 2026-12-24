<!-- SPDX-License-Identifier: MPL-2.0 -->

# Recipient keys and capsule routing

Version 1 of the protocol has no change of the receive key and no route introduction ([decision 8](adr/0049-protocol-freeze.md#decisions)). The rules for a planned rotation and for a [second-device introduction](#second-device-introduction) are for a later version, and Stage B and the trial test parts of them. The other rules apply to version 1. These candidate rules cover new routes and planned rotations of the recipient encryption key. Only a planned rotation within a permitted capsule profile has an overlap. Its upper bound is 24 hours, the longest deferred request in [ARCHITECTURE §9.3](ARCHITECTURE.md#93-time-and-freshness). Offline delivery has no minimum guarantee. Withdrawal of a profile or revocation of a device takes precedence at every step.

## Routing references

For each relationship, sending device, recipient device and recipient key generation, the recipient MUST draw a fresh 32-byte reference from the system CSPRNG. The reverse direction gets an independent draw. Rust MUST reserve each reference uniquely in the local route index before it publishes it. A collision or an RNG failure rejects issuance. A duplicate delivery of an existing binding uses the stored value. The value MUST NOT be derived from a device ID, bundle, public key, account, relationship ID, clock or another reference.

The binding covers the relationship, both devices and roles, the full recipient bundle hash, the key generation, the profile, and the reference. During pairing, each party supplies its own reference in the transcript that both devices authenticate. A provisional binding can locate only the pending pairing key-confirmation operation. For rotation, the parties authenticate the new binding under the existing relationship policy and confirm possession of the successor key before they use it for ordinary traffic. Exchange relationship-specific bindings privately with the peer. The binding MUST NOT appear in a reusable public device bundle or a forwarded identity-wide event. When the old encryption path is unusable, the devices can exchange and authenticate bindings in person.

The clear header carries the opaque reference. The key generation stays in the HPKE `info` input. The recipient obtains the generation and the full bundle hash from the single local binding selected by the reference. The clear header MUST NOT carry a device-wide version or a hash of the key or bundle. Unknown, closed and ambiguous references are rejected without trial decryption. After open, Rust checks a relationship-scoped intent against the relationship, roles and devices selected by the route. For a forwarded identity-scope event, Rust verifies the signed scope and the original endorsements against the pinned identity and the preceding policy. The forwarding device enforces the common-circle privacy rule before transfer ([ARCHITECTURE §11.4](ARCHITECTURE.md#114-limit-of-offline-revocation)). HPKE Base supplies no authenticated forwarder identity. The receiver MUST NOT count the route, carrier or relay as an endorsement. A reference gives no permission. A carrier can still link messages that use the same reference and can observe traffic and length. Loss of a binding requires authenticated repair before use.

## Second-device introduction

Alice has an existing device D1 and adds D2. Carol has one device in an existing relationship with Alice. D1 and Carol already have confirmed routes. D1 and D2 have an authenticated private link from the device setup. If either link is unavailable, wait or use pairing in person. An unknown reference MUST NOT trigger key search or new pairing.

Carol verifies the complete `DeviceAdmission` under the preceding policy and checks the new public bundle against its signed hash. She applies the admission restrictions and any required local confirmation. The identity-wide event contains no contact list or routing references. An admission received through a third party grants that party no authority to introduce D2.

For each selected contact device, D1 sends a private `RouteIntroduction` on its current route to that device. This is an addressed management message under tag 0 of [Pact-Seal-2](CAPSULE-FORMAT.md#encoding). Carol MUST verify both signatures by D1, the addressed relationship, the sender and recipient selected by the route, and D1's current authority under the relationship policy. The introduction MUST name the accepted admission by its event hash. D1's route stays bound to D1. Contact forwarding under §11.4 is prohibited for this exchange.

The [Stage B admission trial](../tools/compatibility/approval-exchange/ADMISSION.md) implements this exchange for one selected contact. Each endpoint can reopen its protected vault and resume on the same boot.

### Proposed exchange

The following names describe candidate messages. Version 1 reserves their message types. Each signed message uses a distinct type, management key usage, explicit sender and recipient, and [both signatures](CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object).

Before D1 discloses any contact data to D2, it MUST check its own authority and verify that the accepted admission and the relationship policy permit this disclosure. Obtain any required consent from Carol over the existing link first. If permission is absent or uncertain, stop. D2 records that it obtained the contact pin through D1. A successful key confirmation establishes access to that pinned key. It gives D2 no independent in-person verification of Carol.

| Path | Message and required checks |
| --- | --- |
| D1 → D2, private setup link | D1 authenticates the selected relationship, its policy, Carol's verified device bundle and current trust head to D2. D2 verifies D1's authority, the admission, the bundle commitment and the required proofs. D2 MUST reject a conflict with its own pins. |
| D2 → D1, private setup link | D2 reserves a fresh inbound reference for Carol. It signs a `RouteOffer` addressed to Carol. It sends the exact signed offer inside a separate message addressed to D1. D1 checks the offer and the selected contact before release. |
| D1 → Carol, existing D1 route | The signed body of `RouteIntroduction` contains the exact signed offer. Carol checks the outer message against the D1 route. She checks the inner message against D2's admitted bundle and her own relationship state. A missing admission or a missing required confirmation blocks issuance. |
| Carol → D2, offered reference | Carol reserves a fresh inbound reference for D2. She sends a signed `RouteReply` encrypted directly to D2. D2 verifies Carol's signature pair against its contact pin and compares the reply with its stored offer. |

The offer binds a fresh pairing ID and initiator nonce, the admission event hash, the relationship and policy hash, the broker, the ordered endpoint roles, device IDs, epochs, full bundle hashes, key generations, agreed profiles and the reference to D2. D2 is the initiator. The reply binds the complete offer fields, a fresh responder nonce and the reference to Carol. Together these fields form the transcript. Both endpoints MUST reject a swapped, reused or substituted reference. Authenticate the exact canonical bytes of each nested offer and bound its size before parsing. An offer cannot contain another introduction.

D2 stores the provisional inbound binding before giving the offer to D1. Its first permitted message is the reply from the pinned Carol device. Carol stores her provisional binding before she sends the reply. Once both bindings are known, permit only the direct confirmation steps for this transcript and exact retries. Reject ordinary messages and governing events on provisional routes. D1 learns the selected contact and D2's reference. It MUST NOT redistribute them or supply Carol's existing reference to D2.

### Direct key confirmation

Once D2 and Carol know both provisional references, each sends its own fresh secret challenge directly to the peer under [ARCHITECTURE §6.2](ARCHITECTURE.md#62-transcript-binding). Both devices sign the full transcript with their management bundles. Each sends a signed acknowledgment of the peer's challenge. Neither device waits for an acknowledgment before it can answer the peer. Challenges and acknowledgments use separate signed message types and the two provisional routes. D1 receives neither secret. A challenge, a reflected message or a successful HPKE open cannot serve as an acknowledgment.

Each device activates its two local bindings in one vault transaction only after it verifies the peer's acknowledgment of its outstanding challenge and commits its own acknowledgment for release. It MUST recheck the admission, permissions, any required contact confirmation, trust heads, key generations, profiles and deadline at commit and before handoff. Apply [§9.4](ARCHITECTURE.md#94-transactional-release-of-the-result) to every outgoing step. A lost final acknowledgment leaves its recipient waiting. Local activation alone does not establish that the peer has activated its routes.

Keep one pending exchange per relationship and device pair. An exact retry within the deadline returns the stored outbound bytes, including after a process restart on the same boot. A conflicting retry MUST NOT replace the pending state. The [interactive deadline](ARCHITECTURE.md#93-time-and-freshness) starts at local reservation and cannot be extended by delivery. On expiry, reboot, cancellation or invalidation of a required pin or permission, close pending references and suppress their outbox entries. A late message cannot reopen closed state. Repair requires a fresh exchange. Each contact device completes independently.

Store pending state in the encrypted vault. Exclude routes, transcripts and pending secrets from archives and backups. Clear secret challenges on completion or closure. For an eligible retry, match the received message by its digest and return the saved ciphertext. A terminal pairing ID cannot start another introduction.

## Local cutover and deletion

| Event observed by this device | Required behavior |
| --- | --- |
| Sender commits a valid rotation | Seal and release only to the confirmed current recipient key and route. Suppress queued bytes to the former key at every handoff, including after restart. Do not change the bytes or switch their route. A new action needs a new request, challenge and review. |
| Recipient commits its own planned rotation | Record the cutover and disable the former key for new outbound use in the same transaction as the successor. Keep the former key and its existing routes for incoming capsules only, for less than 24 hours. A slow peer, late message, duplicate event or restart MUST NOT extend the deadline. A new rotation closes any earlier overlap, so at most one former generation is available. |
| Incoming capsule during overlap | Select only the route named in the header. Enforce the request's own deadline, signatures, current policy, replay state and permitted epochs. The overlap does not authorize an old approval or establish when the sender created a capsule. Independently generated old-key ciphertext can also arrive during overlap. |
| First use or cleanup at age 24 hours or later | Close the key and all its routes before open. Schedule deletion of its seed and protected copies on this device. Keep only public verification history subject to its retention rules. |
| Compromise, valid revocation, or profile withdrawal | Close affected active and retiring keys and routes immediately upon local knowledge. Discard pending key results, suppress affected outbox releases and start deletion without a grace period. Local action cannot recall old ciphertext or undo an earlier disclosure. |

The cutover is the device's first durable activation of the replacement for its own key. All routes to that old key share this one cutoff, even if contacts learn of it later. The receiver stores the local boot identifier and a monotonic reading that includes time asleep. Before each old-key use, Rust compares the new reading with the cutover and the latest accepted reading from that boot. The vault persists the phase, the immutable cutover and the latest accepted reading together, so a process restart cannot restart the interval. Reboot, missing boot evidence, a backward reading, or uncertain cutover state ends old-key use. UTC, peer timestamps and time since application launch MUST NOT restart the overlap. A deferred request can survive reboot under its own freshness rule while a capsule to the former key is no longer readable.

Rust orders cutover, closure and handoff with the transaction rules in [ARCHITECTURE §9.4](ARCHITECTURE.md#94-transactional-release-of-the-result). Persist the closure before another open or release. A locked or stopped device can perform physical cleanup on its next authorized run. Delete the wrapped seed, its platform reference where applicable, and live secret buffers. Record incomplete cleanup and retry after restart without reopening the key. The removal of local copies does not establish that an attacker erased a copy.

## Seed storage and session access

Store each 32-byte X-Wing private seed in a dedicated device-bound slot, separate from both DEK slots. Use the two seed slots for the current and retiring generations. The authenticated vault state binds each usable generation and slot to its recipient public key. The database, WAL, archive, outbox, and routing index MUST NOT contain the seed. An incoming capsule can wait in the ciphertext inbox while the vault is locked.

Opening a seed requires a live unlocked vault session and user presence at the native open. On iOS use a nonsynchronizable Keychain item with `WhenPasscodeSetThisDeviceOnly` and `userPresence`. On Android use a separate verified hardware wrapping key for each slot with the restrictions of [ARCHITECTURE §14.3](ARCHITECTURE.md#143-authorization-of-each-operation). Recheck the session, generation, route and receive-only cutoff after a prompt and before use. Discard the result on cancellation, lock or a changed binding. Keep seed material only for its authorized operation and clear it on completion or lock.

A planned rotation stages the successor in a free slot before durable activation. If both slots are occupied, durably close the earlier overlap and its routes before deleting or reusing its slot. A seed removal that fails leaves a closed generation and blocks slot reuse until cleanup succeeds. Cleanup MUST recheck the committed slot binding and serialize with reuse. Never delete a current or receive-only seed during DEK cleanup.

## Implementation scope

The main trial applications use a [separate encrypted journal](adr/0039-persistent-requests.md#candidate-snapshot). A [receive key change](adr/0045-device-continuity.md#change-a-receive-key) applies to one relationship. The rotating phone can [receive a request for the first time](../crates/pact-trial/src/rotation/receive.rs) on the previous route. It can also accept a reply on that route for a request that is still pending. Both cases require the original deadline to remain valid. The [overlap](../crates/pact-trial/src/rotation/state.rs) requires the same boot, a clock that has not moved backwards and less than 24 hours since activation. Another local activation for that relationship ends the overlap. The [device-wide option](adr/0052-trust-and-offline-recovery.md#change-the-receive-key-on-the-device) starts a common overlap at staging. Each contact still needs a separate confirmation.

The [trial introduction](adr/0045-device-continuity.md#introduce-one-linked-phone) requires fresh consent from the selected contact. It uses a separate format from the Stage B admission procedure above.

The [local vault recipient index](VAULT-AND-ARCHIVE.md#recipient-index) implements planned local cutover. The [journal upgrade](VAULT-AND-ARCHIVE.md#local-schema-version-3) keeps this index. The [local key action](USER-GUIDE.md#check-the-local-recipient-key) does not update trial relationships. It samples the boot clock just before activation. Time spent committing cannot extend the window. Closure removes the previous binding and all its inbound routes in an anchored transaction before seed deletion. An authenticated unlock retries cleanup. A lock or restart cannot restore a closed binding.

A successful old-key open stores the clock reading taken after decryption. The same session also remembers the final reading after commit. A restart uses the stored reading and the original cutover time.

The Rust route API takes already authenticated pairing results. It cannot authenticate a new contact or learn of a remote rotation by itself. A [host test](../tools/compatibility/approval-exchange/src/tests/rotation.rs) exercises stored response handoff and HPKE receive with real vaults and test pins. The release apps manage their own protected slots. They do not yet exchange permanent contacts, route updates, revocations or production approvals. The separate Stage B apps use the following candidate with a single paired contact.

## Stage B remote update

Each Stage B app uses its own vault v2 with the same storage and clock adapters as the release app. Each new trial starts with a fresh X-Wing key and an empty route index. Commit the successor and empty index together without a receive-only predecessor. A failure after that commit, including failure to read the new public key, returns `OutcomeUnknown`. The two in-person comparisons pin both devices, separate management and approval keys, the X-Wing keys, generations and independent request and response references. A match does not prove possession of a signing key. Rust verifies both signatures at use. Lock, failure or restart ends the session. No stored pin starts another contact.

The candidate uses Pact-Sign-1 type 3, key usage 1, with null evidence. Both management signatures cover the exact common signed object. Require the preceding management bundle, trust head, sender device, intended member and relationship. Compare the reconstructed object byte for byte. Send each phase as signed tag 0 in Pact-Seal-2 on the destination request route. No further in-person comparison is necessary. File delivery has no authority.

In the table, H is SHA-512. Message hashes cover the complete ToBeSigned bytes. The body is canonical CBOR with a limit of 2048 bytes. A and B denote the round owner and its peer. The predecessor is H(C([2, policy_hash, A, B])). Each participant in that array is [device, epoch, bundle_hash, generation, request_reference, response_reference].

| Phase | Body | Destination |
| --- | --- | --- |
| Offer | [1, predecessor, next_generation, X-Wing_public_key, request_reference, response_reference] | B, current key |
| Challenge | [2, H(offer), encapsulation, ciphertext] | A, provisional successor |
| Proof | [3, H(challenge), H(secret)] | B, current key |

A rotates its protected seed and reserves fresh routes before export. Both devices reconstruct the successor offer card with only the X-Wing key replaced. Recompute the device and signing bundle hashes. Keep the management keys, approval keys, confirmation enrollment and session trust head. This does not refresh attestation. Require the next consecutive generation, a different key and distinct fresh references. Each side keeps SHA-512 digests of all X-Wing public keys and route references committed by either device in this session. Reject reuse across generations, devices and directions before pinning the successor or suspending the old routes. The history ends with the session.

B verifies the offer. It MUST commit removal of the outbound pins for A before it signs the challenge. B draws a fresh 32-byte secret. B encrypts it to the successor with the same HPKE suite, H(offer) as info and the successor card hash as AAD. B signs the encapsulation and ciphertext. The native signer never receives the secret. Only the expected proof remains in memory. A verifies the challenge under B's pinned management keys and opens it with the new protected seed. A signs the proof with its preceding management bundle. B verifies both signatures and compares the exact expected proof before it commits the new pins.

Rust blocks ordinary traffic while the update is pending. Each encrypted update leaves the journal through a single-use check. A commits locally before it exports the proof. This is no receipt from B. If delivery fails, end the trial and pair again. Concurrent rounds, replays and unsolicited proofs cannot restore old permissions.

A saved response keeps its original route, digest, signer and deadline. At every read and handoff, require the live journal entry and outbound vault pin. Each test app uses one worker for all exchanges and packet publication. It checks session retirement before the final file rename. Two independent publishers are outside this trial. Do not sign again, reseal or substitute another route. A can still accept an already exported reply on the exact route of its pending request during the original overlap. Both signatures, the original challenge and the request deadline still apply. A second rotation closes that route.

## Acceptance cases

- Start with an admitted D2 and no D2–Carol routes. Deliver the introduction on the D1–Carol route. Complete direct confirmation and exchange messages in both directions with D1 offline. Repeat for another contact without disclosing or reusing either reference.
- Reject a self-admission, insufficient quorum, an unauthorized broker, stale pins, a substituted offer, a reply for another contact or pairing ID, and early ordinary traffic. Delay the last acknowledgment and retry it. Cancel, revoke, rotate or withdraw a profile before commit and before a queued handoff. A closed operation stays closed.
- Issue distinct references for two relationships to the same device key, for both directions, and for a rotated key. Parsing the clear headers reveals no shared recipient key identifier or generation. Check rejection on failed entropy, a collision, and an unknown reference.
- Check receive-only age immediately before 24 hours, exactly at 24 hours, and after it. Restart on the same boot, then repeat after reboot or an invalid clock reading. Include one deferred request whose own deadline has already passed.
- Rotate twice without waiting for the first overlap to end. Only the immediately preceding generation can open. Replaying the first cutover cannot restore it.
- Keep one sender offline across cutover. Check a late old-key capsule during overlap and one after it ends. Once the sender learns of rotation, an old outbox item cannot leave, even after restart.
- Withdraw a profile or revoke the device during overlap and during a key operation. The old route cannot open, accept or release a result. Interrupt cleanup after durable closure and verify that a restart retries deletion without restoring access.
