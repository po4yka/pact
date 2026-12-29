<!-- SPDX-License-Identifier: MPL-2.0 -->

# Approval response

This is a candidate schema. Use message type 2 and key usage 2 or 4 of the [signed object](signed-object.md). The sender is the responder device. The recipient member comes from the pin of the initiating device. The relationship is the one in the request. Use the current responder signing bundle and trust head.

Key usage 4 is an approval with the [biometric bundle](key-bundle.md#biometric-bundle) that the pairing stored for the responder device. The verifier MUST reject it if the relationship has no biometric bundle, and MUST reject a decline with it. Without a stored biometric bundle, or for a decline, the only value is 2. When a biometric bundle is stored, an approval with key usage 2 is valid, and the [result](../../docs/ARCHITECTURE.md#165-clear-results) says that the biometric key was not used, unless the contact ended this expectation.

The body is a deterministic CBOR map. Require all 13 keys, in this order.

| Key | Value |
| ---: | --- |
| 1 | Protocol version 1 |
| 2 | Request ID, 32 bytes |
| 3 | Request challenge, 32 bytes |
| 4 | SHA-512 of the exact request signing input, 64 bytes |
| 5 | Initiator device ID, 32 bytes |
| 6 | Initiator epoch, unsigned integer |
| 7 | Responder device ID, 32 bytes |
| 8 | Responder epoch, unsigned integer |
| 9 | Relationship ID, 32 bytes |
| 10 | Decision, 1 for approve or 2 for decline |
| 11 | Request policy hash, 64 bytes |
| 12 | Responder policy version, unsigned integer |
| 13 | SHA-512 of the canonical proof, 64 bytes, or null |

Key 13 and the signed evidence binding MUST be identical. If both are null, the signed payload MUST omit evidence. Otherwise, require the exact proof in field 3 of the [signed payload](../../docs/CAPSULE-FORMAT.md#encoding). The verifier reconstructs each permitted signing input from the original request, local pins and evidence. Require a byte match and both signatures. A different trust head or responder policy requires fresh local pins.

## Android proof v1

The separate [Stage B test applications](../../tools/compatibility/approval-exchange/ATTESTATION.md) can use this proof. The [main trial exchange](../../crates/pact-trial/src/pair.rs) has no confirmation key.

The proof is the canonical array `[system, signature]`. Both values are byte strings. The first holds the original Android CBOR. The second holds the DER ECDSA P-256 signature with SHA-256. The evidence cannot supply a different verification key or trust anchor.

The `extra` byte string in the system map holds a canonical array of four fields.

1. ASCII byte string `Pact/ProtectedConfirmation/1`.
2. The exact 64 bytes of key 4.
3. The exact 32 bytes of key 3.
4. The unsigned decision in key 10.

A Stage B contact check displays `Confirm test contact check from device ` or `Decline test contact check from device ` followed by all 64 lowercase hexadecimal digits of key 5. The verifier computes both fields locally. Reject a different text, including a shortened identity. No other intent has a trusted prompt in this candidate.
