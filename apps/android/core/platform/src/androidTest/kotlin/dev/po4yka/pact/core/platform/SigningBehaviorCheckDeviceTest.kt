// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.EdDSAParameterSpec
import org.junit.Test
import org.junit.runner.RunWith

private const val KEYSTORE = "AndroidKeyStore"
private const val ALIAS = "pact.check.signing"
private val MESSAGE = "Pact stage B5".toByteArray()
private val CONTEXT = "Pact-Sign-1".toByteArray()

/**
 * Case B5 of docs/DEVICE-TEST-PLAN.md: how Keystore signs with ML-DSA-87, and which identifier this
 * boot has. tools/compatibility/signature-backends verifies the printed signatures. A refusal of
 * the context is a result: the test prints it and passes. The SDK has no parameter class for
 * ML-DSA, so the test uses [EdDSAParameterSpec], its only class with a context.
 */
@OwnerCheck
@RunWith(AndroidJUnit4::class)
class SigningBehaviorCheckDeviceTest {
    private val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    @Test
    fun signingBehavior() {
        say("device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
        say("build: ${Build.DISPLAY}, patch ${Build.VERSION.SECURITY_PATCH}")
        val boot = readVaultBootTime(InstrumentationRegistry.getInstrumentation().targetContext)
        say(
            "boot: ${boot?.let { "${it.bootId}, ${it.elapsedMillis / 1000u} s" } ?: "not available"}",
        )
        try {
            val key = make()
            val first = sign(key)
            val second = sign(key)
            say("two signatures differ: ${!first.contentEquals(second)}")
            val public = rawApprovalPublicKey(true, store.getCertificate(ALIAS).publicKey.encoded)
            say("vector key ${public.toHexString()}")
            say("vector 1 valid - ${MESSAGE.toHexString()} ${first.toHexString()}")
            say("vector 2 valid - ${MESSAGE.toHexString()} ${second.toHexString()}")
            attempt("context") {
                val signature = sign(key) { setParameter(EdDSAParameterSpec(false, CONTEXT)) }
                val fields =
                    listOf(CONTEXT, MESSAGE, signature).joinToString(" ") { it.toHexString() }
                say("vector 3 valid $fields")
                "ACCEPTED"
            }
        } finally {
            store.deleteEntry(ALIAS)
        }
    }

    private fun make(): PrivateKey {
        val spec =
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_NONE)
                .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_ML_DSA_87, KEYSTORE).run {
            initialize(spec)
            generateKeyPair()
        }
        val key = store.getKey(ALIAS, null) as PrivateKey
        val info =
            KeyFactory.getInstance(key.algorithm, KEYSTORE).getKeySpec(key, KeyInfo::class.java)
        say("security level: ${info.securityLevel} (1 = TEE, 2 = StrongBox)")
        return key
    }

    private fun sign(key: PrivateKey, configure: Signature.() -> Unit = {}): ByteArray =
        Signature.getInstance(KeyProperties.KEY_ALGORITHM_ML_DSA_87).run {
            initSign(key)
            configure()
            update(MESSAGE)
            sign()
        }
}
