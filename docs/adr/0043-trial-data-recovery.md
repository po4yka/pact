<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-043: Restore data under a new identity

- Status: Candidate for the trial builds of [ADR-039](0039-persistent-requests.md).
- Date: 2026-12-19
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Export

Use the [archive envelope](../VAULT-AND-ARCHIVE.md#archive-envelope) with key mode 1. Ask for confirmation before export. Show the 32-byte recovery key as 64 lower-case hexadecimal digits. Save only the encrypted file. Keep the key separate. Anyone with both can read the history after local deletion. Password mode requires separate device measurements.

Keep the key in a Rust secret buffer until the client reads it once. Reject the read after lock. Show the key only in a protected view. Exclude it from diagnostic output. The clients cannot guarantee that they erase all copies of a platform string.

The plaintext is an array of 1 to 4,096 maps of the form `{0: class, 1: id, 2: value}`. Each identifier has 32 bytes. The pair of class and identifier must be unique. Flags are unsigned 0 or 1. The closed value schemas below are smaller than the 256 KiB item limit.

| Class | Identifier | Value |
| --- | --- | --- |
| 1 | All zero bytes | One-element array with the haptic feedback preference |
| 2 | Historical device ID | Device name and revocation flag in an array |
| 3 | Random record ID | Array with the historical device ID, incoming flag, original UTC time in milliseconds, outcome, intent code and terms |
| 5 | Exporting device ID | Public card of the exporting phone as a byte string, up to 8 KiB. Use it only for [guided replacement](0045-device-continuity.md). |

The outcome codes 0 through 5 mean approved, declined, cancelled, expired, revoked and invalid. The intent codes in the journal and archive are 0 for a contact check or a block, 1 for a payment claim, 2 for a family action, 3 for device admission and 4 for device revocation. Codes 0 and 1 preserve the previous payment flag. The terms array is empty after removal and for code 0. For code 1 it can contain the five validated payment fields in journal order. For codes 2 through 4 it can contain one [structured intent map](../../protocol/schemas/approval-request.md#action-approval) of the corresponding type. Earlier trial builds reject records with the new codes. A historical proposal gives no authority to change a device. Remove terms when the original time is unknown, in the future or at least 90 days old. Check on export, import and subsequent access. Re-export preserves the original time.

Never copy a private key, authorization token, pending request, route, replay index, signed self-revocation or raw journal into an archive. The trial has no class 4 event that can be verified independently after recovery. A [device endorsement](0041-verified-device-links.md) requires independently pinned cards. Exclude those events and reject unsupported classes on import. Fail before publication if the limits would omit records.

## Import

Use the dedicated picker on an installation with no trial identity. Check framing, version, algorithm and key mode before the key prompt. Authenticate the complete file before decoding records. Reject extra fields, unknown outcomes, invalid intent terms and history without a contact. Do not stage plaintext on disk.

Create a fresh local card. Commit the card and the historical records together using the authenticated compare-and-swap of the trial journal. Its 4 MiB limit also applies after import. Reopen after an uncertain write. The production SQLite manifest and migration checks in [the vault design](../VAULT-AND-ARCHIVE.md#complete-import-or-no-change) remain release requirements.

Keep the restored data separate from active contacts. Apply the feedback preference only at the user's request. Pair again in person with each contact. If you pair with a previously blocked device, keep the historical revocation flag on re-export. This flag does not control the new pairing. Deleting the restored copy does not change current pairings or recall exported files.

## Device acceptance

Transfer an archive in both directions across platforms. Compare names, fingerprints, history, terms and settings. Check a wrong key, a truncated file, lock and full storage during import. Reopen the app after each attempt. Verify that there is either a complete import or no change, that the old phone cannot sign as the new one and that the new phone cannot receive the old phone's requests.

## Upgrade from production labels

Before 23 December 2026, the trial signed under production labels ([decision 1](0049-protocol-freeze.md#decisions)). A journal from such a build has a layout version from 1 through 7. The current versions are the same layouts plus 32.

When the application opens an old journal, it makes a new local card with the same device name, the same platform keys and a device ID from those keys. The old contacts and decisions become restored data, and a pending request becomes cancelled. A blocked device stays blocked: its card stays in the journal, so its keys cannot pair again. The first transaction commits the result over the old bytes with the usual compare-and-swap. If that write fails, the old journal stays and the next start tries again. If the records do not fit the limits, the upgrade drops the oldest decisions.

The upgrade does not keep active contacts, the signed evidence of a block, the guide for a lost phone, device links, permissions, routes, the replay index, the trust circle or local contact names. Pair again in person with each contact that you did not block. An old paper or file copy of a self-revocation does not verify any more: make a new copy. A copy from a lost phone cannot be made again. Thus the check of an old revocation file also fails for an archive from an earlier build. Ask each contact to block the lost phone.

### Upgrade from an earlier pairing

Until 24 December 2026, two people compared two codes. A contact from such a build has no proof of possession for its management keys and no accepted relationship policy. The owner decided on that day to pair again with each contact and not to convert these contacts. Thus a journal with trial labels and the old pairing has the same upgrade as a journal with production labels.

| Journal version | Labels | Pairing |
| --- | --- | --- |
| 1 through 7 | Production | Two compared codes |
| 9 through 15 | Trial | Two compared codes |
| 17 through 24 | Trial | The [sequence of the pairing registry](0038-candidate-decisions-and-trial-path.md#pairing-sequence) |
| 25 through 32 | Trial | The same sequence, with the biometric bundles of [ADR-054](0054-biometric-approval-key.md) in the transcript |

Each version is the layout number from 1 through 7, plus 0, 8, 16 or 24. Layout 8 occurs only plus 16 or 24, as versions 24 and 32. The upgrade from these two versions also keeps the used `relationship_id` values, because a device must [refuse them for ever](../../protocol/schemas/pairing.md#transcript).

### Upgrade from a random device ID

Until 2 January 2027, the trial took the device ID from the CSPRNG. The application shows this ID as the fingerprint of the device, so a person could put the ID of another device on a card with other keys, and the two fingerprints were equal. Now the ID comes from the [signing keys of the card](../../protocol/schemas/key-bundle.md#difference-from-the-trial), and a card with a different ID is rejected. A journal with version 32 or lower has the upgrade of this section: each phone gets a new fingerprint, and people pair again. A blocked device stays blocked and gets the ID of its keys.

A build before this change and a build after it cannot pair. An archive from an earlier build keeps its contacts and decisions with the old fingerprints, but gives no guide for a lost phone. Thus one device can occur two times in the restored data, with its old and its new fingerprint. Nobody checked an old fingerprint against the keys. An emergency copy from an earlier build is rejected: make a new one.
