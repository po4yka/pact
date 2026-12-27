<!-- SPDX-License-Identifier: MPL-2.0 -->

# ApprovalRequest: candidate field registry

This is a candidate. Stage A freezes the field registry ([ARCHITECTURE.md §18.1](../../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol)). Until then, these keys and values MUST NOT be used to exchange production approvals. The fields are the fields of [ARCHITECTURE.md §7.2](../../docs/ARCHITECTURE.md#72-request) and [§7.3](../../docs/ARCHITECTURE.md#73-intent-example). The keys are numbered from 1 in that order. `crates/pact-protocol/src/request.rs` implements this schema.

This schema is the payload of the signed request. It is the plaintext after capsule decryption and after the verification of both signatures ([CRYPTOGRAPHY.md §7.1](../../docs/CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object)). The parser does not decrypt and does not verify signatures.

## Encoding rules

- The encoding is the deterministic CBOR of [CRYPTOGRAPHY.md §5.1](../../docs/CRYPTOGRAPHY.md#51-deterministic-serialization).
- Each map has exactly the keys of its table, in ascending order. Each field is required. A missing key, an unknown key, or a key out of order is a rejection.
- An integer has the shortest form. A byte string has exactly the given length.
- After the decode, the parser encodes the value again. The two byte sequences MUST be equal.
- The total size of the request is at most 60,558 bytes. This is the largest body that fits in the signed object ([signed object registry](signed-object.md)). The encoded structured intent is at most 16 KiB ([CRYPTOGRAPHY.md §5.3](../../docs/CRYPTOGRAPHY.md#53-limits-of-the-first-version)). The parser checks the total size before it decodes. The schema bounds each text field, so a valid structured intent is at most about 8.3 KiB.
- `payee_name` and `purpose` are critical text: at most 4 KiB, with a visible character, and without a control character, a separator, an invisible character, or a code point without an assigned character. `currency` and `account` have their own rules in the tables below ([ARCHITECTURE.md §15.5](../../docs/ARCHITECTURE.md#155-ui-model)).

## ApprovalRequest

| Key | Field | Type | Rule |
| ---: | --- | --- | --- |
| 1 | `protocol_version` | unsigned integer | Exactly 1 |
| 2 | `request_id` | 32 bytes | `RequestId` |
| 3 | `challenge` | 32 bytes | `Challenge` |
| 4 | `initiator_device_id` | 32 bytes | `DeviceId` |
| 5 | `initiator_device_epoch` | unsigned integer | `DeviceEpoch` |
| 6 | `intended_responder` | 32 bytes | `MemberReference` of the addressee |
| 7 | `permitted_responder_set_hash` | 64 bytes | SHA-512 hash. The [content](trust.md#responder-set) is the hash of the responder set |
| 8 | `relationship_id` | 32 bytes | `RelationshipId` |
| 9 | `intent_type` | unsigned integer | A value of the intent type table |
| 10 | `intent_schema_version` | unsigned integer | Exactly 1 |
| 11 | `structured_intent` | map | The map of the intent type |
| 12 | `allowed_decisions` | array of unsigned integers | 1 or 2 values of the decision table, in strictly ascending order |
| 13 | `issued_at_utc` | unsigned integer | Seconds since the Unix epoch |
| 14 | `expires_at_utc` | unsigned integer | Seconds since the Unix epoch, later than `issued_at_utc` |
| 15 | `freshness_policy_id` | unsigned integer | A value of the freshness table |
| 16 | `request_policy_version` | unsigned integer | `PolicyVersion` |
| 17 | `request_policy_hash` | 64 bytes | SHA-512 hash |
| 18 | `required_signature_profile` | unsigned integer | Exactly 1, `Pact-Sign-1` |
| 19 | `required_encryption_profile` | unsigned integer | Exactly 2, `Pact-Seal-2` |

The parser checks the deadline only against `issued_at_utc`. The check of freshness against the clock and the policy is a later step of [ARCHITECTURE.md §7.6](../../docs/ARCHITECTURE.md#76-approval-algorithm).

## Value tables

Intent type. Values 1 to 6 are in the order of [ARCHITECTURE.md §7.1](../../docs/ARCHITECTURE.md#71-roles-and-semantics). The values from 7 are from [ADR-053](../../docs/adr/0053-new-request-types.md#proposed-types):

| Value | Intent type | Parser |
| ---: | --- | --- |
| 1 | `contact_check` | Supported |
| 2 | `claim_confirmation` | Supported |
| 3 | `action_approval` | Supported |
| 4 | `device_admission` | Supported |
| 5 | `device_revocation` | Supported |
| 6 | `recovery_approval` | Rejected: not implemented |
| 7 | `call_check` | Supported |
| 8 | `details_confirmation` | Supported |
| 9 | `payment_opinion` | Supported |

Decision: 1 is `approve`, 2 is `decline`.

Freshness policy ([ARCHITECTURE.md §9.3](../../docs/ARCHITECTURE.md#93-time-and-freshness)): 1 is interactive, 2 is deferred. In the [trial applications](../../docs/adr/0045-device-continuity.md#deferred-checks-and-claims), a contact check or payment claim can use the 24-hour option. The default is five minutes. Family actions and device proposals always use the interactive option. A `call_check` also is interactive only: the decoder rejects a `call_check` with the deferred option. A `details_confirmation` and a `payment_opinion` can use either option.

Profile: 1 is `Pact-Sign-1`, 2 is `Pact-Seal-2`, 3 is `Pact-Vault-1`, in the order of `ProfileId::ALL`. A request can require only the profiles of the table above.

An integer that is not in a table is malformed input. An intent type that is in the table but not implemented is an unsupported capability.

## Structured intent

`contact_check` has an empty map.

`claim_confirmation`:

| Key | Field | Type | Rule |
| ---: | --- | --- | --- |
| 1 | `speaker` | 32 bytes | `MemberReference`. It MUST be equal to `intended_responder` |
| 2 | `statement` | unsigned integer | Exactly 1: "I requested this transfer". The UI makes the sentence; the request carries no statement text |
| 3 | `payer` | 32 bytes | `MemberReference` of the request initiator |
| 4 | `amount_minor` | unsigned integer | The amount in minor units. It is not 0 |
| 5 | `currency` | text | An alphabetic ISO 4217 code of the formatting rules, with a minor unit |
| 6 | `beneficiary` | map | The beneficiary map |
| 7 | `purpose` | text | Critical text |
| 8 | `formatting_rules` | unsigned integer | Exactly 1, the rules of version 1 ([DESIGN.md §6.1](../../docs/DESIGN.md#61-languages-and-formats)) |

`formatting_rules` is not in the example of [ARCHITECTURE.md §7.3](../../docs/ARCHITECTURE.md#73-intent-example), so it has the last key. [CRYPTOGRAPHY.md §5.2](../../docs/CRYPTOGRAPHY.md#52-text-and-money) requires the version of the rules with each amount.

Beneficiary:

| Key | Field | Type | Rule |
| ---: | --- | --- | --- |
| 1 | `kind` | unsigned integer | Exactly 1, a bank account |
| 2 | `account` | text | 1 to 34 ASCII letters and digits |
| 3 | `display_name` | text | Critical text |

### Payment entry in the trial applications

The user enters the amount in major units. Use ASCII digits and one optional decimal separator (a full stop or a comma). The integer part has at least one digit. Only the integer part `0` can start with zero. A separator requires at least one digit after it. The fraction can have at most the number of digits that the currency permits. Pact rejects a sign, grouping, spaces, exponents, zero, and values above the maximum unsigned 64-bit count of minor units. Pact converts the digits to minor units with integer arithmetic. It never rounds.

The user enters the account without spaces. Rust checks the draft before a signature prompt. The preview and the review use the same [formatting rules](../../docs/DESIGN.md#61-languages-and-formats). The account appears in groups of four characters. The name, account case, and purpose stay unchanged. Both devices check that the payer is the member who signed the request. A confirmation records that the responder requested this transfer. It does not execute the transfer.

### Action approval

The requester asks for consent to do one action. Use the interactive profile for each action and device proposal. The time of the action is a term of the proposal. It does not change the five-minute response deadline. Pact does not execute the action.

| Key | Field | Type | Rule |
| ---: | --- | --- | --- |
| 1 | `kind` | unsigned integer | 1 to collect a child, 2 to hand over keys |
| 2 | `subject` | text | The name of the child to collect or the person who receives the keys |
| 3 | `place` | text | The location of the action |
| 4 | `at_utc` | text | UTC minute in the exact ASCII format `YYYY-MM-DD HH:MM`, Gregorian years 1970 through 9999, hours 00 through 23, minutes 00 through 59 |

Both labels are critical text. Each must have at most 128 UTF-8 bytes and no initial or final whitespace. Only the application supplies the action text.

### Device admission and revocation proposals

The intent type specifies the change. Both proposals use this map.

| Key | Field | Type | Rule |
| ---: | --- | --- | --- |
| 1 | `device` | 32 bytes | Nonzero device identifier |
| 2 | `bundle` | 64 bytes | Nonzero hash of the device key bundle |

The requester selects an active paired device. The requester and the responder see the full identifier and bundle hash. The responder must compare the target with independent information. A signature records consent to the proposal only. It cannot add a pin, change trust, or replace a signed management event. The [device link](../../docs/adr/0041-verified-device-links.md) and [revocation](../../docs/adr/0039-persistent-requests.md) procedures still apply. Recovery approval requires a separate specification.

### Call check

The requester asks: are you in a call of this kind with me? An approval means "I am in a call of this kind with the requester". It does not identify the person in the call, because a relayed call gives the same answer. A message is not a channel: the requester can read a message hours after it was sent.

| Key | Field | Type | Rule |
| ---: | --- | --- | --- |
| 1 | `channel` | unsigned integer | 1 for a voice call, 2 for a video call |

### Details confirmation

The requester asks: is this your number or account? An approval means "This number or account is mine". It changes no contact and saves no value, and a transfer to the account still needs its own payment request. Email addresses and messenger names are not included: they need rules for characters that look the same and for the name of the service.

| Key | Field | Type | Rule |
| ---: | --- | --- | --- |
| 1 | `kind` | unsigned integer | 1 for a phone number, 2 for a bank account |
| 2 | `value` | text | Kind 1: `+` and 1 to 15 ASCII digits, and the first digit is not 0. Kind 2: 1 to 34 ASCII letters and digits, as `account` of the beneficiary |

### Payment opinion

The requester asks a person who is not the one that asks for the money: do you object to this transfer? An approval means "I read these terms and do not object to this transfer". It is an opinion. It gives no permission, it does not show that the request for money is real, and the requester makes the decision. A screen MUST show it as neutral, not as a success. A decline advises against the transfer and does not prove fraud. The application tells the user to select a different person, but Pact cannot check this, because `claimed_requester` is text.

| Key | Field | Type | Rule |
| ---: | --- | --- | --- |
| 1 | `amount_minor` | unsigned integer | As in `claim_confirmation` |
| 2 | `currency` | text | As in `claim_confirmation` |
| 3 | `beneficiary` | map | The beneficiary map |
| 4 | `purpose` | text | Critical text |
| 5 | `claimed_requester` | text | Who asks for the money, in the words of the requester. Critical text of at most 128 UTF-8 bytes without initial or final whitespace |
| 6 | `formatting_rules` | unsigned integer | Exactly 1 |
