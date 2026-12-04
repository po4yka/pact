// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.hardware.biometrics.BiometricPrompt
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.SecretItem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WrappedSecretTest {
    private val iv = ByteArray(WrappedSecret.GCM_IV_LENGTH) { 7 }
    private val ciphertext = ByteArray(48) { 3 }

    private fun decodeFailure(bytes: ByteArray): PactErrorCategory =
        try {
            WrappedSecret.decode(bytes, SecretItem.VAULT_DEK_A)
            throw AssertionError("the decode did not fail")
        } catch (exception: PactCoreException) {
            exception.category
        }

    @Test
    fun anEncodedSecretDecodesToTheSameFields() {
        val decoded =
            WrappedSecret.decode(
                WrappedSecret(AccessPolicy.USER_PRESENCE, iv, ciphertext).encode(),
                SecretItem.VAULT_DEK_A,
            )
        assertEquals(AccessPolicy.USER_PRESENCE, decoded.policy)
        assertArrayEquals(iv, decoded.iv)
        assertArrayEquals(ciphertext, decoded.ciphertext)
    }

    @Test
    fun eachMalformedEncodingIsAStorageFailure() {
        val valid = WrappedSecret(AccessPolicy.USER_PRESENCE, iv, ciphertext).encode()
        val cases =
            listOf(
                ByteArray(0),
                valid.copyOf(10),
                valid.copyOf().also { it[0] = 2 },
                valid.copyOf().also { it[1] = 9 },
                valid.copyOf().also { it[2] = 16 },
                valid.copyOf(valid.size + 1),
                valid.copyOf(valid.size - 1),
            )
        for (bytes in cases) {
            assertEquals(PactErrorCategory.STORAGE_FAILURE, decodeFailure(bytes))
        }
    }

    @Test
    fun eachItemDecodesOnlyItsOwnLength() {
        val anchor = WrappedSecret(AccessPolicy.UNLOCKED_DEVICE, iv, ByteArray(72 + 16)).encode()
        val dek = WrappedSecret(AccessPolicy.USER_PRESENCE, iv, ciphertext).encode()
        assertEquals(88, WrappedSecret.decode(anchor, SecretItem.VAULT_ANCHOR_A).ciphertext.size)
        for ((bytes, item) in
            listOf(anchor to SecretItem.VAULT_DEK_A, dek to SecretItem.VAULT_ANCHOR_B)) {
            val failure =
                try {
                    WrappedSecret.decode(bytes, item)
                    null
                } catch (exception: PactCoreException) {
                    exception.category
                }
            assertEquals(PactErrorCategory.STORAGE_FAILURE, failure)
        }
    }

    @Test
    fun theAssociatedDataSeparatesItemsAndPolicies() {
        val all =
            SecretItem.entries.flatMap { item ->
                AccessPolicy.entries.map { policy ->
                    WrappedSecret.associatedData(item, policy).toList()
                }
            }
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun eachPolicyHasItsOwnCode() {
        val codes = AccessPolicy.entries.map { it.code() }
        assertEquals(codes.size, codes.toSet().size)
        assertFalse(codes.contains(0))
    }

    @Test
    fun promptErrorsMapToTypedCategories() {
        assertEquals(
            PactErrorCategory.CANCELLED,
            BiometricPromptAuthorizer.categoryOf(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED),
        )
        assertEquals(
            PactErrorCategory.CANCELLED,
            BiometricPromptAuthorizer.categoryOf(BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT),
        )
        assertEquals(
            PactErrorCategory.LOCKED,
            BiometricPromptAuthorizer.categoryOf(BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT),
        )
        assertEquals(
            PactErrorCategory.UNSUPPORTED_CAPABILITY,
            BiometricPromptAuthorizer.categoryOf(
                BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL,
            ),
        )

        assertEquals(
            PactErrorCategory.CANCELLED,
            BiometricPromptAuthorizer.categoryOf(BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE),
        )
        assertEquals(
            PactErrorCategory.INTERNAL_FAILURE,
            BiometricPromptAuthorizer.categoryOf(BiometricPrompt.BIOMETRIC_ERROR_UNABLE_TO_PROCESS),
        )
    }
}
