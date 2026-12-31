// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import dev.po4yka.pact.core.ffi.ApprovalKeyKind
import dev.po4yka.pact.core.ffi.ApprovalPublicKeys
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.ProviderException
import java.security.Signature
import java.security.spec.ECGenParameterSpec

internal const val KEYSTORE = "AndroidKeyStore"
private const val AUTHENTICATORS =
    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
private const val CLASSIC_ALGORITHM = "SHA256withECDSA"
private const val CLASSIC_KEY_SIZE = 65
private const val QUANTUM_KEY_SIZE = 2592
private const val CLASSIC_SPKI_PREFIX = "3059301306072a8648ce3d020106082a8648ce3d030107034200"
private const val QUANTUM_SPKI_PREFIX = "30820a32300b060960864801650304031303820a2100"
private const val UNCOMPRESSED_POINT_TAG: Byte = 4

/**
 * Removes the SubjectPublicKeyInfo header of a Keystore public key and returns the raw key: a
 * 65-byte SEC1 point for [quantum] false, a 2592-byte ML-DSA-87 key for [quantum] true.
 *
 * @throws IllegalArgumentException if [encoded] has another header or another length.
 */
internal fun rawApprovalPublicKey(quantum: Boolean, encoded: ByteArray): ByteArray {
    val prefix = (if (quantum) QUANTUM_SPKI_PREFIX else CLASSIC_SPKI_PREFIX).hexToByteArray()
    val length = if (quantum) QUANTUM_KEY_SIZE else CLASSIC_KEY_SIZE
    require(
        encoded.size == prefix.size + length && prefix.indices.all { encoded[it] == prefix[it] },
    )
    require(quantum || encoded[prefix.size] == UNCOMPRESSED_POINT_TAG)
    return encoded.copyOfRange(prefix.size, encoded.size)
}

/**
 * The four Keystore keys of the approval path of the trial build (ADR-038): a classic and a quantum
 * key for approvals, and a classic and a quantum key for management. The store makes each key at
 * its first use. Each key needs one user authorization for each signature, with a strong biometric
 * or the device credential, and works only while the device is unlocked. The store requires
 * StrongBox or the trusted execution environment for both key pairs.
 *
 * A Keystore failure becomes a [DecisionException] with [DecisionFailure.Unavailable].
 */
public class ApprovalKeyStore
internal constructor(
    openStore: () -> KeyStore,
    private val generate: (alias: String, quantum: Boolean) -> Unit,
) {
    public constructor() :
        this(
            { KeyStore.getInstance(KEYSTORE).apply { load(null) } },
            { alias, quantum ->
                generateSigningKey(alias, quantum, AUTHENTICATORS, invalidatedByEnrollment = false)
            },
        )

    private val store: KeyStore by lazy(openStore)

    /** The public approval keys. */
    public fun approvalKeys(): ApprovalPublicKeys =
        publicKeys(APPROVAL_CLASSIC_ALIAS, APPROVAL_QUANTUM_ALIAS)

    /** The public management keys. They differ from the approval keys. */
    public fun managementKeys(): ApprovalPublicKeys =
        publicKeys(MANAGEMENT_CLASSIC_ALIAS, MANAGEMENT_QUANTUM_ALIAS)

    /**
     * A signature, ready for one signing with the approval key [kind]. The caller wraps it in the
     * `CryptoObject` of the system prompt, and the key works after the user authorization.
     */
    public fun signature(kind: ApprovalKeyKind, management: Boolean): Signature = keystoreCall {
        val quantum = kind == ApprovalKeyKind.Quantum
        val alias =
            when {
                management && quantum -> MANAGEMENT_QUANTUM_ALIAS
                management -> MANAGEMENT_CLASSIC_ALIAS
                quantum -> APPROVAL_QUANTUM_ALIAS
                else -> APPROVAL_CLASSIC_ALIAS
            }
        val key = checkedKey(alias, quantum)
        Signature.getInstance(signatureAlgorithm(quantum)).apply { initSign(key) }
    }

    private fun publicKeys(classicAlias: String, quantumAlias: String): ApprovalPublicKeys =
        keystoreCall {
            ApprovalPublicKeys(
                classic = rawKey(classicAlias, quantum = false),
                quantum = rawKey(quantumAlias, quantum = true),
            )
        }

    private fun rawKey(alias: String, quantum: Boolean): ByteArray {
        ensure(alias, quantum)
        checkedKey(alias, quantum)
        val certificate = store.getCertificate(alias) ?: throw ProviderException()
        return rawApprovalPublicKey(quantum, certificate.publicKey.encoded)
    }

    private fun checkedKey(alias: String, quantum: Boolean): PrivateKey {
        val key = store.getKey(alias, null) as? PrivateKey ?: throw ProviderException()
        val info =
            KeyFactory.getInstance(key.algorithm, KEYSTORE).getKeySpec(key, KeyInfo::class.java)
        SigningKeyProtection.of(info)
            .requireRule(alias, quantum, AUTHENTICATORS, invalidatedByEnrollment = false)
        return key
    }

    /** Not `containsAlias`: it answers false on a Keystore error, and `getKey` throws on one. */
    @Synchronized
    private fun ensure(alias: String, quantum: Boolean) {
        if (store.getKey(alias, null) != null) return
        generate(alias, quantum)
    }

    private companion object {
        const val APPROVAL_CLASSIC_ALIAS = "pact.approval.classic"
        const val APPROVAL_QUANTUM_ALIAS = "pact.approval.quantum"
        const val MANAGEMENT_CLASSIC_ALIAS = "pact.management.classic"
        const val MANAGEMENT_QUANTUM_ALIAS = "pact.management.quantum"
    }
}

