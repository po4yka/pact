// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.content.Context
import android.security.keystore.KeyProperties
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.approval_exchange.Exchange
import uniffi.approval_exchange.ExchangeException
import uniffi.approval_exchange.ExchangeNative
import uniffi.approval_exchange.PublicKeys

@RunWith(AndroidJUnit4::class)
class ExchangeDeviceTest {
    @Test
    fun twoSessionsExchangeOneTestRequestAndRejectReplay() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val packages = context.packageManager
        if (!packages.supportsHardwareSigning()) {
            assertThrows(ExchangeException.Unavailable::class.java) {
                SigningKeys(packages).create()
            }
        }
        val root = Files.createTempDirectory(context.noBackupFilesDir.toPath(), "exchange-test")
        try {
            fun start(name: String) =
                Exchange(TestKeys(), Files.createDirectory(root.resolve(name)).toString())
            start("ask").use { ask ->
                start("answer").use { answer ->
                    val offer = ask.offer()
                    assertEquals(ask.compare(answer.offer()), answer.compare(offer))
                    val introduction = ask.introduce()
                    assertEquals(ask.inspect(answer.introduce()), answer.inspect(introduction))
                    ask.pair()
                    answer.pair()
                    val request = ask.request()
                    ask.handoff(request)
                    assertTrue(answer.review(request).contains("Test contact check"))
                    assertEquals(ask.deadlineSeconds(), answer.deadlineSeconds())
                    val reply = answer.reply(true)
                    assertArrayEquals(reply, answer.reply(true))
                    answer.handoff(reply)
                    val result = ask.accept(reply)
                    assertTrue(result.contains("confirmed the test contact check"))
                    assertTrue(result.contains("No trusted display proof"))
                    assertThrows(ExchangeException.Stale::class.java) { ask.accept(reply) }
                }
            }
        } finally {
            check(root.toFile().deleteRecursively())
        }
    }
}

/** In-memory signing keys for the separate instrumentation APK. */
private class TestKeys : ExchangeNative {
    private val classic =
        KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()
    private val quantum =
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_ML_DSA_87).generateKeyPair()

    override fun keys() =
        PublicKeys(
            rawPublicKey(SigningKey.CLASSIC, classic.public.encoded),
            rawPublicKey(SigningKey.QUANTUM, quantum.public.encoded),
        )

    override fun signClassic(message: ByteArray): ByteArray =
        Signature.getInstance("SHA256withECDSA")
            .apply {
                initSign(classic.private)
                update(message)
            }
            .sign()

    override fun signQuantum(message: ByteArray): ByteArray =
        Signature.getInstance(KeyProperties.KEY_ALGORITHM_ML_DSA_87)
            .apply {
                initSign(quantum.private)
                update(message)
            }
            .sign()

    override fun clock() = readClock()

    override fun enroll(challenge: ByteArray): List<ByteArray> = emptyList()

    override fun confirm(prompt: String, extra: ByteArray): ByteArray =
        throw ExchangeException.Unavailable()

    override fun signConfirmation(): ByteArray = throw ExchangeException.Unavailable()
}
