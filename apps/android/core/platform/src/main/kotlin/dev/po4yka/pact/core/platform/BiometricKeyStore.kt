// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import dev.po4yka.pact.core.ffi.ApprovalKeyKind
import dev.po4yka.pact.core.ffi.ApprovalPublicKeys
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.security.ProviderException
import java.security.Signature

/** Whether the biometric key of this device can sign (ADR-054). */
public enum class BiometricKeyState {
    /** This device has no biometric key. */
    Absent,

    /** The key works with the current biometric set. */
    Ready,

    /** The biometric set changed after the key was made. The key cannot sign again. */
    Ended,
}

/**
 * The biometric key cannot sign again, because the biometric set of this device changed (ADR-054).
 * This is not a cancelled prompt and not a locked biometric sensor: those results come from the
 * prompt.
 */
public class BiometricKeyEndedException(cause: Throwable) :
    Exception("The biometric key ended", cause)

/** The Keystore operations of the biometric key. A test gives its own. */
internal interface BiometricKeys {
    /**
     * Whether the key exists. A Keystore failure throws, so that no caller reads it as "no key".
     */
    fun contains(alias: String): Boolean

    /** Makes a key that only a strong biometric of the current set opens. */
    fun generate(alias: String, quantum: Boolean)

    /** Reads the restrictions of the key from the provider. */
    fun protectionOf(alias: String): SigningKeyProtection

    /**
     * Begins one signature. Throws [KeyPermanentlyInvalidatedException] after a change of the
     * biometric set.
     */
    fun signature(alias: String, quantum: Boolean): Signature

    /** The SubjectPublicKeyInfo of the key. */
    fun publicKey(alias: String): ByteArray

    /** Deletes the key. The delete of a missing key succeeds. */
    fun delete(alias: String)
}

/**
 * The optional biometric approval key of ADR-054: a P-256 key and an ML-DSA-87 key that only a
 * strong biometric of the current set opens. The device credential does not open them, and a new
 * biometric enrollment ends them for good. The other keys of Pact are not changed by this class.
 *
 * Each signature needs one prompt, and the prompt must allow only a strong biometric. A Keystore
 * failure becomes a [DecisionException] with [DecisionFailure.Unavailable].
 */
public class BiometricKeyStore internal constructor(private val keys: BiometricKeys) {
    public constructor() : this(AndroidBiometricKeys())

    /**
     * Makes the key and returns its public keys. A key that is [BiometricKeyState.Ready] stays, and
     * the call returns it, so that no call breaks the key that contacts hold. A failure leaves no
     * half-made key and does not remove a key that can still sign. The device needs an enrolled
     * strong biometric.
     */
    @Synchronized
    public fun create(): ApprovalPublicKeys {
        if (state() == BiometricKeyState.Ready) return publicKeys()
        delete()
        var made = false
        try {
            keystoreCall {
                keys.generate(CLASSIC_ALIAS, quantum = false)
                keys.generate(QUANTUM_ALIAS, quantum = true)
            }
            return publicKeys().also { made = true }
        } finally {
            if (!made) delete()
        }
    }

    /**
     * Tells whether the key exists and can sign. It shows no prompt. A lockout of the biometrics
     * does not change the result.
     */
    @Synchronized
    public fun state(): BiometricKeyState {
        val whole = keystoreCall {
            keys.contains(CLASSIC_ALIAS) && keys.contains(QUANTUM_ALIAS)
        }
        if (!whole) return BiometricKeyState.Absent
        return try {
            signature(ApprovalKeyKind.Classic)
            signature(ApprovalKeyKind.Quantum)
            BiometricKeyState.Ready
        } catch (_: BiometricKeyEndedException) {
            BiometricKeyState.Ended
        }
    }

    /**
     * The public keys of the key. They say nothing about its state: offer them only after [state]
     * returns [BiometricKeyState.Ready].
     */
    public fun publicKeys(): ApprovalPublicKeys = keystoreCall {
        ApprovalPublicKeys(
            classic = rawKey(CLASSIC_ALIAS, quantum = false),
            quantum = rawKey(QUANTUM_ALIAS, quantum = true),
        )
    }

    /**
     * A signature, ready for one signing with the key [kind]. The caller wraps it in the
     * `CryptoObject` of a system prompt that allows only a strong biometric.
     *
     * @throws BiometricKeyEndedException after a change of the biometric set.
     */
    public fun signature(kind: ApprovalKeyKind): Signature = keystoreCall {
        val quantum = kind == ApprovalKeyKind.Quantum
        val alias = if (quantum) QUANTUM_ALIAS else CLASSIC_ALIAS
        requireRule(alias, quantum)
        try {
            keys.signature(alias, quantum)
        } catch (invalidated: KeyPermanentlyInvalidatedException) {
            throw BiometricKeyEndedException(invalidated)
        }
    }

    /** Deletes the key. It is safe without a key. */
    @Synchronized
    public fun delete() {
        keystoreCall {
            keys.delete(CLASSIC_ALIAS)
            keys.delete(QUANTUM_ALIAS)
        }
    }

    private fun rawKey(alias: String, quantum: Boolean): ByteArray {
        requireRule(alias, quantum)
        return rawApprovalPublicKey(quantum, keys.publicKey(alias))
    }

    private fun requireRule(alias: String, quantum: Boolean) {
        keys
            .protectionOf(alias)
            .requireRule(
                alias,
                quantum,
                authenticators = KeyProperties.AUTH_BIOMETRIC_STRONG,
                invalidatedByEnrollment = true,
            )
    }

    internal companion object {
        const val CLASSIC_ALIAS = "pact.biometric.classic"
        const val QUANTUM_ALIAS = "pact.biometric.quantum"
    }
}

/** The biometric keys of the Android Keystore. */
internal class AndroidBiometricKeys : BiometricKeys {
    private val store: KeyStore by lazy { KeyStore.getInstance(KEYSTORE).apply { load(null) } }

    /**
     * Not `containsAlias`: it answers false for each Keystore error, and the store would then
     * replace a good key. `getKey` answers null only for a missing key.
     */
    override fun contains(alias: String): Boolean = store.getKey(alias, null) != null

    override fun generate(alias: String, quantum: Boolean) {
        generateSigningKey(
            alias,
            quantum,
            authenticators = KeyProperties.AUTH_BIOMETRIC_STRONG,
            invalidatedByEnrollment = true,
        )
    }

    override fun protectionOf(alias: String): SigningKeyProtection {
        val key = privateKey(alias)
        val info =
            KeyFactory.getInstance(key.algorithm, KEYSTORE).getKeySpec(key, KeyInfo::class.java)
        return SigningKeyProtection.of(info)
    }

    override fun signature(alias: String, quantum: Boolean): Signature =
        Signature.getInstance(signatureAlgorithm(quantum)).apply { initSign(privateKey(alias)) }

    override fun publicKey(alias: String): ByteArray =
        store.getCertificate(alias)?.publicKey?.encoded ?: throw ProviderException()

    override fun delete(alias: String) {
        store.deleteEntry(alias)
    }

    private fun privateKey(alias: String): PrivateKey =
        store.getKey(alias, null) as? PrivateKey ?: throw ProviderException()
}
