<!-- SPDX-License-Identifier: MPL-2.0 -->

# Tamarin model of pairing and admission

This folder has the Tamarin model of the [pairing registry](../schemas/pairing.md) and the [admission registry](../schemas/admission.md) that [ADR-049](../../docs/adr/0049-protocol-freeze.md#work-that-a-decision-does-not-replace) makes a condition of the freeze. The theory has three runs. Without a flag it is the pairing in person. With the flag `REMOTE`, it adds the [draft registry of the remote pairing](../schemas/remote-pairing.md) (row 9 of [ADR-053](../../docs/adr/0053-new-request-types.md#remote-pairing-in-version-1)). With the flag `ADMISSION`, it is the device admission. The flag `NAMES` adds the [check of the name](../schemas/pairing.md#check-of-the-name) to a pairing run. The flag `APPROVAL` adds the approvals after a pairing with the two approval bundles of [ADR-054](../../docs/adr/0054-biometric-approval-key.md).

The model is a candidate, like the registries. A change of a registry needs a change of the model and a new run of each lemma.

## Results

The table has one result of the prover for each lemma of each run, 78 results in total: 71 verified and 7 falsified. The limits are 30 minutes and a Haskell heap of 4 GB for each lemma. The column "Memory" gives the largest resident memory of the process, which can be more than the heap limit. It also gives another heap limit if the run needed one. For a lemma that states that a trace exists, "verified" means that the prover found the trace, and "falsified" means that no trace exists. The 7 falsified results are `peer_view_agreement` in two runs, which is an attack, the three lemmas that look for the relay of `relationship_id` and find no trace with the rule, and `device_id_copy` in two runs, which finds no copy of a device ID with the rule of the key bundle. The computer had a high load from other programs, so the times are not benchmark values. Section [Run](#run) gives the command. The approvals have [their own table](#the-two-approval-keys). These 78 results are without the check of the name. [Another table](#with-the-check-of-the-name) has the results with it.

The model has the rule for `relationship_id` (restriction `Unique_relationship_id`) and the rule for the device ID (restriction `Device_id`). Each result in the three tables comes from one version of the theory, of 1 January 2027. In this version, each verdict is the same as before for the lemmas that had a result.

| Lemma | Run | Result | Steps | Time | Memory |
| --- | --- | --- | --- | --- | --- |
| `challenge_sources` | in person | verified | 26 | 16 s | 1.5 GB |
| `management_key_secrecy` | in person | verified | 19 | 18 s | 1.9 GB |
| `approval_key_secrecy` | in person | verified | 19 | 15 s | 1.9 GB |
| `encryption_key_secrecy` | in person | verified | 19 | 16 s | 1.8 GB |
| `management_key_not_challenge` | in person | verified | 11 | 12 s | 1.5 GB |
| `approval_key_not_challenge` | in person | verified | 11 | 12 s | 1.5 GB |
| `encryption_key_not_challenge` | in person | verified | 11 | 11 s | 1.5 GB |
| `executable_in_person` | in person | verified | 30 | 161 s | 3.9 GB |
| `channel_binding_initiator` | in person | verified | 10 | 12 s | 1.5 GB |
| `channel_binding_responder` | in person | verified | 4 | 15 s | 1.5 GB |
| `agreement_initiator` | in person | verified | 40 | 27 s | 2.3 GB |
| `agreement_responder` | in person | verified | 30 | 22 s | 2.2 GB |
| `unique_commit_initiator` | in person | verified | 64 | 19 s | 2.0 GB |
| `unique_commit_responder` | in person | verified | 24 | 15 s | 1.5 GB |
| `possession_management` | in person | verified | 140 | 64 s | 3.5 GB |
| `possession_approval` | in person | verified | 150 | 84 s | 3.5 GB |
| `echo_origin` | in person | verified | 44 | 18 s | 1.9 GB |
| `challenge_needs_echo` | in person | verified | 71 | 30 s | 2.3 GB |
| `challenge_needs_key` | in person | verified | 224 | 74 s | 3.1 GB |
| `encryption_key_known` | in person | verified | 9 | 17 s | 1.8 GB |
| `possession_encryption` | in person | verified | 87 | 22 s | 2.3 GB |
| `challenge_secrecy` | in person | verified | 38 | 13 s | 1.5 GB |
| `no_reflection` | in person | verified | 46 | 16 s | 1.8 GB |
| `device_id_copy` | in person | falsified (no trace) | 9 | 12 s | 1.3 GB |
| `peer_view_agreement` | in person | falsified (trace found) | 32 | 182 s | 4.1 GB |
| `relationship_id_of_responder` | in person | verified | 41 | 27 s | 2.3 GB |
| `relationship_id_of_initiator` | in person | verified | 31 | 24 s | 2.2 GB |
| `no_unknown_key_share` | in person | verified | 283 | 60 s | 2.8 GB |
| `relationship_id_relay` | in person | falsified (no trace) | 84 | 17 s | 2.2 GB |
| `challenge_sources` | remote | verified | 44 | 28 s | 2.8 GB |
| `management_key_secrecy` | remote | verified | 34 | 30 s | 3.4 GB |
| `approval_key_secrecy` | remote | verified | 34 | 30 s | 3.4 GB |
| `encryption_key_secrecy` | remote | verified | 34 | 29 s | 3.4 GB |
| `management_key_not_challenge` | remote | verified | 16 | 22 s | 2.6 GB |
| `approval_key_not_challenge` | remote | verified | 16 | 23 s | 2.8 GB |
| `encryption_key_not_challenge` | remote | verified | 16 | 22 s | 2.6 GB |
| `executable_in_person` | remote | verified | 30 | 321 s | 7.9 GB (limit 10 GB) |
| `executable_remote` | remote | verified | 30 | 327 s | 7.5 GB (limit 10 GB) |
| `channel_binding_initiator` | remote | verified | 16 | 20 s | 2.6 GB |
| `channel_binding_responder` | remote | verified | 6 | 22 s | 2.6 GB |
| `agreement_initiator` | remote | verified | 108 | 108 s | 3.6 GB |
| `agreement_responder` | remote | verified | 78 | 78 s | 3.5 GB |
| `unique_commit_initiator` | remote | verified | 112 | 37 s | 3.5 GB |
| `unique_commit_responder` | remote | verified | 44 | 24 s | 3.4 GB |
| `possession_management` | remote | verified | 372 | 410 s | 4.6 GB |
| `possession_approval` | remote | verified | 396 | 517 s | 4.9 GB |
| `echo_origin` | remote | verified | 80 | 34 s | 3.5 GB |
| `challenge_needs_echo` | remote | verified | 131 | 72 s | 3.6 GB |
| `challenge_needs_key` | remote | verified | 414 | 162 s | 4.0 GB |
| `encryption_key_known` | remote | verified | 14 | 28 s | 3.4 GB |
| `possession_encryption` | remote | verified | 220 | 60 s | 3.5 GB |
| `challenge_secrecy` | remote | verified | 64 | 24 s | 2.8 GB |
| `no_reflection` | remote | verified | 80 | 29 s | 3.3 GB |
| `device_id_copy` | remote | falsified (no trace) | 14 | 22 s | 2.4 GB |
| `peer_view_agreement` | remote | falsified (trace found) | 32 | 419 s | 8.6 GB (limit 10 GB) |
| `path_agreement` | remote | verified | 186 | 167 s | 4.4 GB |
| `relationship_id_of_responder` | remote | verified | 109 | 101 s | 3.5 GB |
| `relationship_id_of_initiator` | remote | verified | 79 | 71 s | 3.5 GB |
| `no_unknown_key_share` | remote | verified | 435 | 167 s | 3.6 GB |
| `relationship_id_relay` | remote | falsified (no trace) | 84 | 28 s | 3.3 GB |
| `relationship_id_relay_remote` | remote | falsified (no trace) | 45 | 26 s | 2.7 GB |
| `challenge_sources` | admission | verified | 10 | 17 s | 1.7 GB |
| `management_key_secrecy` | admission | verified | 10 | 20 s | 2.0 GB |
| `approval_key_secrecy` | admission | verified | 10 | 21 s | 2.0 GB |
| `encryption_key_secrecy` | admission | verified | 10 | 21 s | 2.1 GB |
| `management_key_not_challenge` | admission | verified | 3 | 18 s | 1.7 GB |
| `approval_key_not_challenge` | admission | verified | 3 | 18 s | 1.7 GB |
| `encryption_key_not_challenge` | admission | verified | 3 | 17 s | 1.7 GB |
| `executable_admission` | admission | verified | 34 | 183 s | 3.5 GB |
| `adm_scan_binding` | admission | verified | 4 | 17 s | 1.7 GB |
| `adm_agreement_admitting` | admission | verified | 52 | 40 s | 2.5 GB |
| `adm_agreement_new` | admission | verified | 20 | 31 s | 2.2 GB |
| `adm_possession_management` | admission | verified | 52 | 58 s | 2.5 GB |
| `adm_possession_approval` | admission | verified | 28 | 30 s | 2.3 GB |
| `adm_possession_encryption` | admission | verified | 310 | 225 s | 6.8 GB (limit 8 GB) |
| `adm_challenge_secrecy` | admission | verified | 41 | 34 s | 2.2 GB |
| `adm_contact_endorser` | admission | verified | 241 | 310 s | 4.7 GB |
| `adm_contact_new_keys` | admission | verified | 164 | 178 s | 4.5 GB |

### What the results show

- **The model runs.** The three executability lemmas are verified: without a compromise, the honest devices complete the pairing in person, the remote pairing and the admission, and a contact accepts the admission. Thus the verified lemmas are not true only because a rule cannot run. `executable_admission` permits one run of each step of the admission. This is a stronger claim, and it stops the search from adding new runs.
- **Pairing in person.** The scan binds the stored bundle to the person that the user selected, if that person is honest (`channel_binding_*`). Each side agrees on the transcript with the honest device of the stored bundle, and the agreement is injective (`agreement_*`, `unique_commit_*`). Steps 5 to 7 prove the possession of the management key, the approval key and the encryption key (`possession_*`). A device never accepts a message that it signed itself (`no_reflection`).
- **Remote pairing.** The attacker controls the file chat, and reads the verified chat but cannot change it. The same lemmas are verified as in person. `path_agreement` is verified: the honest peer signed type 13 over the same transcript, and the first element of the transcript is the label of the path. Thus a remote pairing cannot pass as a pairing in person, and a pairing in person cannot pass as a remote pairing (row 9 of ADR-053).
- **Admission.** The scan binds the new bundle to the person of the admitting device (`adm_scan_binding`). The two devices agree on the admission hash and the permissions (`adm_agreement_*`). The new device proves the possession of its management key, approval key and encryption key (`adm_possession_*`), and the challenge stays secret until the admitting device publishes the evidence (`adm_challenge_secrecy`). A contact that accepts the evidence knows that the honest admitting device endorsed this admission and that the new device signed types 14 and 12 (`adm_contact_endorser`, `adm_contact_new_keys`).
- **Unknown key share.** Before the rule for `relationship_id`, `relationship_id_relay` found a trace in which an honest device stores a dishonest device with the `relationship_id` of another pairing. With the rule, this trace does not exist, and `no_unknown_key_share` is verified in both pairing runs: if an honest device stores the bundle of an honest device, that device stores the first device for the same `relationship_id`. Section [Trace against `no_unknown_key_share`](#trace-against-no_unknown_key_share) gives the trace and the rule.
- **Copy of a device ID.** Before the rule for the device ID, `device_id_copy` found a trace in which a dishonest person puts the device ID of another device in its own bundle, and thus blocks a later pairing with the real device. The [key bundle registry](../schemas/key-bundle.md#device-id) now makes the device ID a hash of the public keys. With this rule, no trace exists in each pairing run, and a device ID identifies one set of keys. Section [Copy of a device ID](#copy-of-a-device-id) gives the trace and the rule.
- **Encryption key and challenge.** `possession_encryption` and `challenge_secrecy` are verified in both pairing runs. If a device accepts the proof of an honest peer with a secret encryption key, the peer device decrypted the challenge before, also when the attacker has the management key of the peer. The attacker never learns a challenge between two honest devices with secret encryption keys. Section [Proof of the encryption key and the challenge](#proof-of-the-encryption-key-and-the-challenge) gives the structure of the proof.

### Proof of the encryption key and the challenge

`possession_encryption` and `challenge_secrecy` had no result in the two pairing runs before this structure, also with 8 GB and other goal orders. Their statements did not change. These three changes in the last part of the theory gave the results. No run measured each change alone.

1. **The echo.** A device sends a received challenge back in message 12, encrypted for the key that it stored for the peer. The old proofs did not connect this key to the device that made the challenge, so the prover added one more session for each echo. The labels `Made` and `Echo` name the two encryption keys of a session. `echo_origin` is about an echo of a challenge that the attacker knows: the echo goes to the key of the device that made the challenge, or the attacker knew the challenge before the echo. The signed message 13 contains the hash of the transcript with the two bundle hashes, which fix the keys.
2. **`K` and `KU`.** A lemma `[reuse]` with `K(x)` in the premise does not apply to an open goal `!KU(x)` of the prover. The earlier helper lemmas had this form, and also `encryption_key_secrecy`. The helper lemmas of this part use `KU`. `encryption_key_known` is `encryption_key_secrecy` with `KU`.
3. **Keys in place of devices.** The earlier helper lemmas named a registered peer device and one role, with the compromise in the conclusion. The two invariants name only keys: the attacker knows a challenge only if it has the key of the peer, or if the peer sent the challenge back (`challenge_needs_echo`) and the attacker has the key of the device that made it (`challenge_needs_key`). They are true for both roles, for dishonest persons and for revealed keys. The prover proves them with induction.

Both main lemmas also use `encryption_key_known`. `challenge_secrecy` follows from `challenge_needs_key`, because both keys are secret. `possession_encryption` follows from `challenge_needs_echo`: the peer key is secret, so the peer device opened the capsule before the echo. `challenge_needs_echo` also replaces the earlier lemmas `challenge_flow_initiator` and `challenge_flow_responder`, which stated this for a registered peer device in the pairing in person. They follow from it and `encryption_key_known` by an argument on the rules, not by a run of the prover: `Echo` and `Decrypted` are in the same rules. The theory does not have them any more.

The labels do not change the protocol. No premise, conclusion or restriction uses them, so the rules permit the same runs as before.

### Falsified: `peer_view_agreement`

The lemma states: if an honest initiator stores a device of an honest person Q, then the user of the initiator selected Q, and the device of Q paired with the person of the initiator. The prover found a trace in 32 steps. With every key of every device secret, it finds a trace in 29 steps, so the trace does not need a leaked key.

1. Persons A and P are honest. Persons B and A1 are dishonest.
2. The phone of A shows its QR code (step 1). A1 shows a copy of this code on the phone of A1. The user of P scans the phone of A1 (step 3 of P).
3. B shows a copy of the QR code of P on the phone of B. The user of A scans the phone of B.
4. The devices of A and P complete steps 5 to 7 with each other. A stores the device of P and thinks that it is the device of B. P thinks that its new contact is A1.

B and A1 get no key and no message. The concerned rule is steps 1 and 3 of the [pairing registry](../schemas/pairing.md) with the text: "A QR code that arrives as a forwarded image does not satisfy steps 1 and 3." The screen text tells the user to scan the other phone directly. That text does not stop a dishonest person who shows the code of a third person on the phone of the dishonest person, because the user scans that phone directly. The offer carries the device name of P, so a user who compares the name on the screen with the person in front of the user can see the relay. These runs have no check by the user, so the property needs a rule in the registry. The [check of the name](../schemas/pairing.md#check-of-the-name) is this rule. In the remote run, the prover found the same trace through the scan in person. The model has no separate lemma for this relay through the verified chats.

### With the check of the name

The flag `NAMES` adds the rule of the registry: the user confirms that the name in the offer of the peer is the name of the selected person. The model assumes that the device of an honest person has a name that identifies this person. The attacker can put any name in its own offers.

| Lemma | Run | Result | Steps | Time | Memory |
| --- | --- | --- | --- | --- | --- |
| `peer_view_agreement` | in person | verified | 68 | 34 s | 2.6 GB |
| `executable_in_person` | in person | verified | 30 | 165 s | 4.0 GB |
| `peer_view_agreement` | remote | verified | 150 | 152 s | 3.8 GB |
| `executable_in_person` | remote | verified | 30 | 334 s | 8.7 GB (limit 10 GB) |
| `executable_remote` | remote | verified | 30 | 341 s | 8.7 GB (limit 10 GB) |

These five results come from the model with the rules for `relationship_id` and for the device ID. `peer_view_agreement` shows that the check stops the relay. `executable_in_person` and `executable_remote` show that honest devices can still complete both pairings. The flag only removes traces, so each verified lemma of the first table that is about all traces stays verified.

The result depends on the assumption about the names. If the honest device has a generic name, or if two persons have the same name, the relay stays possible.

### The two approval keys

The flag `APPROVAL` adds the approvals after a pairing in person. A device signs with its ordinary approval key or with the biometric key of [ADR-054](../../docs/adr/0054-biometric-approval-key.md), and the contact takes the expected bundle from its own transcript.

The flag adds rules, so the results without it do not apply here. The prover also ran the lemmas that these proofs can reuse with `-D=APPROVAL`: `challenge_sources`, `*_key_secrecy`, `*_key_not_challenge`, `relationship_id_of_*` and `no_unknown_key_share`. It ran the four helper lemmas of the challenge, `possession_encryption` and `challenge_secrecy` with the flag too. All 16 are verified, with the same steps as in person, in at most 53 s and 3.1 GB. The table has only the lemmas about the approvals.

| Lemma | Result | Steps | Time | Memory |
| --- | --- | --- | --- | --- |
| `biometric_key_not_challenge` | verified | 79 | 21 s | 2.0 GB |
| `biometric_key_secrecy` | verified | 26 | 22 s | 2.1 GB |
| `executable_biometric` | verified | 34 | 220 s | 4.3 GB |
| `stored_biometric` | verified | 27 | 15 s | 1.5 GB |
| `executable_ordinary` | verified | 35 | 254 s | 4.4 GB |
| `approval_biometric` | verified | 50 | 36 s | 2.2 GB |
| `approval_ordinary` | verified | 22 | 19 s | 2.0 GB |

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

The remote registry states that steps 5 to 7 replace the second pair of codes of the trial: the commitment covers the bundle hash and thus each key, and steps 5 to 7 prove the possession of the management key, the approval key and the encryption key. No step proves the possession of a biometric key. In the remote run, the agreement lemmas show that the two devices agree on the transcript, which contains the two bundle hashes. `channel_binding_*` shows that the stored bundle belongs to the person of the verified chat, if that person is honest. Possession of the management key, of the approval key and of the encryption key is verified. Thus the model confirms the conclusion for the bundle and for the three keys. Each of these results needs the assumption on the verified chat in section [Attacker](#attacker).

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
- The `+RTS` options limit the prover to 2 threads and a heap of 4 GB. The column "Memory" of the tables gives the largest resident memory of the process. A row with another limit in this column comes from a run with `-M8G` or `-M10G` in place of `-M4G`.

## What the model contains

- **Devices and persons.** A device has a device ID, a member reference and three key pairs: management, approval and encryption. For each pairing it also makes a biometric key pair. The restriction `Device_id` binds the device ID to the three public keys. The bundle hash covers the device ID and the three public keys. A person has any number of devices.
- **Pairing in person.** Steps 1 to 7 of the pairing registry: the two commitments `[1, code, pairing_id, offer_hash]`, the offers, the transcript with its 17 elements, and the messages 13, 14 and 12 in capsules, with the checks of the receiver. The initiator selects the policy and makes the `relationship_id`.
- **Remote pairing.** The texts with the codes 5 and 6 in the verified chat, the five files, and the label `Pact/RemotePairing/1`. A remote transcript must have the remote policy.
- **Device admission.** Steps 1 to 7 of the admission registry, the evidence and the six checks of a contact.
- **Approvals.** With `APPROVAL`, a device signs approvals with the ordinary key (key usage 2) or with a biometric key (key usage 4). The contact takes the bundle from its own transcript. The attacker selects each request and each relationship.
- **Injective agreement in two parts.** `agreement_initiator` and `agreement_responder` give the agreement on the transcript. `unique_commit_initiator` and `unique_commit_responder` give that one transcript has at most one commit on each side. Together they give injective agreement. Two smaller proofs are faster than one.
- **Helper lemmas.** `challenge_sources` states that a device receives a challenge only from the attacker or from the device that made it. Three lemmas (`*_key_secrecy`) state that a private key of a device stays secret until a reveal of that key or a corruption of the person. Three lemmas (`*_key_not_challenge`) state that a device that receives a private key as a challenge got it from the attacker, who knew the key before. Each run proves these seven lemmas, and the prover reuses them in the other proofs (`[reuse]`). Two more lemmas (`relationship_id_of_*`) state that the honest peer of a stored bundle ran its part of the same transcript and used the `relationship_id` there. The prover reuses them and `no_unknown_key_share` only in the later parts of the theory, about the `relationship_id` and the approvals. The lemmas about the challenge hide them, except `encryption_key_known`. Four lemmas (`echo_origin`, `challenge_needs_echo`, `challenge_needs_key`, `encryption_key_known`) are for the [proof of the encryption key and the challenge](#proof-of-the-encryption-key-and-the-challenge). They are in the last part of the theory, so they do not change another proof. Most of the main lemmas hide `challenge_sources` (`hide_lemma`): its disjunction doubles the search for each received challenge, and the three `*_key_not_challenge` lemmas give the only conclusion that these proofs need.
- **Proof order.** The tactic `pact` in the theory sets the order in which the prover solves goals. It solves disjunctions, registrations, the origin of a challenge and the knowledge of a private key first, and the knowledge of other fresh values last. The tactics `secret` and `possess` of the two admission lemmas about the challenge solve the knowledge of the challenge first and the knowledge of public keys and hashes last. The attacker can always compute a public key or a hash, so this knowledge never gives a contradiction, and each such goal adds a new device. The tactic `invariant` first solves the session that made a challenge or sent it back. The tactic `echo` first solves the device that sent the challenge back and the knowledge of a private key, then the state of a device and the capsule of type 12. The tactic `relationship` of `no_unknown_key_share` first solves the stored contacts and the uses of the `relationship_id`, and then uses the order of `pact`. The tactic `approval` of `approval_biometric` first solves the origin of the stored key. The attribute `heuristic` of a lemma shows which tactic the lemma uses; the lemmas without it use the default order. A tactic changes only the search, not the result. With the default order, the search for the agreement lemmas did not end.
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
- **State rules.** The model does not have the resend of stored bytes, the end after 24 hours, the rejection of a device ID or route that a device already stores, the rejection of a used `pairing_id`, the actions for existing contacts ("Add a device", "Replace the contact", "Change the relationship"), the wait of 24 hours, rules 6 and 7 of the commitment text, the constant-time comparison and the deletion of the pending challenge. A session uses its challenge once, because its state fact is linear.
- **Order.** In person, the initiator sends 13 and 14 together, as in file 3 of the remote path. The registry permits this order.
- **Files and texts.** The file `kind`, the file wrapper and the encoding of the commitment as text are not in the model. They prove nothing.
- **The user.** The user reviews the policy, the names and the permissions. The model has no check by the user, except the scan, the source of the text and, with the flag `NAMES`, the name of the peer.
- **Separate runs for pairing and admission.** No run has the rules of both, so the prover does not look for a confusion between a pairing message and an admission message. The two bodies of type 13 and type 12 have a different structure, and a typed value cannot take the place of a tuple, so a term of one protocol does not match a pattern of the other.
- **The variant with four prompts** of [decision 5](../../docs/adr/0049-protocol-freeze.md#decisions) is not in the model.
