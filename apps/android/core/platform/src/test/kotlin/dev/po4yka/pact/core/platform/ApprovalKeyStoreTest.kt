// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStore
import java.security.KeyStoreSpi
import java.security.UnrecoverableKeyException
import java.security.cert.Certificate
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * A Keystore without keys. With [failing], it behaves as `AndroidKeyStore` does on an error:
 * `containsAlias` answers false, and `getKey` throws.
 */
private class EmptyKeyStore(private val failing: Boolean) : KeyStoreSpi() {
    override fun engineGetKey(alias: String, password: CharArray?): Key? =
        if (failing) throw UnrecoverableKeyException() else null

    override fun engineContainsAlias(alias: String): Boolean = false

    override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit

    override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null

    override fun engineGetCertificate(alias: String): Certificate? = null

    override fun engineGetCreationDate(alias: String): Date? = null

    override fun engineSetKeyEntry(
        alias: String,
        key: Key,
        password: CharArray?,
        chain: Array<out Certificate>?,
    ) = error("unused")

    override fun engineSetKeyEntry(
        alias: String,
        key: ByteArray,
        chain: Array<out Certificate>?,
    ) = error("unused")

    override fun engineSetCertificateEntry(alias: String, cert: Certificate) = error("unused")

    override fun engineDeleteEntry(alias: String) = error("unused")

    override fun engineAliases(): Enumeration<String> = Collections.emptyEnumeration()

    override fun engineSize(): Int = 0

    override fun engineIsKeyEntry(alias: String): Boolean = false

    override fun engineIsCertificateEntry(alias: String): Boolean = false

    override fun engineGetCertificateAlias(cert: Certificate): String? = null

    override fun engineStore(stream: OutputStream?, password: CharArray?) = error("unused")
}

class ApprovalKeyStoreTest {
    private val generated = mutableListOf<String>()

    private fun storeOver(keys: KeyStoreSpi): ApprovalKeyStore =
        ApprovalKeyStore(
            { object : KeyStore(keys, null, "test") {}.apply { load(null) } },
            { alias, _ -> generated += alias },
        )

    @Test
    fun aKeystoreFailureDoesNotReplaceTheKey() {
        val store = storeOver(EmptyKeyStore(failing = true))

        val failure = assertThrows(DecisionException::class.java) { store.approvalKeys() }

        assertEquals(DecisionFailure.Unavailable, failure.failure)
        assertEquals(emptyList<String>(), generated)
    }

    /** The test generator makes no key, so the read after the generation fails. */
    @Test
    fun aMissingKeyIsMade() {
        val store = storeOver(EmptyKeyStore(failing = false))

        assertThrows(DecisionException::class.java) { store.approvalKeys() }

        assertEquals(listOf("pact.approval.classic"), generated)
    }

    private val classicPrefix =
        "3059301306072a8648ce3d020106082a8648ce3d030107034200".hexToByteArray()
    private val quantumPrefix = "30820a32300b060960864801650304031303820a2100".hexToByteArray()

    private fun classicKey(tag: Byte = 4): ByteArray = ByteArray(65) { if (it == 0) tag else 7 }

    private fun quantumKey(): ByteArray = ByteArray(2592) { 9 }

    @Test
    fun stripsTheClassicHeader() {
        val key = classicKey()
        assertArrayEquals(key, rawApprovalPublicKey(false, classicPrefix + key))
    }

    @Test
    fun stripsTheQuantumHeader() {
        val key = quantumKey()
        assertArrayEquals(key, rawApprovalPublicKey(true, quantumPrefix + key))
    }

    @Test
    fun rejectsACompressedPoint() {
        assertThrows(IllegalArgumentException::class.java) {
            rawApprovalPublicKey(false, classicPrefix + classicKey(tag = 2))
        }
    }

    @Test
    fun rejectsAnotherHeaderOrLength() {
        assertThrows(IllegalArgumentException::class.java) {
            rawApprovalPublicKey(true, classicPrefix + quantumKey())
        }
        assertThrows(IllegalArgumentException::class.java) {
            rawApprovalPublicKey(false, classicPrefix + classicKey().copyOf(64))
        }
    }
}
