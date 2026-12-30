// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.ApprovalKeyKind
import dev.po4yka.pact.core.ffi.DecisionException
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val ORDINARY_ALIAS = "pact.test.biometric.ordinary"
private const val WRAPPING_ALIAS = "pact.test.biometric.wrapping"
private const val ORDINARY_AUTHENTICATORS =
    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
private val MESSAGE = "Pact biometric key test".toByteArray()

/** What a device without an enrolled strong biometric does. It needs no prompt. */
@RunWith(AndroidJUnit4::class)
class BiometricKeyAbsentDeviceTest {
    /** P-256 works on each device, so only the rule of the enrollment can refuse that key. */
    @Test
    fun noKeyIsMadeWithoutAnEnrolledBiometric() {
        val manager =
            InstrumentationRegistry.getInstrumentation()
                .targetContext
                .getSystemService(BiometricManager::class.java)
        assumeTrue(
            manager.canAuthenticate(Authenticators.BIOMETRIC_STRONG) !=
                BiometricManager.BIOMETRIC_SUCCESS,
        )
        val store = BiometricKeyStore()

        assertThrows(GeneralSecurityException::class.java) {
            AndroidBiometricKeys().generate(BiometricKeyStore.CLASSIC_ALIAS, quantum = false)
        }
        assertThrows(DecisionException::class.java) { store.create() }

        assertEquals(BiometricKeyState.Absent, store.state())
        store.delete()
    }
}

/**
 * The biometric key of ADR-054 on a real Keystore. A host answers the prompts and changes the
 * enrollment between the runs. Each run is one `pactPhase`: `make` (finger 1), `lockout` (a finger
 * that is not enrolled), `ended` (after a new enrollment, finger 1).
 *
 * The emulator has KeyMint without ML-DSA and without trusted hardware. There a second P-256 key
 * stands for the ML-DSA-87 key and the store is told that the keys are in hardware, so only a phone
 * with KeyMint 5 shows the key of the application.
 */
@OwnerCheck
@RunWith(AndroidJUnit4::class)
class BiometricKeyStoreDeviceTest {
    private val emulator = Build.HARDWARE in setOf("ranchu", "goldfish")
    private val keys: BiometricKeys =
        if (emulator) EmulatorBiometricKeys(AndroidBiometricKeys()) else AndroidBiometricKeys()
    private val store = BiometricKeyStore(keys)
    private val keystore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
    private val wrapping = AndroidKeyStoreWrappingKeys()

    @Test
    fun theKeyEndsWithTheBiometricSet() {
        when (InstrumentationRegistry.getArguments().getString("pactPhase")) {
            "make" -> make()
            "lockout" -> lockout()
            "ended" -> ended()
            else -> error("Set pactPhase to make, lockout or ended")
        }
    }

    private fun make() {
        store.delete()
        keystore.deleteEntry(ORDINARY_ALIAS)
        wrapping.delete(WRAPPING_ALIAS)
        if (emulator) {
            keys.generate(BiometricKeyStore.CLASSIC_ALIAS, quantum = false)
            keys.generate(BiometricKeyStore.QUANTUM_ALIAS, quantum = true)
        } else {
            store.create()
        }
        generateSigningKey(ORDINARY_ALIAS, false, ORDINARY_AUTHENTICATORS, false)
        wrapping.create(WRAPPING_ALIAS, AccessPolicy.USER_PRESENCE)

        assertEquals(BiometricKeyState.Ready, store.state())
        signWithBiometricKey(ApprovalKeyKind.Classic)
        signWithBiometricKey(ApprovalKeyKind.Quantum)
    }

    /**
     * Android 17 answers five wrong fingers with its PIN screen, and a dismissal of that screen
     * reaches the application as a cancel, not as a lockout. Both leave the key ready.
     */
    private fun lockout() {
        val failure =
            assertThrows(java.util.concurrent.ExecutionException::class.java) {
                signWithBiometricKey(ApprovalKeyKind.Classic)
            }
        val code = (failure.cause as PromptError).code
        say("lockout: prompt error $code")
        assertTrue(
            "prompt error $code",
            code == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT ||
                code == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT ||
                code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
        )

        assertEquals(BiometricKeyState.Ready, store.state())
    }

    private fun ended() {
        assertEquals(BiometricKeyState.Ended, store.state())
        ApprovalKeyKind.entries.forEach { kind ->
            assertThrows(BiometricKeyEndedException::class.java) { store.signature(kind) }
        }

        val ordinary = Signature.getInstance(signatureAlgorithm(quantum = false))
        ordinary.initSign(keystore.getKey(ORDINARY_ALIAS, null) as PrivateKey)
        answerPrompt(
            ordinary,
            "Ordinary key",
            Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL,
        )
        ordinary.update(MESSAGE)
        assertTrue(ordinary.sign().isNotEmpty())
        Cipher.getInstance("AES/GCM/NoPadding")
            .init(Cipher.ENCRYPT_MODE, checkNotNull(wrapping.get(WRAPPING_ALIAS)))

        store.delete()
        assertEquals(BiometricKeyState.Absent, store.state())
        keystore.deleteEntry(ORDINARY_ALIAS)
        wrapping.delete(WRAPPING_ALIAS)
    }

    /** Signs with one key of the pair after one prompt and verifies the signature. */
    private fun signWithBiometricKey(kind: ApprovalKeyKind) {
        val signature = store.signature(kind)
        answerPrompt(signature, "Biometric key", Authenticators.BIOMETRIC_STRONG)
        signature.update(MESSAGE)
        val bytes = signature.sign()
        val quantum = kind == ApprovalKeyKind.Quantum
        val alias =
            if (quantum) BiometricKeyStore.QUANTUM_ALIAS else BiometricKeyStore.CLASSIC_ALIAS
        val real = quantum && !emulator
        val public =
            KeyFactory.getInstance(if (real) signatureAlgorithm(true) else "EC")
                .generatePublic(X509EncodedKeySpec(keys.publicKey(alias)))
        val verifier = Signature.getInstance(signatureAlgorithm(real))
        verifier.initVerify(public)
        verifier.update(MESSAGE)
        assertTrue(verifier.verify(bytes))
    }
}

/** A P-256 key in software stands for each key that the emulator cannot give. */
private class EmulatorBiometricKeys(private val keys: BiometricKeys) : BiometricKeys by keys {
    override fun generate(alias: String, quantum: Boolean) = keys.generate(alias, quantum = false)

    override fun protectionOf(alias: String): SigningKeyProtection {
        val real = keys.protectionOf(alias)
        assertEquals(KeyProperties.SECURITY_LEVEL_SOFTWARE, real.securityLevel)
        val digests =
            if (alias == BiometricKeyStore.QUANTUM_ALIAS) listOf(KeyProperties.DIGEST_NONE)
            else real.digests
        return real.copy(
            securityLevel = KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT,
            hardwareEnforced = true,
            digests = digests,
        )
    }

    override fun signature(alias: String, quantum: Boolean): Signature =
        keys.signature(alias, quantum = false)
}