internal fun signatureAlgorithm(quantum: Boolean): String =
    if (quantum) KeyProperties.KEY_ALGORITHM_ML_DSA_87 else CLASSIC_ALGORITHM

/**
 * Makes one Keystore signing key that needs one authorization of [authenticators] for each
 * signature and an unlocked device: an ML-DSA-87 key for [quantum], a P-256 key otherwise.
 */
internal fun generateSigningKey(
    alias: String,
    quantum: Boolean,
    authenticators: Int,
    invalidatedByEnrollment: Boolean,
) {
    val spec =
        KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setUnlockedDeviceRequired(true)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0, authenticators)
            .setInvalidatedByBiometricEnrollment(invalidatedByEnrollment)
    val algorithm =
        if (quantum) {
            spec.setDigests(KeyProperties.DIGEST_NONE)
            KeyProperties.KEY_ALGORITHM_ML_DSA_87
        } else {
            spec.setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            spec.setDigests(KeyProperties.DIGEST_SHA256)
            KeyProperties.KEY_ALGORITHM_EC
        }
    KeyPairGenerator.getInstance(algorithm, KEYSTORE).run {
        initialize(spec.build())
        generateKeyPair()
    }
}

/** The restrictions that KeyInfo reports for one signing key. */
internal data class SigningKeyProtection(
    val securityLevel: Int,
    val authenticationRequired: Boolean,
    val hardwareEnforced: Boolean,
    val validitySeconds: Int,
    val authenticators: Int,
    val invalidatedByEnrollment: Boolean,
    val unlockedDeviceRequired: Boolean,
    val alias: String,
    val digests: List<String>,
    val origin: Int,
    val purposes: Int,
) {
    /**
     * Checks that the key is in StrongBox or the trusted execution environment and has exactly
     * these restrictions.
     *
     * @throws IllegalArgumentException if it does not.
     */
    fun requireRule(
        alias: String,
        quantum: Boolean,
        authenticators: Int,
        invalidatedByEnrollment: Boolean,
    ) {
        require(
            securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX,
        )
        require(
            authenticationRequired &&
                hardwareEnforced &&
                validitySeconds in -1..0 &&
                this.authenticators == authenticators &&
                this.invalidatedByEnrollment == invalidatedByEnrollment &&
                unlockedDeviceRequired,
        )
        val digest = if (quantum) KeyProperties.DIGEST_NONE else KeyProperties.DIGEST_SHA256
        require(
            this.alias == alias &&
                digests.singleOrNull() == digest &&
                origin == KeyProperties.ORIGIN_GENERATED &&
                purposes == KeyProperties.PURPOSE_SIGN,
        )
    }

    companion object {
        fun of(info: KeyInfo): SigningKeyProtection =
            SigningKeyProtection(
                securityLevel = info.securityLevel,
                authenticationRequired = info.isUserAuthenticationRequired,
                hardwareEnforced = info.isUserAuthenticationRequirementEnforcedBySecureHardware,
                validitySeconds = info.userAuthenticationValidityDurationSeconds,
                authenticators = info.userAuthenticationType,
                invalidatedByEnrollment = info.isInvalidatedByBiometricEnrollment,
                unlockedDeviceRequired = info.isUnlockedDeviceRequired,
                alias = info.keystoreAlias,
                digests = info.digests.toList(),
                origin = info.origin,
                purposes = info.purposes,
            )
    }
}

/** Maps each failure of a Keystore call to [DecisionFailure.Unavailable]. */
internal fun <T> keystoreCall(block: () -> T): T =
    try {
        block()
    } catch (_: GeneralSecurityException) {
        throw DecisionException(DecisionFailure.Unavailable)
    } catch (_: ProviderException) {
        throw DecisionException(DecisionFailure.Unavailable)
    } catch (_: IllegalArgumentException) {
        throw DecisionException(DecisionFailure.Unavailable)
    }
