// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import uniffi.approval_exchange.ExchangeException
import uniffi.approval_exchange.PublicKeys

internal fun PackageManager.supportsHardwareSigning(): Boolean =
    hasSystemFeature(PackageManager.FEATURE_HARDWARE_KEYSTORE, 500)

internal enum class SigningKey(val alias: String) {
    CLASSIC("exchange.classic"),
    QUANTUM("exchange.quantum"),
    MANAGEMENT_CLASSIC("exchange.management.classic"),
    MANAGEMENT_QUANTUM("exchange.management.quantum"),
    CONFIRMATION("exchange.confirmation");

    val quantum: Boolean
        get() = this == QUANTUM || this == MANAGEMENT_QUANTUM
}

internal class SigningKeys(
    private val packages: PackageManager,
    private val admission: Boolean = false,
) {
    private fun alias(kind: SigningKey): String =
        if (admission) "admission.${kind.alias}" else kind.alias

    private val created = mutableSetOf<SigningKey>()
    private val store by lazy { KeyStore.getInstance(KEYSTORE).apply { load(null) } }

    fun clear() {
        SigningKey.entries.forEach { store.deleteEntry(alias(it)) }
        created.clear()
    }

    fun create(resume: Boolean = false): PublicKeys {
        if (!packages.supportsHardwareSigning()) {
            throw ExchangeException.Unavailable()
        }
        return pair(SigningKey.CLASSIC, SigningKey.QUANTUM, resume)
    }

    fun createManagement(resume: Boolean = false): PublicKeys {
        if (!packages.supportsHardwareSigning()) throw ExchangeException.Unavailable()
        return pair(SigningKey.MANAGEMENT_CLASSIC, SigningKey.MANAGEMENT_QUANTUM, resume)
    }

    private fun pair(classic: SigningKey, quantum: SigningKey, resume: Boolean): PublicKeys {
        if (!resume && (!admission || classic !in created)) {
            if (store.containsAlias(alias(classic)) || store.containsAlias(alias(quantum))) {
                throw ExchangeException.Stale()
            }
            val result = PublicKeys(generate(classic), generate(quantum))
            if (admission) created.add(classic)
            return result
        }
        check(admission)
        fun restore(kind: SigningKey): ByteArray {
            val name = alias(kind)
            val private = store.getKey(name, null) as? PrivateKey ?: throw ExchangeException.Stale()
            checkKey(kind, private)
            val public = store.getCertificate(name)?.publicKey ?: throw ExchangeException.Stale()
            return rawPublicKey(kind, public.encoded)
        }
        return PublicKeys(restore(classic), restore(quantum))
    }

    fun register(challenge: ByteArray): List<ByteArray> {
        require(challenge.size == 32)
        val point = generate(SigningKey.CONFIRMATION, challenge)
        val chain = store.getCertificateChain(alias(SigningKey.CONFIRMATION))
        require(chain.size in 2..8)
        return listOf(point) +
            chain.map { cert -> cert.encoded.also { require(it.size in 1..8192) } }
    }

    private fun generate(kind: SigningKey, challenge: ByteArray? = null): ByteArray {
        check(!store.containsAlias(alias(kind)))
        val spec =
            KeyGenParameterSpec.Builder(alias(kind), KeyProperties.PURPOSE_SIGN)
                .setUnlockedDeviceRequired(true)
        val algorithm =
            if (kind.quantum) {
                spec.setDigests(KeyProperties.DIGEST_NONE)
                KeyProperties.KEY_ALGORITHM_ML_DSA_87
            } else {
                spec.setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                spec.setDigests(KeyProperties.DIGEST_SHA256)
                KeyProperties.KEY_ALGORITHM_EC
            }
        if (kind == SigningKey.CONFIRMATION) {
            spec
                .setUserConfirmationRequired(true)
                .setAttestationChallenge(requireNotNull(challenge))
        } else {
            spec
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(0, AUTH)
                .setInvalidatedByBiometricEnrollment(false)
        }
        val generator = KeyPairGenerator.getInstance(algorithm, KEYSTORE)
        generator.initialize(spec.build())
        val pair = generator.generateKeyPair()
        checkKey(kind, pair.private)
        return rawPublicKey(kind, pair.public.encoded)
    }

    fun operation(kind: SigningKey): Signature {
        val key = store.getKey(alias(kind), null) as PrivateKey
        checkKey(kind, key)
        val name = if (kind.quantum) KeyProperties.KEY_ALGORITHM_ML_DSA_87 else "SHA256withECDSA"
        return Signature.getInstance(name).apply { initSign(key) }
    }

    private fun checkKey(kind: SigningKey, key: PrivateKey) {
        val info =
            KeyFactory.getInstance(key.algorithm, KEYSTORE).getKeySpec(key, KeyInfo::class.java)
        val digest = if (kind.quantum) KeyProperties.DIGEST_NONE else KeyProperties.DIGEST_SHA256
        val hardware =
            info.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX
        val authorized =
            if (kind == SigningKey.CONFIRMATION) {
                info.isUserConfirmationRequired && !info.isUserAuthenticationRequired
            } else {
                info.isUserAuthenticationRequired &&
                    info.isUserAuthenticationRequirementEnforcedBySecureHardware &&
                    info.userAuthenticationValidityDurationSeconds in -1..0 &&
                    info.userAuthenticationType == AUTH &&
                    !info.isInvalidatedByBiometricEnrollment
            }
        if (
            !hardware ||
                !authorized ||
                !info.isUnlockedDeviceRequired ||
                info.keystoreAlias != alias(kind) ||
                info.digests.singleOrNull() != digest ||
                info.origin != KeyProperties.ORIGIN_GENERATED ||
                info.purposes != KeyProperties.PURPOSE_SIGN
        ) {
            throw ExchangeException.Unavailable()
        }
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val AUTH = KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
    }
}

internal fun rawPublicKey(kind: SigningKey, encoded: ByteArray): ByteArray {
    val quantum = kind.quantum
    val prefix =
        if (quantum) "30820a32300b060960864801650304031303820a2100"
        else "3059301306072a8648ce3d020106082a8648ce3d030107034200"
    val bytes = prefix.hexToByteArray()
    val length = if (quantum) 2592 else 65
    require(encoded.size == length + bytes.size && bytes.indices.all { encoded[it] == bytes[it] })
    require(quantum || encoded[bytes.size] == 4.toByte())
    return encoded.copyOfRange(bytes.size, encoded.size)
}
