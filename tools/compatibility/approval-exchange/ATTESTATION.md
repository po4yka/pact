<!-- SPDX-License-Identifier: MPL-2.0 -->

# Android Protected Confirmation in Stage B

The proof is optional. Use Android as the responder and iOS as the verifier to test it. If registration or proof verification fails, the exchange cannot report a trusted display result. The two approval signatures are required in either case.

## Independent inputs

Use a trusted development host. Check the test APK with `apksigner verify --print-certs`. Pin the SHA-256 digest of its signing certificate on the verifier. Never take this digest, a trust root or revocation data from the peer or a response. A debug signing certificate identifies the test signer. It does not certify the code of the APK.

Obtain the [Google status list](https://android.googleapis.com/attestation/status) over authenticated HTTPS. Do not follow redirects. This request discloses the host network address to Google. The body is unsigned. The test depends on the host, its clock and the integrity of the transfer to the verifier.

The iOS trust input `apk` contains the 32 digest bytes. The input `status` contains an unsigned 8-byte big-endian Unix time followed by the complete UTF-8 JSON body. The maximum body size is 2 MiB. The host must account for the HTTP date, age and cache lifetime. Set the timestamp so that adding 86,400 seconds gives a deadline no later than the HTTP expiry. Do not reset it when you copy a file.

At registration and response acceptance, Rust rejects a future timestamp or an age of 86,400 seconds or more. Time since import includes elapsed time on the device. A wall clock earlier than the import time fails the check. Rust rejects an empty list, ambiguous serials and any listed serial in the chain, including the root. It checks each certificate's validity period. If the inputs expire, start a new session with fresh data.

## Registration

1. Compare the complete first pairing code in person. It binds both device cards and their fresh nonces.
2. Android creates a separate confirmation key. The challenge is the 32-byte nonce from the verifier's card. The encrypted introduction carries the public key and its certificate chain.
3. Rust verifies the chain and the challenge on the contact device. The leaf key must equal the key in the introduction.
4. Compare the complete second code in person. It binds both introductions to the two cards. A different device, key or enrollment requires a new pairing.

The chain must contain 2 to 8 DER certificates in leaf-to-root order. Each certificate is at most 8192 bytes. Rust uses WebPKI to verify the path signatures and constraints. It requires the exact SHA-256 fingerprint of one of the two [Google root certificates](https://android.googleapis.com/attestation/root) pinned in [the verifier](src/attestation.rs). A new root or a renewed root certificate needs a new pin. There is no exception for expired factory certificates.

Only the leaf can carry a key attestation. A provisioning extension, if present, must be on its immediate issuer. The attestation and key must report the same TEE or StrongBox security level. Hardware must enforce key generation, EC P-256, signing with SHA-256 only and `trustedConfirmationReq` (tag 508). The bootloader must be locked and the boot state verified. The software application identity must name only `dev.po4yka.pact.exchange`, version code 1, and the pinned APK signer. Unknown authorization tags fail the check.

## Scope

Registration attests the confirmation key and device state at key generation. It does not attest the two approval keys or current device state. Rust also checks the signature of the original Android system CBOR, the visible text, the decision and the request binding. The display proof is classical evidence.

The path tests generate a signed chain under a test issuer. The public verifier rejects that root. A host test cannot establish that a phone displayed the prompt or used a hardware key. This requires a supported physical Android device and a second device to check its proof.

See Google's [key verification rules](https://developer.android.com/privacy-and-security/security-key-attestation), the [KeyMint extension schema](https://source.android.com/docs/security/features/keystore/attestation) and the [Protected Confirmation procedure](https://developer.android.com/privacy-and-security/security-android-protected-confirmation).
