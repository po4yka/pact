// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

/** A biometric key that ended stops a pairing, so that the user chooses (ADR-054). */
@Suppress("SwallowedException")
internal fun requireUsableKey(signer: ApprovalSigner) {
    val ended =
        try {
            signer.biometricKeyEnded()
        } catch (error: DecisionException) {
            throw RequestException(RequestFailure.BiometricKeyUnreadable)
        }
    if (ended) throw RequestException(RequestFailure.BiometricKeyEnded)
}
