// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.ApprovalKeyKind
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import java.security.KeyPairGenerator
import java.security.ProviderException
import java.security.Signature
import java.security.UnrecoverableKeyException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val CLASSIC = "pact.biometric.classic"
private const val QUANTUM = "pact.biometric.quantum"

private val BIOMETRIC_RULE =
    SigningKeyProtection(
        securityLevel = KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT,
        authenticationRequired = true,
        hardwareEnforced = true,
        validitySeconds = 0,
        authenticators = KeyProperties.AUTH_BIOMETRIC_STRONG,
        invalidatedByEnrollment = true,
        unlockedDeviceRequired = true,
        alias = CLASSIC,
        digests = listOf(KeyProperties.DIGEST_SHA256),
        origin = KeyProperties.ORIGIN_GENERATED,
        purposes = KeyProperties.PURPOSE_SIGN,
    )

/** In-memory biometric keys: the alias, and the biometric set at the generation. */
private class FakeBiometricKeys : BiometricKeys {
    val keys = mutableMapOf<String, Pair<Int, Boolean>>()
    var biometricSet = 1
    var generations = 0
    var failQuantumGeneration = false
    var failLoad = false
    var change: (SigningKeyProtection) -> SigningKeyProtection = { it }

    override fun contains(alias: String): Boolean {
        if (failLoad) throw UnrecoverableKeyException()
        return alias in keys
    }

    override fun generate(alias: String, quantum: Boolean) {
        if (quantum && failQuantumGeneration) throw ProviderException()
        generations += 1
        keys[alias] = biometricSet to quantum
    }

    override fun protectionOf(alias: String): SigningKeyProtection {
        val quantum = keys[alias]?.second ?: throw ProviderException()
        val digest = if (quantum) KeyProperties.DIGEST_NONE else KeyProperties.DIGEST_SHA256
        return change(BIOMETRIC_RULE.copy(alias = alias, digests = listOf(digest)))
    }

    override fun signature(alias: String, quantum: Boolean): Signature {
        val made = keys[alias]?.first ?: throw ProviderException()
        if (made != biometricSet) throw KeyPermanentlyInvalidatedException()
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        return Signature.getInstance("SHA256withECDSA").apply { initSign(pair.private) }
    }

    override fun publicKey(alias: String): ByteArray {
        val (made, quantum) = keys[alias] ?: throw ProviderException()
        val prefix =
            if (quantum) "30820a32300b060960864801650304031303820a2100"
            else "3059301306072a8648ce3d020106082a8648ce3d030107034200"
        val raw = ByteArray(if (quantum) 2592 else 65) { made.toByte() }
        if (!quantum) raw[0] = 4
        return prefix.hexToByteArray() + raw
    }

    override fun delete(alias: String) {
        keys.remove(alias)
    }
}

@RunWith(AndroidJUnit4::class)
class BiometricKeyStoreTest {
    private val keys = FakeBiometricKeys()
    private val store = BiometricKeyStore(keys)

    @Test
    fun aNewKeyHasBothPublicKeysAndCanSign() {
        assertEquals(BiometricKeyState.Absent, store.state())

        val public = store.create()

        assertEquals(65, public.classic.size)
        assertEquals(2592, public.quantum.size)
        assertEquals(setOf(CLASSIC, QUANTUM), keys.keys.keys)
        assertEquals(BiometricKeyState.Ready, store.state())
        ApprovalKeyKind.entries.forEach { store.signature(it) }
    }

    @Test
    fun aReadyKeyStaysWhenItIsMadeAgain() {
        val first = store.create()

        val second = store.create()

        assertEquals(2, keys.generations)
        assertTrue(first.classic.contentEquals(second.classic))
    }

    @Test
    fun aChangedBiometricSetEndsTheKey() {
        val first = store.create()
        keys.biometricSet = 2

        assertEquals(BiometricKeyState.Ended, store.state())
        ApprovalKeyKind.entries.forEach { kind ->
            val ended =
                assertThrows(BiometricKeyEndedException::class.java) { store.signature(kind) }
            assertTrue(ended.cause is KeyPermanentlyInvalidatedException)
        }

        val next = store.create()

        assertNotEquals(first.classic.toList(), next.classic.toList())
        assertEquals(BiometricKeyState.Ready, store.state())
    }

    @Test
    fun aKeystoreFailureDoesNotReplaceTheKey() {
        store.create()
        keys.failLoad = true

        val failure = assertThrows(DecisionException::class.java) { store.create() }

        assertEquals(DecisionFailure.Unavailable, failure.failure)
        assertEquals(2, keys.keys.size)
        assertEquals(2, keys.generations)
    }

    @Test
    fun aHalfMadeKeyIsNotKept() {
        keys.failQuantumGeneration = true

        val failure = assertThrows(DecisionException::class.java) { store.create() }

        assertEquals(DecisionFailure.Unavailable, failure.failure)
        assertTrue(keys.keys.isEmpty())
        assertEquals(BiometricKeyState.Absent, store.state())
    }

    @Test
    fun oneKeyOfTheTwoIsNoKey() {
        keys.generate(CLASSIC, quantum = false)

        assertEquals(BiometricKeyState.Absent, store.state())
        assertThrows(DecisionException::class.java) { store.signature(ApprovalKeyKind.Quantum) }
    }

    @Test
    fun aKeyWithAnotherRuleIsNotKept() {
        val weaker =
            listOf<(SigningKeyProtection) -> SigningKeyProtection>(
                { it.copy(securityLevel = KeyProperties.SECURITY_LEVEL_SOFTWARE) },
                {
                    it.copy(
                        authenticators =
                            KeyProperties.AUTH_BIOMETRIC_STRONG or
                                KeyProperties.AUTH_DEVICE_CREDENTIAL,
                    )
                },
                { it.copy(invalidatedByEnrollment = false) },
                { it.copy(authenticationRequired = false) },
                { it.copy(hardwareEnforced = false) },
                { it.copy(validitySeconds = 30) },
                { it.copy(unlockedDeviceRequired = false) },
                { it.copy(purposes = KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY) },
            )
        weaker.forEach { rule ->
            keys.change = rule

            assertThrows(DecisionException::class.java) { store.create() }

            assertTrue(keys.keys.isEmpty())
        }
    }

    @Test
    fun deleteRemovesOnlyTheBiometricKeys() {
        keys.keys["pact.approval.classic"] = 1 to false
        store.create()

        store.delete()
        store.delete()

        assertEquals(setOf("pact.approval.classic"), keys.keys.keys)
        assertEquals(BiometricKeyState.Absent, store.state())
    }

    @Test
    fun theRuleOfTheOrdinaryKeyRejectsABiometricKey() {
        assertThrows(IllegalArgumentException::class.java) {
            BIOMETRIC_RULE.requireRule(
                CLASSIC,
                quantum = false,
                authenticators =
                    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                invalidatedByEnrollment = false,
            )
        }
    }
}
