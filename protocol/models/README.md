<!-- SPDX-License-Identifier: MPL-2.0 -->

# Tamarin model of pairing and admission

This folder has the Tamarin model of the [pairing registry](../schemas/pairing.md) and the [admission registry](../schemas/admission.md) that [ADR-049](../../docs/adr/0049-protocol-freeze.md#work-that-a-decision-does-not-replace) makes a condition of the freeze. The theory has three runs. Without a flag it is the pairing in person. With the flag `REMOTE`, it adds the [draft registry of the remote pairing](../schemas/remote-pairing.md) (row 9 of [ADR-053](../../docs/adr/0053-new-request-types.md#remote-pairing-in-version-1)). With the flag `ADMISSION`, it is the device admission. The flag `NAMES` adds the [check of the name](../schemas/pairing.md#check-of-the-name) to a pairing run.

The model is a candidate, like the registries. A change of a registry needs a change of the model and a new run of each lemma. For example, [ADR-054](../../docs/adr/0054-biometric-approval-key.md) adds a biometric bundle hash to the offer and two elements to each transcript; the model does not have them yet.

## Results

The table has one result of the prover for each lemma of each run, 64 results in total: 52 verified, 2 falsified (one lemma in two runs), and 10 with no result in the limits (30 minutes and 4 GB of memory for each lemma). For a lemma that states that a trace exists, "verified" means that the prover found the trace. "No result" is not a proof and not an attack. The computer had a high load from other programs, so the times are not benchmark values. Section [Run](#run) gives the command. These 64 results are without the check of the name. [Another table](#with-the-check-of-the-name) has the results with it.

| Lemma | Run | Result | Steps | Time |
| --- | --- | --- | --- | --- |
| `challenge_sources` | in person | verified | 26 | 30 s |
| `management_key_secrecy` | in person | verified | 19 | 27 s |
| `approval_key_secrecy` | in person | verified | 19 | 22 s |
| `encryption_key_secrecy` | in person | verified | 19 | 16 s |
| `management_key_not_challenge` | in person | verified | 11 | 15 s |
| `approval_key_not_challenge` | in person | verified | 11 | 13 s |
| `encryption_key_not_challenge` | in person | verified | 11 | 16 s |
| `executable_in_person` | in person | verified | 28 | 184 s |
| `channel_binding_initiator` | in person | verified | 10 | 13 s |
| `channel_binding_responder` | in person | verified | 4 | 16 s |
| `agreement_initiator` | in person | verified | 40 | 22 s |
| `agreement_responder` | in person | verified | 30 | 18 s |
| `unique_commit_initiator` | in person | verified | 64 | 17 s |
| `unique_commit_responder` | in person | verified | 24 | 13 s |
| `possession_management` | in person | verified | 140 | 57 s |
| `possession_approval` | in person | verified | 150 | 59 s |
| `possession_encryption` | in person | no result: 4 GB memory limit |  | 723 s |
| `challenge_secrecy` | in person | no result: 4 GB memory limit |  | 1177 s |
| `no_reflection` | in person | verified | 142 | 23 s |
| `no_unknown_key_share` | in person | no result: 4 GB memory limit |  | 878 s |
| `relationship_id_relay` | in person | verified (trace found) | 61 | 778 s |
| `peer_view_agreement` | in person | falsified (trace found) | 30 | 122 s |
| `challenge_sources` | remote | verified | 44 | 23 s |
| `management_key_secrecy` | remote | verified | 34 | 25 s |
| `approval_key_secrecy` | remote | verified | 34 | 26 s |
| `encryption_key_secrecy` | remote | verified | 34 | 27 s |
| `management_key_not_challenge` | remote | verified | 16 | 22 s |
| `approval_key_not_challenge` | remote | verified | 16 | 21 s |
| `encryption_key_not_challenge` | remote | verified | 16 | 20 s |
| `executable_in_person` | remote | verified | 28 | 669 s |
| `executable_remote` | remote | verified | 28 | 794 s |
| `channel_binding_initiator` | remote | verified | 16 | 20 s |
| `channel_binding_responder` | remote | verified | 6 | 20 s |
| `agreement_initiator` | remote | verified | 108 | 75 s |
| `agreement_responder` | remote | verified | 78 | 60 s |
| `unique_commit_initiator` | remote | verified | 112 | 38 s |
| `unique_commit_responder` | remote | verified | 44 | 25 s |
| `possession_management` | remote | verified | 372 | 564 s |
| `possession_approval` | remote | verified | 396 | 603 s |
| `possession_encryption` | remote | no result: 4 GB memory limit |  | 942 s |
| `challenge_secrecy` | remote | no result in 30 min |  | 1800 s |
| `no_reflection` | remote | verified | 272 | 39 s |
| `no_unknown_key_share` | remote | no result: 4 GB memory limit |  | 1293 s |
| `relationship_id_relay` | remote | no result: 4 GB memory limit |  | 1010 s |
| `peer_view_agreement` | remote | falsified (trace found) | 30 | 1083 s |
| `path_agreement` | remote | verified | 186 | 181 s |
| `relationship_id_relay_remote` | remote | no result: 4 GB memory limit |  | 990 s |
| `challenge_sources` | admission | verified | 10 | 23 s |
| `management_key_secrecy` | admission | verified | 10 | 28 s |
| `approval_key_secrecy` | admission | verified | 10 | 30 s |
| `encryption_key_secrecy` | admission | verified | 10 | 29 s |
| `management_key_not_challenge` | admission | verified | 3 | 26 s |
| `approval_key_not_challenge` | admission | verified | 3 | 21 s |
| `encryption_key_not_challenge` | admission | verified | 3 | 21 s |
| `executable_admission` | admission | verified | 34 | 196 s |
| `adm_scan_binding` | admission | verified | 4 | 40 s |
| `adm_agreement_admitting` | admission | verified | 52 | 92 s |
| `adm_agreement_new` | admission | verified | 20 | 60 s |
| `adm_possession_management` | admission | verified | 52 | 77 s |
| `adm_possession_approval` | admission | verified | 28 | 59 s |
| `adm_possession_encryption` | admission | no result: 4 GB memory limit |  | 1172 s |
| `adm_challenge_secrecy` | admission | no result: 4 GB memory limit |  | 1699 s |
| `adm_contact_endorser` | admission | verified | 241 | 671 s |
| `adm_contact_new_keys` | admission | verified | 164 | 513 s |

### What the results show

- **The model runs.** The three executability lemmas are verified: without a compromise, the honest devices complete the pairing in person, the remote pairing and the admission, and a contact accepts the admission. Thus the verified lemmas are not true only because a rule cannot run. `executable_admission` permits one run of each step of the admission. This is a stronger claim, and it stops the search from adding new runs.
- **Pairing in person.** The scan binds the stored bundle to the person that the user selected, if that person is honest (`channel_binding_*`). Each side agrees on the transcript with the honest device of the stored bundle, and the agreement is injective (`agreement_*`, `unique_commit_*`). Steps 5 to 7 prove the possession of the management key and of the approval key (`possession_management`, `possession_approval`). A device never accepts a message that it signed itself (`no_reflection`).
- **Remote pairing.** The attacker controls the file chat, and reads the verified chat but cannot change it. The same lemmas are verified as in person. `path_agreement` is verified: the honest peer signed type 13 over the same transcript, and the first element of the transcript is the label of the path. Thus a remote pairing cannot pass as a pairing in person, and a pairing in person cannot pass as a remote pairing (row 9 of ADR-053).
- **Admission.** The scan binds the new bundle to the person of the admitting device (`adm_scan_binding`). The two devices agree on the admission hash and the permissions (`adm_agreement_*`). The new device proves the possession of its management key and approval key (`adm_possession_management`, `adm_possession_approval`). A contact that accepts the evidence knows that the honest admitting device endorsed this admission and that the new device signed types 14 and 12 (`adm_contact_endorser`, `adm_contact_new_keys`).
- **Unknown key share.** `relationship_id_relay` found a trace in which an honest device stores a dishonest device with the `relationship_id` of another pairing. Thus `no_unknown_key_share` is false in the pairing in person. Section [Trace against `no_unknown_key_share`](#trace-against-no_unknown_key_share) gives the trace and the conditions.
- **No result.** The prover found no result for the possession of the encryption key and the secrecy of the challenge in each run, for `no_unknown_key_share` in the pairing runs, and for the two relay lemmas in the remote run. For `possession_encryption` and `challenge_secrecy` of the pairing in person, three other orders of the goals (the default order and two variants of the tactic) also gave no result in 7 to 10 minutes. Two orders that solve the knowledge of the challenge first used all of 6 GB of memory after 33 minutes. These properties are not proved.

### Falsified: `peer_view_agreement`

The lemma states: if an honest initiator stores a device of an honest person Q, then the user of the initiator selected Q, and the device of Q paired with the person of the initiator. The prover found a trace in 30 steps. With every key of every device secret, it finds a trace in 29 steps, so the trace does not need a leaked key.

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
| `executable_in_person` | in person | verified | 28 | 115 s |
| `peer_view_agreement` | remote | verified | 150 | 92 s |
| `executable_in_person` | remote | verified | 28 | 410 s |
| `executable_remote` | remote | verified | 28 | 405 s |

`peer_view_agreement` shows that the check stops the relay. `executable_in_person` and `executable_remote` show that honest devices can still complete both pairings. The flag only removes traces, so each verified lemma of the first table that is about all traces stays verified. The properties with no result stay without a result.

The result depends on the assumption about the names. If the honest device has a generic name, or if two persons have the same name, the relay stays possible.

### Trace against `no_unknown_key_share`

The lemma states: if honest device a stores honest device b for a `relationship_id`, then the contact that b stores for this `relationship_id` is a. The prover has no result for this lemma. The lemma `relationship_id_relay` states that a trace exists that does not satisfy `no_unknown_key_share`. The prover found this trace in 61 steps:

1. Persons A and B are honest. Person P is dishonest. No key of a device is revealed.
2. Device a of A and device b of B pair in person. b sends 13, 14 and 12, and a stores b with the `relationship_id` that a made. The attacker stops message 12 of a, so b does not store a.
3. The user of B scans the phone of P and starts a new pairing. The attacker sends to b a message 13 of a device x of P. This message has the `relationship_id` of a and b, and a key of P signs it.
4. b completes this pairing and stores x with the same `relationship_id`.

The trace needs two conditions:

- **The attacker knows the `relationship_id`.** The model makes it public, because the registries do not make it a secret (section [What the model abstracts away](#what-the-model-abstracts-away)). The registries send the value only in capsules, so the attacker must get it from a leak, for example a log.
- **b accepts a `relationship_id` that an open pairing of b uses.** The [pairing registry](../schemas/pairing.md) rejects a `relationship_id` that a device "already stores for a contact", and b did not store a. [Additional decision 1 of ADR-049](../../docs/adr/0049-protocol-freeze.md#additional-decisions) states that pairing refuses a second use of a `relationship_id`, but the registry does not state this rule for an open pairing.

After the trace, b has the contact x for the `relationship_id` that a stored for b. When a later request of a arrives, b verifies it with the keys of x, and b rejects it. The attacker gets no key and no message of a. The property needs one of two rules in the registry: the `relationship_id` is a secret, or a device rejects a `relationship_id` that one of its open or stored pairings uses. A copy of the model with the second rule gave no result for `no_unknown_key_share` in 25 minutes, so the model does not show that this rule is sufficient.

In the remote run, the prover found no result for the same trace and for the trace through the remote path (`relationship_id_relay_remote`).

### Steps 5 to 7 and the second check of the trial

The remote registry states that steps 5 to 7 replace the second pair of codes of the trial: the commitment covers the bundle hash and thus each key, and steps 5 to 7 prove the possession of these keys. In the remote run, the agreement lemmas show that the two devices agree on the transcript, which contains the two bundle hashes. `channel_binding_*` shows that the stored bundle belongs to the person of the verified chat, if that person is honest. Possession of the management key and of the approval key is verified. Possession of the encryption key has no result. Thus the model confirms the conclusion for the bundle and for the management and approval keys, but not for the encryption key. Each of these results needs the assumption on the verified chat in section [Attacker](#attacker).

## Files

| File | Content |
| --- | --- |
| [pairing.spthy](pairing.spthy) | One theory. Without flags: the pairing in person. With `-D=REMOTE`: the pairing in person and the remote path. With `-D=ADMISSION`: the device admission. `-D=NAMES` adds the check of the name to a pairing run |

## Run

The results come from Tamarin 1.12.0 and Maude 3.5.1, the release binaries for macOS arm64 from [tamarin-prover/tamarin-prover](https://github.com/tamarin-prover/tamarin-prover/releases/tag/1.12.0) and [maude-lang/Maude](https://github.com/maude-lang/Maude/releases/tag/Maude3.5.1). Tamarin finds `maude` through `PATH`.

Each result in the table comes from one run of the prover for one lemma, with a limit of 30 minutes:

```bash
tamarin-prover protocol/models/pairing.spthy -d=1 -c=20 --stop-on-trace=SEQDFS --prove=NAME +RTS -N2 -M4G -RTS
```

For the remote run, add `-D=REMOTE`. For the admission run, add `-D=ADMISSION`. For the check of the name, add `-D=NAMES` to a pairing run. Without `--prove=NAME`, `--prove` proves each lemma of the run in sequence.

- `-c=20` lets the precomputation follow 20 open chains in place of 10. With 10, it stops early and keeps more cases.
- `--stop-on-trace=SEQDFS` makes the search for a trace sequential. With the default parallel search, `executable_in_person` used all of its memory; with the sequential search, the prover finds the trace in 28 steps.
- `-d=1` limits the derivation check of the wellformedness checks to 1 second. This check does not end in 60 seconds either, and the prover gives the warning "Derivation checks timed out" for each run. The derivation check is a wellformedness check of the rules, not a part of a proof. Thus the derivation check of these rules has no result.
- The `+RTS` options limit the prover to 2 threads and 4 GB of memory.

## What the model contains

- **Devices and persons.** A device has a device ID, a member reference and three key pairs: management, approval and encryption. The bundle hash covers the device ID and the three public keys. A person has any number of devices.
- **Pairing in person.** Steps 1 to 7 of the pairing registry: the two commitments `[1, code, pairing_id, offer_hash]`, the offers, the transcript with its 15 elements, and the messages 13, 14 and 12 in capsules, with the checks of the receiver. The initiator selects the policy and makes the `relationship_id`.
- **Remote pairing.** The texts with the codes 5 and 6 in the verified chat, the five files, and the label `Pact/RemotePairing/1`. A remote transcript must have the remote policy.
- **Device admission.** Steps 1 to 7 of the admission registry, the evidence and the six checks of a contact.
- **Injective agreement in two parts.** `agreement_initiator` and `agreement_responder` give the agreement on the transcript. `unique_commit_initiator` and `unique_commit_responder` give that one transcript has at most one commit on each side. Together they give injective agreement. Two smaller proofs are faster than one.
- **Helper lemmas.** `challenge_sources` states that a device receives a challenge only from the attacker or from the device that made it. Three lemmas (`*_key_secrecy`) state that a private key of a device stays secret until a reveal of that key or a corruption of the person. Three lemmas (`*_key_not_challenge`) state that a device that receives a private key as a challenge got it from the attacker, who knew the key before. Each run proves these seven lemmas, and the prover reuses them in the other proofs (`[reuse]`). The main lemmas, except the two secrecy lemmas of the challenge, hide `challenge_sources` (`hide_lemma`): its disjunction doubles the search for each received challenge, and the three `*_key_not_challenge` lemmas give the only conclusion that these proofs need.
- **Proof order.** The tactic `pact` in the theory sets the order in which the prover solves goals. It solves disjunctions, registrations, the origin of a challenge and the knowledge of a private key first, and the knowledge of other fresh values last. The attribute `heuristic` of a lemma shows if the lemma uses this tactic; the lemmas without it use the default order. A tactic changes only the search, not the result. With the default order, the search for the agreement lemmas did not end.
- **Signed objects.** Each message is a `ToBeSigned` with the label, the message type, the key usage, the signing bundle hash, the sender, the recipient, the relationship and the body, as [CRYPTOGRAPHY.md §7.1](../../docs/CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object) gives it. Type 14 uses the approval key with key usage 3.

## Attacker

The attacker controls the network, each "any" carrier of the registries and the file chat of the remote path. At any time it can learn one private key of a device (management, approval or encryption), or take control of a person. A dishonest person shows any QR code, writes any text in its verified chats, and has the keys of its devices.

The two authentic channels are assumptions:

- **Scan in person.** Only the phone of a person shows the QR code of that person. The code is public. The user scans the phone directly. A forwarded image is out of the model, as the registry tells the user.
- **Verified chat.** A text from person A to person B arrives only from A, and the attacker reads it. The user confirms that the text came from the verified chat with that person (section "Verified chat" of `protocol/schemas/remote-pairing.md`). Without this confirmation, the attacker who reads file 1 can make a valid commitment with matching files, and no lemma holds.

A lemma that names a device or a person as honest excludes a compromise of it at any time. The model does not claim forward secrecy.

## What the model abstracts away

- **Cryptography is perfect.** The model is symbolic. A hash has no collision, a signature cannot be forged without the private key, and encryption hides the plaintext from a party without the private key.
- **Composite signatures.** P-256 and ML-DSA-87 are one signature. The model cannot show the value of the second algorithm, and an attack on one algorithm is out of the model.
- **Capsules.** HPKE Base with X-Wing is public-key encryption of the plaintext, the route of the header (the associated data) and the `info` with the bundle hash of the recipient. The capsule ID is not in the model. HPKE Base does not authenticate the sender, and the model does not either.
- **Encoding.** Each CBOR item is a tuple. The model assumes the deterministic encoding and the second encoding check: one message has one term, and two different items never have the same bytes.
- **Typed 32-byte values.** A rule that decrypts a challenge or a `relationship_id` accepts only an atomic value, and a policy is a public value. The registries give these fields exactly 32 bytes, so a hash, a key or a pair cannot take their place. Without this typing, Tamarin has incomplete sources for the values that a device decrypts and sends again.
- **The transcript in type 13.** The body carries `relationship_id` and the transcript hash in place of the transcript bytes. The receiver compares the same values: it builds the other elements from the label of its path, its own copies of the offers, which are public, and the policy in the body. A hash has no collision in the model, so a signature over the hash is equal to a signature over the bytes. This keeps the search of the prover small.
- **`relationship_id` is public.** The initiator also sends it without encryption. The registries do not make it a secret. This makes the attacker stronger, so a lemma that holds in the model also holds with a secret `relationship_id`. The trace of `relationship_id_relay` uses this knowledge.
- **Public values read again.** A rule that puts a value from an offer, a QR code or the admission into a capsule (route, member, `pairing_id`, admission ID, name) also reads that value from the network. These values are always public, so the rule runs in the same traces. Without this, and without `challenge_sources`, Tamarin must consider that the value in the capsule is a private key, and the search does not end.
- **Fields without a security function in the model.** `protocol_version`, `signature_profile_id`, the trust head, the content of the identity state and of the identity policy, the key versions, the device epoch, the trusted confirmation key, the supported profiles and the evidence binding of the pairing messages. `agreed_protocol_profiles` is a constant. The identity state of an admission is the hash of the member and the bundle hash of the admitting device.
- **Policies.** A relationship policy is an opaque value. The check of the remote policy is a restriction on the constant `RemotePolicy`.
- **One identity for each device.** Each device starts with its own member reference. The model does one admission into the identity of the admitting device, and does not use the new member reference after the admission.
- **The contact of an admission** knows the admitting device and its management key from an earlier pairing. The rule `Contact_knows` gives this knowledge directly.
- **State rules.** The model does not have the resend of stored bytes, the end after 24 hours, the rejection of a device ID, route or `relationship_id` that a device already stores, the actions for existing contacts ("Add a device", "Replace the contact", "Change the relationship"), the wait of 24 hours, rules 6 and 7 of the commitment text, the constant-time comparison and the deletion of the pending challenge. A session uses its challenge once, because its state fact is linear.
- **Order.** In person, the initiator sends 13 and 14 together, as in file 3 of the remote path. The registry permits this order.
- **Files and texts.** The file `kind`, the file wrapper and the base64url text are not in the model. They prove nothing.
- **The user.** The user reviews the policy, the names and the permissions. The model has no check by the user, except the scan, the source of the text and, with the flag `NAMES`, the name of the peer.
- **Separate runs for pairing and admission.** No run has the rules of both, so the prover does not look for a confusion between a pairing message and an admission message. The two bodies of type 13 and type 12 have a different structure, and a typed value cannot take the place of a tuple, so a term of one protocol does not match a pattern of the other.
- **The variant with four prompts** of [decision 5](../../docs/adr/0049-protocol-freeze.md#decisions) is not in the model.
