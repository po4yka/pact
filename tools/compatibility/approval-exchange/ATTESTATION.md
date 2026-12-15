<!-- SPDX-License-Identifier: MPL-2.0 -->

# Android Protected Confirmation in Stage B

The proof is optional. Use Android as the responder and iOS as the verifier to test it. If registration or proof verification fails, the exchange cannot report a trusted display result. The two approval signatures are required in either case.

## Independent inputs

Use a trusted development host. Check the test APK with `apksigner verify --print-certs`. Pin the SHA-256 digest of its signing certificate on the verifier. Never take this digest, a trust root or revocation data from the peer or a response. A debug signing certificate identifies the test signer. It does not certify the code of the APK.

Save the digest as 32 binary bytes in `apk`. Follow the [iOS test instructions](../../../apps/ios/Exchange/README.md) to copy it to the iPhone. During the introduction, select **Fetch Google list and check Android key**. After it reads the digest, the test app requests the [Google status list](https://android.googleapis.com/attestation/status) directly. This optional action discloses the network address of the iPhone to Google. The list is unsigned. Its authenticity depends on iOS HTTPS server authentication. The app uses an ephemeral session without redirects, cookies, credentials or a local cache. Cancellation stops the download.

The download requires HTTP 200, a valid `Date` and one `max-age`. The app subtracts `Age` from the request start time. A missing `Age` means zero. It takes the earlier of this time and `Date` and rounds down to whole seconds. The app passes that timestamp, the HTTP lifetime and the complete body to Rust. Rust limits the lifetime to the smaller of `max-age` and 86,400 seconds.

At registration, Rust rejects a future timestamp or a time at or past the deadline. It checks the registered expiry before and after it commits the pair, before and after each request signature, after it stores the request, at each handoff of the request and before it opens the response. It checks both the wall clock and elapsed time since import. A wall clock earlier than the import time fails the check. Rust keeps the earliest expiry of the verified chain and the status data. It checks this deadline and the request deadline against the same local clock before and after the final journal commit. If the inputs expire, start a new session with fresh data.

Rust requires a UTF-8 JSON object of at most 2 MiB with 1 to 16,384 entries. Each serial must be a unique positive number in minimal lowercase hexadecimal. Duplicate or unknown fields and unknown statuses fail the check. Either `REVOKED` or `SUSPENDED` blocks a listed certificate anywhere in the chain, including the root. The optional strings `reason`, `expires` and `comment` cannot override this rule.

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
