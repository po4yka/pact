<!-- SPDX-License-Identifier: MPL-2.0 -->

# Recipient keys and capsule routing

These candidate rules apply to a planned rotation of the recipient encryption key within a permitted capsule profile. The maximum overlap is 24 hours, the longest deferred request in [ARCHITECTURE §9.3](ARCHITECTURE.md#93-time-and-freshness). The overlap is a local upper bound. Offline delivery has no minimum guarantee. Withdrawal of a profile or revocation of a device takes precedence at every step.

## Routing references

For each relationship, sending device, recipient device and recipient key generation, the recipient MUST draw a fresh 32-byte reference from the system CSPRNG. The reverse direction gets an independent draw. Rust MUST reserve each reference uniquely in the local route index before it publishes it. A collision or an RNG failure rejects issuance. A duplicate delivery of an existing binding uses the stored value. The value MUST NOT be derived from a device ID, bundle, public key, account, relationship ID, clock or another reference.

The binding covers the relationship, both devices and roles, the full recipient bundle hash, the key generation, the profile, and the reference. During pairing, each party supplies its own reference in the transcript that both devices authenticate. A provisional binding can locate only the pending pairing key-confirmation operation. For rotation, the parties authenticate the new binding under the existing relationship policy and confirm possession of the successor key before they use it for ordinary traffic. Exchange relationship-specific bindings privately with the peer. The binding MUST NOT appear in a reusable public device bundle or a forwarded identity-wide event. When the old encryption path is unusable, the devices can exchange and authenticate bindings in person.

The clear header carries the opaque reference. The key generation stays in the HPKE `info` input. The recipient obtains the generation and the full bundle hash from the single local binding selected by the reference. The clear header MUST NOT carry a device-wide version or a hash of the key or bundle. Unknown, closed and ambiguous references are rejected without trial decryption. After open, Rust checks a relationship-scoped intent against the relationship, roles and devices selected by the route. For a forwarded trust event, it verifies the original endorsements and the forwarding policy of [ARCHITECTURE §11.4](ARCHITECTURE.md#114-limit-of-offline-revocation). A route alone cannot authenticate a forwarder. A reference gives no permission. A carrier can still link messages that use the same reference and can observe traffic and length. Loss of a binding requires authenticated repair before use.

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

## Acceptance cases

- Issue distinct references for two relationships to the same device key, for both directions, and for a rotated key. Parsing the clear headers reveals no shared recipient key identifier or generation. Check rejection on failed entropy, a collision, and an unknown reference.
- Check receive-only age immediately before 24 hours, exactly at 24 hours, and after it. Restart on the same boot, then repeat after reboot or an invalid clock reading. Include one deferred request whose own deadline has already passed.
- Rotate twice without waiting for the first overlap to end. Only the immediately preceding generation can open. Replaying the first cutover cannot restore it.
- Keep one sender offline across cutover. Check a late old-key capsule during overlap and one after it ends. Once the sender learns of rotation, an old outbox item cannot leave, even after restart.
- Withdraw a profile or revoke the device during overlap and during a key operation. The old route cannot open, accept or release a result. Interrupt cleanup after durable closure and verify that a restart retries deletion without restoring access.
