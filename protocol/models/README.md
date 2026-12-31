<!-- SPDX-License-Identifier: MPL-2.0 -->

# Tamarin model of pairing and admission

This folder has the Tamarin model of the [pairing registry](../schemas/pairing.md) and the [admission registry](../schemas/admission.md) that [ADR-049](../../docs/adr/0049-protocol-freeze.md#work-that-a-decision-does-not-replace) makes a condition of the freeze. The theory has three runs. Without a flag it is the pairing in person. With the flag `REMOTE`, it adds the [draft registry of the remote pairing](../schemas/remote-pairing.md) (row 9 of [ADR-053](../../docs/adr/0053-new-request-types.md#remote-pairing-in-version-1)). With the flag `ADMISSION`, it is the device admission. The flag `NAMES` adds the [check of the name](../schemas/pairing.md#check-of-the-name) to a pairing run. The flag `APPROVAL` adds the approvals after a pairing with the two approval bundles of [ADR-054](../../docs/adr/0054-biometric-approval-key.md).

The model is a candidate, like the registries. A change of a registry needs a change of the model and a new run of each lemma.

## Results

The table has one result of the prover for each lemma of each run, 72 results in total: 61 verified, 7 falsified, and 4 with no result in the limits (30 minutes and 4 GB of memory for each lemma). Two verified results needed more than 4 GB and come from runs with `-M8G`: `adm_possession_encryption` (5.3 GB) and `challenge_flow_responder` (7.0 GB). For a lemma that states that a trace exists, "verified" means that the prover found the trace, and "falsified" means that no trace exists. The 7 falsified results are `peer_view_agreement` in two runs, which is an attack, the three lemmas that look for the relay of `relationship_id` and find no trace with the rule, and `device_id_copy` in two runs, which finds no copy of a device ID with the rule of the key bundle. "No result" is not a proof and not an attack. The computer had a high load from other programs, so the times are not benchmark values. Section [Run](#run) gives the command. The approvals have [their own table](#the-two-approval-keys). These 72 results are without the check of the name. [Another table](#with-the-check-of-the-name) has the results with it.

The model has the rule for `relationship_id` (restriction `Unique_relationship_id`) and the rule for the device ID (restriction `Device_id`). The prover ran each lemma of each run again with both rules, so each result in the two tables comes from this model. Each verdict is the same as before the rule for the device ID, except `device_id_copy`. The steps of `no_reflection` changed, and `challenge_secrecy` of the remote run now stops at the memory limit and not at the time limit.

| Lemma | Run | Result | Steps | Time |
| --- | --- | --- | --- | --- |
| `challenge_sources` | in person | verified | 26 | 31 s |
| `management_key_secrecy` | in person | verified | 19 | 19 s |
| `approval_key_secrecy` | in person | verified | 19 | 19 s |
| `encryption_key_secrecy` | in person | verified | 19 | 18 s |
| `management_key_not_challenge` | in person | verified | 11 | 15 s |
| `approval_key_not_challenge` | in person | verified | 11 | 14 s |
| `encryption_key_not_challenge` | in person | verified | 11 | 14 s |
| `executable_in_person` | in person | verified | 30 | 187 s |
| `channel_binding_initiator` | in person | verified | 10 | 14 s |
| `channel_binding_responder` | in person | verified | 4 | 13 s |
| `agreement_initiator` | in person | verified | 40 | 29 s |
| `agreement_responder` | in person | verified | 30 | 26 s |
| `unique_commit_initiator` | in person | verified | 64 | 47 s |
| `unique_commit_responder` | in person | verified | 24 | 14 s |
| `possession_management` | in person | verified | 140 | 70 s |
| `possession_approval` | in person | verified | 150 | 87 s |
| `possession_encryption` | in person | no result: 4 GB memory limit |  | 584 s |
| `challenge_secrecy` | in person | no result: 4 GB memory limit |  | 879 s |
| `challenge_flow_initiator` | in person | verified | 68 | 30 s |
| `challenge_flow_responder` | in person | verified (8 GB) | 459 | 585 s |
| `no_reflection` | in person | verified | 46 | 16 s |
| `device_id_copy` | in person | falsified (no trace) | 9 | 15 s |
| `peer_view_agreement` | in person | falsified (trace found) | 32 | 244 s |
| `relationship_id_of_responder` | in person | verified | 41 | 52 s |
| `relationship_id_of_initiator` | in person | verified | 31 | 31 s |
| `no_unknown_key_share` | in person | verified | 283 | 84 s |
| `relationship_id_relay` | in person | falsified (no trace) | 84 | 18 s |
| `challenge_sources` | remote | verified | 44 | 38 s |
| `management_key_secrecy` | remote | verified | 34 | 71 s |
| `approval_key_secrecy` | remote | verified | 34 | 75 s |
| `encryption_key_secrecy` | remote | verified | 34 | 38 s |
| `management_key_not_challenge` | remote | verified | 16 | 33 s |
| `approval_key_not_challenge` | remote | verified | 16 | 36 s |
| `encryption_key_not_challenge` | remote | verified | 16 | 36 s |
| `executable_in_person` | remote | verified | 30 | 415 s |
| `executable_remote` | remote | verified | 30 | 441 s |
| `channel_binding_initiator` | remote | verified | 16 | 22 s |
| `channel_binding_responder` | remote | verified | 6 | 21 s |
| `agreement_initiator` | remote | verified | 108 | 100 s |
| `agreement_responder` | remote | verified | 78 | 72 s |
| `unique_commit_initiator` | remote | verified | 112 | 37 s |
| `unique_commit_responder` | remote | verified | 44 | 26 s |
| `possession_management` | remote | verified | 372 | 522 s |
| `possession_approval` | remote | verified | 396 | 677 s |
| `possession_encryption` | remote | no result: 4 GB memory limit |  | 867 s |
| `challenge_secrecy` | remote | no result: 4 GB memory limit |  | 773 s |
| `no_reflection` | remote | verified | 80 | 30 s |
| `device_id_copy` | remote | falsified (no trace) | 14 | 34 s |
| `peer_view_agreement` | remote | falsified (trace found) | 32 | 544 s |
| `path_agreement` | remote | verified | 186 | 233 s |
| `relationship_id_of_responder` | remote | verified | 109 | 108 s |
| `relationship_id_of_initiator` | remote | verified | 79 | 109 s |
| `no_unknown_key_share` | remote | verified | 435 | 184 s |
| `relationship_id_relay` | remote | falsified (no trace) | 84 | 27 s |
| `relationship_id_relay_remote` | remote | falsified (no trace) | 45 | 24 s |
| `challenge_sources` | admission | verified | 10 | 21 s |
| `management_key_secrecy` | admission | verified | 10 | 25 s |
| `approval_key_secrecy` | admission | verified | 10 | 25 s |
| `encryption_key_secrecy` | admission | verified | 10 | 24 s |
| `management_key_not_challenge` | admission | verified | 3 | 21 s |
| `approval_key_not_challenge` | admission | verified | 3 | 21 s |
| `encryption_key_not_challenge` | admission | verified | 3 | 22 s |
| `executable_admission` | admission | verified | 34 | 227 s |
| `adm_scan_binding` | admission | verified | 4 | 23 s |
| `adm_agreement_admitting` | admission | verified | 52 | 49 s |
| `adm_agreement_new` | admission | verified | 20 | 34 s |
| `adm_possession_management` | admission | verified | 52 | 47 s |
| `adm_possession_approval` | admission | verified | 28 | 34 s |
| `adm_possession_encryption` | admission | verified (8 GB) | 310 | 297 s |
| `adm_challenge_secrecy` | admission | verified | 41 | 45 s |
| `adm_contact_endorser` | admission | verified | 241 | 433 s |
| `adm_contact_new_keys` | admission | verified | 164 | 276 s |

### What the results show

- **The model runs.** The three executability lemmas are verified: without a compromise, the honest devices complete the pairing in person, the remote pairing and the admission, and a contact accepts the admission. Thus the verified lemmas are not true only because a rule cannot run. `executable_admission` permits one run of each step of the admission. This is a stronger claim, and it stops the search from adding new runs.
- **Pairing in person.** The scan binds the stored bundle to the person that the user selected, if that person is honest (`channel_binding_*`). Each side agrees on the transcript with the honest device of the stored bundle, and the agreement is injective (`agreement_*`, `unique_commit_*`). Steps 5 to 7 prove the possession of the management key and of the approval key (`possession_management`, `possession_approval`). A device never accepts a message that it signed itself (`no_reflection`).
- **Remote pairing.** The attacker controls the file chat, and reads the verified chat but cannot change it. The same lemmas are verified as in person. `path_agreement` is verified: the honest peer signed type 13 over the same transcript, and the first element of the transcript is the label of the path. Thus a remote pairing cannot pass as a pairing in person, and a pairing in person cannot pass as a remote pairing (row 9 of ADR-053).
- **Admission.** The scan binds the new bundle to the person of the admitting device (`adm_scan_binding`). The two devices agree on the admission hash and the permissions (`adm_agreement_*`). The new device proves the possession of its management key, approval key and encryption key (`adm_possession_*`), and the challenge stays secret until the admitting device publishes the evidence (`adm_challenge_secrecy`). A contact that accepts the evidence knows that the honest admitting device endorsed this admission and that the new device signed types 14 and 12 (`adm_contact_endorser`, `adm_contact_new_keys`).
- **Unknown key share.** Before the rule for `relationship_id`, `relationship_id_relay` found a trace in which an honest device stores a dishonest device with the `relationship_id` of another pairing. With the rule, this trace does not exist, and `no_unknown_key_share` is verified in both pairing runs: if an honest device stores the bundle of an honest device, that device stores the first device for the same `relationship_id`. Section [Trace against `no_unknown_key_share`](#trace-against-no_unknown_key_share) gives the trace and the rule.
- **Copy of a device ID.** Before the rule for the device ID, `device_id_copy` found a trace in which a dishonest person puts the device ID of another device in its own bundle, and thus blocks a later pairing with the real device. The [key bundle registry](../schemas/key-bundle.md#device-id) now makes the device ID a hash of the public keys. With this rule, no trace exists in each pairing run, and a device ID identifies one set of keys. Section [Copy of a device ID](#copy-of-a-device-id) gives the trace and the rule.
- **No result.** The prover found no result for the possession of the encryption key and the secrecy of the challenge in the two pairing runs (`possession_encryption` and `challenge_secrecy`, in person and remote). In the admission run, both lemmas are now verified. The two lemmas `challenge_flow_initiator` and `challenge_flow_responder` prove a part of the secrecy in person: the attacker knows a challenge only after the honest peer device decrypted it, or with the encryption key of a device. What is missing is the step after that. The peer device sends the challenge back in message 12, encrypted for the device that made it. No lemma is false: the prover found no trace. Section [No result: what was tried](#no-result-what-was-tried) gives the reason for the search and each attempt. These four properties are not proved.

### No result: what was tried

Four lemmas have no result: `possession_encryption` and `challenge_secrecy`, in person and remote. The rows of the table above are the first runs with 4 GB. This section gives the reason for the large search and each later attempt. The attempts used 8 GB, 15 to 30 minutes, and one prover at a time. No attempt weakened a lemma. A helper lemma is a new lemma, and the statement of each lemma in the table is the same as before.

**Why the search grows.**

1. The tactic `pact` solved each goal `!KU(~ch...)` (the attacker knows the challenge) last, like the other fresh values, and solved the goals `!KU(pk(...))` and `!KU(h(...))` at the normal rank. The attacker can always compute these values, so they never give a contradiction. Each one added a new device with new keys: 191 of 195 steps in one log solved such a goal. The search did not end. The tactics `secret` and `possess` solve the knowledge of the challenge first and the knowledge of public keys and hashes last. With them, both admission lemmas are verified: `adm_challenge_secrecy` in 41 steps (no result in 30 minutes with `pact` and `use_induction`), and `adm_possession_encryption` in 310 steps (no result in 20 minutes with `secret`).
2. In the pairing, this change is not enough. A device that receives a challenge copies it into its next message, and the helper lemma `challenge_sources` says that the attacker knew the challenge or that a session made it. A responder also makes a challenge, so the session that made the challenge can be a responder that received its own challenge from yet another session. The prover adds a chain of sessions. The lemmas `possession_*` hide `challenge_sources` for this reason. `challenge_flow_responder` needs the same: with `hide_lemma=challenge_sources` it is verified in 459 steps, and without it the prover found no result in 15 minutes.
3. A lemma for both roles doubles the search. `challenge_flow_initiator` and `challenge_flow_responder` each state the secrecy for one role. The action `Sent(d, tr, '13', '1')` or `Sent(d, tr, '13', '2')` selects the role, and the tactic `secret2` solves it first, because the action `Challenge` has two rules.
4. Each proof of the knowledge of a challenge repeats in each branch of `possession_encryption` and `challenge_secrecy`. The attacker can get a challenge from the capsules of `I2_confirm`, `R2` and `I3` (six cases), and each case needs the goals for the keys of other devices. A step takes 5 to 7 seconds with 50 to 70 open goals. The prover ended `possession_encryption` with an exhausted heap (8 GB) after 18 minutes and 208 steps.

**A helper lemma with `K` in the premise does not apply.** A lemma `[reuse]` of the form `Challenge(...) & K(ch) ==> ...` never applies to an open goal of the knowledge. A copy with the conclusion `F` did not change the proof tree. With `K` in the conclusion, `==> ... | (All #k. K(ch) @ #k ==> ...)`, the lemma applies: for `possession_encryption`, the open cases at depth 7 went from 140 to 30. At depth 9 there were 273 open cases, so the tree does not close. The two `challenge_flow_*` lemmas have no `[reuse]` in the theory, because they gave no result for the open lemmas and the attribute would change the proofs of the later lemmas.

| Lemma | Run | Attempt | Result |
| --- | --- | --- | --- |
| `possession_encryption`, `challenge_secrecy` | in person | the default order, two variants of `pact` | no result in 7 to 10 minutes (first runs) |
| `possession_encryption`, `challenge_secrecy` | in person | two orders that solve the knowledge of the challenge first | 6 GB used after 33 minutes (first runs) |
| one lemma for the two roles | in person | strong form, `use_induction`, `secret` and `secret2`, with and without `challenge_sources` | no result in 15 to 20 minutes, 4.7 to 8.7 GB |
| one lemma for the two roles | in person | weak form (the form of the `challenge_flow_*` lemmas) | no result in 15 minutes, 8.7 GB |
| `challenge_flow_initiator` | in person | one lemma for the initiator, `secret2` | verified, 68 steps, 30 s |
| `challenge_flow_responder` | in person | `secret2` or `secretR`, with or without `use_induction` | no result in 15 minutes, 6.4 to 7.8 GB |
| `challenge_flow_responder` | in person | `secretR` and `hide_lemma=challenge_sources` | verified, 459 steps, 585 s, 7.0 GB |
| `possession_encryption` | in person | `possess`, the two flow lemmas as `[reuse]` with `K` in the premise | no result in 20 minutes, 8.7 GB |
| `possession_encryption` | in person | `possess`, the two flow lemmas as `[reuse]` with `K` in the conclusion | exhausted heap (8 GB) after 18 minutes |
| `challenge_secrecy` | in person | `secret`, the two flow lemmas as `[reuse]`, with `K` in the premise or in the conclusion | no result in 17 to 20 minutes, 8.1 to 8.9 GB |
| `possession_encryption` | remote | `possess`, without helper lemmas | no result in 20 minutes, 8.7 GB |
| `challenge_secrecy` | remote | `secret`, without helper lemmas | no result in 20 minutes, 7.9 GB |
The flow lemmas show that the attacker needs the encryption key of a device or a decryption by the peer device to know a challenge. What is not proved is the last step: after the peer device decrypted the challenge, the attacker cannot get it from the echo in message 12 or 13, which is encrypted for the device that made it. The prover found no trace for this step, so no registry change follows from these results. A result needs one of these: more memory and time, a proof in the interactive mode that solves the goals by hand, or a model in which the capsule rules are smaller (for example, one rule for each message in place of one rule that receives three capsules).

### Falsified: `peer_view_agreement`

The lemma states: if an honest initiator stores a device of an honest person Q, then the user of the initiator selected Q, and the device of Q paired with the person of the initiator. The prover found a trace in 32 steps. With every key of every device secret, it finds a trace in 29 steps, so the trace does not need a leaked key.

1. Persons A and P are honest. Persons B and A1 are dishonest.
2. The phone of A shows its QR code (step 1). A1 shows a copy of this code on the phone of A1. The user of P scans the phone of A1 (step 3 of P).
3. B shows a copy of the QR code of P on the phone of B. The user of A scans the phone of B.
4. The devices of A and P complete steps 5 to 7 with each other. A stores the device of P and thinks that it is the device of B. P thinks that its new contact is A1.

B and A1 get no key and no message. The concerned rule is steps 1 and 3 of the [pairing registry](../schemas/pairing.md) with the text: "A QR code that arrives as a forwarded image does not satisfy steps 1 and 3." The screen text tells the user to scan the other phone directly. That text does not stop a dishonest person who shows the code of a third person on the phone of the dishonest person, because the user scans that phone directly. The offer carries the device name of P, so a user who compares the name on the screen with the person in front of the user can see the relay. These runs have no check by the user, so the property needs a rule in the registry. The [check of the name](../schemas/pairing.md#check-of-the-name) is this rule. In the remote run, the prover found the same trace through the scan in person. The model has no separate lemma for this relay through the verified chats.

### With the check of the name

The flag `NAMES` adds the rule of the registry: the user confirms that the name in the offer of the peer is the name of the selected person. The model assumes that the device of an honest person has a name that identifies this person. The attacker can put any name in its own offers.

| Lemma | Run | Result | Steps | Time |
| --- | --- | --- | --- | --- |
| `peer_view_agreement` | in person | verified | 68 | 33 s |
| `executable_in_person` | in person | verified | 30 | 170 s |
| `peer_view_agreement` | remote | verified | 150 | 124 s |
| `executable_in_person` | remote | verified | 30 | 419 s |
| `executable_remote` | remote | verified | 30 | 403 s |

These five results come from the model with the rules for `relationship_id` and for the device ID. `peer_view_agreement` shows that the check stops the relay. `executable_in_person` and `executable_remote` show that honest devices can still complete both pairings. The flag only removes traces, so each verified lemma of the first table that is about all traces stays verified. The properties with no result stay without a result.

The result depends on the assumption about the names. If the honest device has a generic name, or if two persons have the same name, the relay stays possible.

### The two approval keys

The flag `APPROVAL` adds the approvals after a pairing in person. A device signs with its ordinary approval key or with the biometric key of [ADR-054](../../docs/adr/0054-biometric-approval-key.md), and the contact takes the expected bundle from its own transcript.

| Lemma | Result | Steps | Time |
| --- | --- | --- | --- |
| `biometric_key_not_challenge` | verified | 79 | 41 s |
| `biometric_key_secrecy` | verified | 26 | 30 s |
| `executable_biometric` | verified | 34 | 315 s |
| `stored_biometric` | verified | 27 | 28 s |
| `executable_ordinary` | verified | 35 | 357 s |
| `approval_biometric` | verified | 50 | 32 s |
| `approval_ordinary` | verified | 22 | 25 s |

- **Biometric key.** If a contact accepts an approval with key usage 4 from an honest device, that device signed this request for this relationship with its biometric key. This also holds when the attacker has the ordinary approval key. It needs a secret management key: with that key, the attacker can pair in the name of the device and put its own biometric bundle in the offer.
- **Ordinary key.** The same statement holds for key usage 2, also when the attacker has the biometric key.
- **Together.** A signature of one key does not pass as a signature of the other key. The lemmas do not cover the replay of an approval.

### Trace against `no_unknown_key_share`

The lemma states: if honest device a stores the bundle of honest device b for a `relationship_id`, then the contact that b stores for this `relationship_id` is a. Before the rule for `relationship_id`, the lemma `relationship_id_relay` found a trace against it in 61 steps:

1. Persons A and B are honest. Person P is dishonest. No key of a device is revealed.
2. Device a of A and device b of B pair in person. b sends 13, 14 and 12, and a stores b with the `relationship_id` that a made. The attacker stops message 12 of a, so b does not store a.
3. The user of B scans the phone of P and starts a new pairing. The attacker sends to b a message 13 of a device x of P. This message has the `relationship_id` of a and b, and a key of P signs it.
4. b completes this pairing and stores x with the same `relationship_id`.

After the trace, b has the contact x for the `relationship_id` that a stored for b. When a later request of a arrives, b verifies it with the keys of x, and b rejects it. The attacker gets no key and no message of a.

The trace used two conditions: the attacker knew the `relationship_id`, and b accepted a value that an open pairing of b used. The model makes the value public; the registries send it only in capsules, so in the registries the attacker needs a leak, for example a log. The [pairing registry](../schemas/pairing.md#transcript) now has a rule against the second condition: a device keeps each `relationship_id` that it made or accepted, also after a pairing failed or ended, and a responder rejects a type 13 of an initiator with one of these values. A rule for open and stored pairings only is not sufficient, because b can delete the unfinished pairing before P sends the value. The model has the rule as the restriction `Unique_relationship_id`. The value stays public in the model, so the rule does not need a secret value.

With the rule:

- `no_unknown_key_share` is verified in the pairing in person. The proof uses two helper lemmas, `relationship_id_of_responder` and `relationship_id_of_initiator`: if a stores the bundle of honest device b, then b ran its part of the same transcript and used the `relationship_id` there. The tactic `relationship` solves the stored contacts and the uses of the `relationship_id` first. With the tactic `pact`, the prover used all of 4 GB of memory after 26 minutes without the helper lemmas. With them, the run was at the memory limit after 23 minutes, and it was stopped.
- `relationship_id_relay` is falsified: no trace exists with the rule. The relay lemmas come after `no_unknown_key_share` in the theory, so the prover can reuse it in their proofs. Before this change of order, the prover used all of 4 GB of memory after 29 minutes for `relationship_id_relay` with the rule.
- The lemma names the registered bundle of b. With the rule for the device ID, the device ID of b identifies the keys of this bundle ([Copy of a device ID](#copy-of-a-device-id)).

The remote run gives the same results: `no_unknown_key_share` is verified, and `relationship_id_relay` and `relationship_id_relay_remote` (the same trace through the remote path) are falsified. Before the rule, these three lemmas had no result in the remote run.

### Copy of a device ID

Before the rule for the device ID, the lemma `device_id_copy` found this trace in 35 steps in each pairing run:

1. Persons A and B are honest. Person Y is dishonest. No key of a device is revealed.
2. The phone of Y shows an offer with a bundle core that has the device ID of b and keys that Y holds. The device ID was a random value in the public bundle core of b, and no key bound it to the device.
3. Device a scans the phone of Y and pairs with it. a stores the device ID of b with the keys of Y. a encrypts its capsules to a key of Y, so Y knows the `relationship_id`.
4. The user of B scans the phone of Y. Y sends to b a message 13 with this `relationship_id`. b did not use this value before, so b accepts it and stores the device of Y.

a and b each store the keys of Y, and each user scanned the phone of Y, so no device has a wrong peer. But a stores the device ID of b, so a rejects a later offer of the real device b ([offer rules](../schemas/pairing.md#offer)). Thus a dishonest person could block a pairing with a device of another person.

The owner selected the rule that binds the device ID to the keys. The [key bundle registry](../schemas/key-bundle.md#device-id) now gives `device_id` as the first 32 bytes of a hash of the public keys in the core, and a verifier rejects a core with a different value. The model has the rule as the restriction `Device_id`: if a device accepts a core with the device ID of a registered device, the core has the keys of that device. Section [What the model abstracts away](#what-the-model-abstracts-away) gives the reason for a restriction in place of a hash term.

The lemma now states the copy directly: a device stores the device ID of a registered device with a bundle hash that is not the registered bundle hash. The old statement also matched the relay of the QR codes of [`peer_view_agreement`](#falsified-peer_view_agreement), in which one dishonest person shows each honest phone the code of the other phone. The new statement has no limit on the runs or on the compromise. The prover finds no trace in each pairing run. Each rule that stores a contact comes after a rule with the check, so this result shows that the restriction applies to each stored contact. Thus a device ID identifies one set of keys. In the model, a core has only the device ID and the keys, so there the premise of `no_unknown_key_share` with the registered bundle of b is equal to a premise with only the device ID of b. In the registry, the epoch, the profiles and the policy version are not in the hash, so one device ID can have more than one bundle. A core with the device ID of b must still have the keys of b, and only b can complete steps 5 to 7 with them.

### Steps 5 to 7 and the second check of the trial

The remote registry states that steps 5 to 7 replace the second pair of codes of the trial: the commitment covers the bundle hash and thus each key, and steps 5 to 7 prove the possession of these keys. In the remote run, the agreement lemmas show that the two devices agree on the transcript, which contains the two bundle hashes. `channel_binding_*` shows that the stored bundle belongs to the person of the verified chat, if that person is honest. Possession of the management key and of the approval key is verified. Possession of the encryption key has no result. Thus the model confirms the conclusion for the bundle and for the management and approval keys, but not for the encryption key. Each of these results needs the assumption on the verified chat in section [Attacker](#attacker).

## Files

| File | Content |
| --- | --- |
| [pairing.spthy](pairing.spthy) | One theory. Without flags: the pairing in person. With `-D=REMOTE`: the pairing in person and the remote path. With `-D=ADMISSION`: the device admission. `-D=NAMES` adds the check of the name to a pairing run, and `-D=APPROVAL` adds the approvals after a pairing |

## Run

The results come from Tamarin 1.12.0 and Maude 3.5.1, the release binaries for macOS arm64 from [tamarin-prover/tamarin-prover](https://github.com/tamarin-prover/tamarin-prover/releases/tag/1.12.0) and [maude-lang/Maude](https://github.com/maude-lang/Maude/releases/tag/Maude3.5.1). Tamarin finds `maude` through `PATH`.

Each result in the table comes from one run of the prover for one lemma, with a limit of 30 minutes:

```bash
tamarin-prover protocol/models/pairing.spthy -d=1 -c=20 --stop-on-trace=SEQDFS --prove=NAME +RTS -N2 -M4G -RTS
```

For the remote run, add `-D=REMOTE`. For the admission run, add `-D=ADMISSION`. For the check of the name, add `-D=NAMES` to a pairing run. For the approvals, add `-D=APPROVAL`. Without `--prove=NAME`, `--prove` proves each lemma of the run in sequence.

- `-c=20` lets the precomputation follow 20 open chains in place of 10. With 10, it stops early and keeps more cases.
- `--stop-on-trace=SEQDFS` makes the search for a trace sequential. With the default parallel search, `executable_in_person` used all of its memory; with the sequential search, the prover finds the trace in 30 steps.
- `-d=1` limits the derivation check of the wellformedness checks to 1 second. This check does not end in 60 seconds either, and the prover gives the warning "Derivation checks timed out" for each run. The derivation check is a wellformedness check of the rules, not a part of a proof. Thus the derivation check of these rules has no result.
- The `+RTS` options limit the prover to 2 threads and 4 GB of memory. `adm_possession_encryption` and `challenge_flow_responder` need more than 4 GB, thus their results come from runs with `-M8G`, like the attempts in the section [No result: what was tried](#no-result-what-was-tried). In the remote runs, `executable_in_person`, `executable_remote`, and `peer_view_agreement` without `NAMES` need more than 4 GB, thus their results come from runs with `-M10G`.

## What the model contains

- **Devices and persons.** A device has a device ID, a member reference and three key pairs: management, approval and encryption. For each pairing it also makes a biometric key pair. The restriction `Device_id` binds the device ID to the three public keys. The bundle hash covers the device ID and the three public keys. A person has any number of devices.
- **Pairing in person.** Steps 1 to 7 of the pairing registry: the two commitments `[1, code, pairing_id, offer_hash]`, the offers, the transcript with its 17 elements, and the messages 13, 14 and 12 in capsules, with the checks of the receiver. The initiator selects the policy and makes the `relationship_id`.
- **Remote pairing.** The texts with the codes 5 and 6 in the verified chat, the five files, and the label `Pact/RemotePairing/1`. A remote transcript must have the remote policy.
- **Device admission.** Steps 1 to 7 of the admission registry, the evidence and the six checks of a contact.
- **Approvals.** With `APPROVAL`, a device signs approvals with the ordinary key (key usage 2) or with a biometric key (key usage 4). The contact takes the bundle from its own transcript. The attacker selects each request and each relationship.
- **Injective agreement in two parts.** `agreement_initiator` and `agreement_responder` give the agreement on the transcript. `unique_commit_initiator` and `unique_commit_responder` give that one transcript has at most one commit on each side. Together they give injective agreement. Two smaller proofs are faster than one.
- **Helper lemmas.** `challenge_sources` states that a device receives a challenge only from the attacker or from the device that made it. Three lemmas (`*_key_secrecy`) state that a private key of a device stays secret until a reveal of that key or a corruption of the person. Three lemmas (`*_key_not_challenge`) state that a device that receives a private key as a challenge got it from the attacker, who knew the key before. Each run proves these seven lemmas, and the prover reuses them in the other proofs (`[reuse]`). Two lemmas (`challenge_flow_initiator`, `challenge_flow_responder`) state that the attacker knows a challenge of the pairing in person only after the peer device decrypted it, or with the encryption key of a device. The prover does not reuse them. Two more lemmas (`relationship_id_of_*`) state that the honest peer of a stored bundle ran its part of the same transcript and used the `relationship_id` there. The prover reuses them and `no_unknown_key_share` only in the last part of the theory. The main lemmas, except the two secrecy lemmas of the challenge, hide `challenge_sources` (`hide_lemma`): its disjunction doubles the search for each received challenge, and the three `*_key_not_challenge` lemmas give the only conclusion that these proofs need.
- **Proof order.** The tactic `pact` in the theory sets the order in which the prover solves goals. It solves disjunctions, registrations, the origin of a challenge and the knowledge of a private key first, and the knowledge of other fresh values last. The tactics `secret` and `possess` of the two admission lemmas about the challenge solve the knowledge of the challenge first and the knowledge of public keys and hashes last (see [No result: what was tried](#no-result-what-was-tried)). The tactics `secret2` and `secretR` of the two `challenge_flow_*` lemmas do the same for the initiator and for the responder. The tactic `relationship` of `no_unknown_key_share` first solves the stored contacts and the uses of the `relationship_id`, and then uses the order of `pact`. The tactic `approval` of `approval_biometric` first solves the origin of the stored key. The attribute `heuristic` of a lemma shows which tactic the lemma uses; the lemmas without it use the default order. A tactic changes only the search, not the result. With the default order, the search for the agreement lemmas did not end.
- **One device ID for each set of keys.** The restriction `Device_id` is the rule of the [key bundle](../schemas/key-bundle.md#device-id): each rule that receives a core has the action `IdCheck`, and a core with the device ID of a registered device must have the keys of that device.
- **One use of each `relationship_id`.** The restriction `Unique_relationship_id` is the rule of the [pairing transcript](../schemas/pairing.md#transcript): a device makes a `relationship_id` as initiator, or accepts it as responder, at most once, also after a pairing failed or ended. The rule `R2` also rejects the value of 32 zero bytes.
- **Signed objects.** Each message is a `ToBeSigned` with the label, the message type, the key usage, the signing bundle hash, the sender, the recipient, the relationship and the body, as [CRYPTOGRAPHY.md §7.1](../../docs/CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object) gives it. Type 14 uses the approval key with key usage 3.

## Attacker

The attacker controls the network, each "any" carrier of the registries and the file chat of the remote path. At any time it can learn one private key of a device (management, approval, encryption or, in the run `APPROVAL`, biometric), or take control of a person. A dishonest person shows any QR code, writes any text in its verified chats, and has the keys of its devices.

The two authentic channels are assumptions:

- **Scan in person.** Only the phone of a person shows the QR code of that person. The code is public. The user scans the phone directly. A forwarded image is out of the model, as the registry tells the user.
- **Verified chat.** A text from person A to person B arrives only from A, and the attacker reads it. The user confirms that the text came from the verified chat with that person (section "Verified chat" of `protocol/schemas/remote-pairing.md`). Without this confirmation, the attacker who reads file 1 can make a valid commitment with matching files, and no lemma holds.

A lemma that names a device or a person as honest excludes a compromise of it at any time. The model does not claim forward secrecy.

## What the model abstracts away

- **Cryptography is perfect.** The model is symbolic. A hash has no collision, a signature cannot be forged without the private key, and encryption hides the plaintext from a party without the private key.
- **The biometric bundle always exists.** Each honest device puts a biometric bundle in each offer, so the value null never occurs in an honest offer. The receiver keeps only its hash and does not check that its keys are different from the other keys. The rules of the remote pairing for a change of the bundle are not in the model; tests of the Rust code cover them.
- **An approval is one hash.** The body of the response is the hash of the relationship and the request. The biometric key signs for each relationship, also for one that does not store it, so the attacker is stronger than in the registry. The model does not say how a phone protects the key.
- **Composite signatures.** P-256 and ML-DSA-87 are one signature. The model cannot show the value of the second algorithm, and an attack on one algorithm is out of the model.
- **Capsules.** HPKE Base with X-Wing is public-key encryption of the plaintext, the route of the header (the associated data) and the `info` with the bundle hash of the recipient. The capsule ID is not in the model. HPKE Base does not authenticate the sender, and the model does not either.
- **Encoding.** Each CBOR item is a tuple. The model assumes the deterministic encoding and the second encoding check: one message has one term, and two different items never have the same bytes.
- **The device ID as a restriction.** The registry makes the device ID a hash of the public keys. A hash has no collision in the model, so the restriction `Device_id` gives the same result for each registered device. For a device ID that no device registered, the restriction permits any keys, so the attacker is stronger than in the registry. A first model made the device ID the hash term of the three keys. With it, `adm_contact_endorser`, `peer_view_agreement` of the remote run and `executable_in_person` of the remote run with the flag `NAMES` used all of 4 GB of memory, three times each, also with a lower priority for the knowledge of a device ID. With the restriction, the device ID stays a fresh value, and these three lemmas have the results of the model before the rule.
- **Typed 32-byte values.** A rule that decrypts a challenge or a `relationship_id` accepts only an atomic value, and a policy is a public value. The registries give these fields exactly 32 bytes, so a hash, a key or a pair cannot take their place. Without this typing, Tamarin has incomplete sources for the values that a device decrypts and sends again.
- **The transcript in type 13.** The body carries `relationship_id` and the transcript hash in place of the transcript bytes. The receiver compares the same values: it builds the other elements from the label of its path, its own copies of the offers, which are public, and the policy in the body. A hash has no collision in the model, so a signature over the hash is equal to a signature over the bytes. This keeps the search of the prover small.
- **`relationship_id` is public.** The initiator also sends it without encryption. The registries do not make it a secret. This makes the attacker stronger, so a lemma that holds in the model also holds with a secret `relationship_id`. Thus `no_unknown_key_share` does not need a secret value.
- **Public values read again.** A rule that puts a value from an offer, a QR code or the admission into a capsule (route, member, `pairing_id`, admission ID, name) also reads that value from the network. These values are always public, so the rule runs in the same traces. Without this, and without `challenge_sources`, Tamarin must consider that the value in the capsule is a private key, and the search does not end.
- **Fields without a security function in the model.** `protocol_version`, `signature_profile_id`, the trust head, the content of the identity state and of the identity policy, the key versions, the device epoch, the trusted confirmation key, the supported profiles and the evidence binding of the pairing messages. `agreed_protocol_profiles` is a constant. The identity state of an admission is the hash of the member and the bundle hash of the admitting device.
- **Policies.** A relationship policy is an opaque value. The check of the remote policy is a restriction on the constant `RemotePolicy`.
- **One identity for each device.** Each device starts with its own member reference. The model does one admission into the identity of the admitting device, and does not use the new member reference after the admission.
- **The contact of an admission** knows the admitting device and its management key from an earlier pairing. The rule `Contact_knows` gives this knowledge directly.
- **State rules.** The model does not have the resend of stored bytes, the end after 24 hours, the rejection of a device ID or route that a device already stores, the actions for existing contacts ("Add a device", "Replace the contact", "Change the relationship"), the wait of 24 hours, rules 6 and 7 of the commitment text, the constant-time comparison and the deletion of the pending challenge. A session uses its challenge once, because its state fact is linear.
- **Order.** In person, the initiator sends 13 and 14 together, as in file 3 of the remote path. The registry permits this order.
- **Files and texts.** The file `kind`, the file wrapper and the base64url text are not in the model. They prove nothing.
- **The user.** The user reviews the policy, the names and the permissions. The model has no check by the user, except the scan, the source of the text and, with the flag `NAMES`, the name of the peer.
- **Separate runs for pairing and admission.** No run has the rules of both, so the prover does not look for a confusion between a pairing message and an admission message. The two bodies of type 13 and type 12 have a different structure, and a typed value cannot take the place of a tuple, so a term of one protocol does not match a pattern of the other.
- **The variant with four prompts** of [decision 5](../../docs/adr/0049-protocol-freeze.md#decisions) is not in the model.
