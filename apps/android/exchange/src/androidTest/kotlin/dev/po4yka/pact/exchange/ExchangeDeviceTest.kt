// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.content.Context
import android.security.keystore.KeyProperties
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.ProtectionLevel
import dev.po4yka.pact.core.ffi.SecretItem
import dev.po4yka.pact.core.ffi.SecureStorage
import dev.po4yka.pact.core.ffi.SecureStorageBridge
import dev.po4yka.pact.core.ffi.generated.VaultBootTime
import dev.po4yka.pact.core.ffi.generated.VaultClockProvider
import dev.po4yka.pact.core.ffi.generated.VaultController
import dev.po4yka.pact.core.ffi.generated.VaultFilesProvider
import dev.po4yka.pact.core.platform.readVaultBootTime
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
import uniffi.approval_exchange.Authorization
import uniffi.approval_exchange.ContactDecision
import uniffi.approval_exchange.Exchange
import uniffi.approval_exchange.ExchangeException
import uniffi.approval_exchange.ExchangeLanguage
import uniffi.approval_exchange.ExchangeNative
import uniffi.approval_exchange.PublicKeys

@RunWith(AndroidJUnit4::class)
class ExchangeDeviceTest {
    @Test
    fun aNewRequestUsesTheRotatedKeyAndReplayIsRejected() = paired { ask, answer ->
        rotate(owner = answer, peer = ask)
        val request = ask.request()
        ask.handoff(request)
        assertTrue(answer.review(request).contains("Test contact check"))
        assertEquals(ask.deadlineSeconds(), answer.deadlineSeconds())
        val reply = answer.reply(true)
        assertArrayEquals(reply, answer.reply(true))
        answer.handoff(reply)
        val result = ask.accept(reply)
        assertEquals(ContactDecision.APPROVED, result.decision)
        assertEquals(64, result.deviceId.replace(" ", "").length)
        assertTrue(!result.trustedDisplay)
        assertThrows(ExchangeException.Stale::class.java) { ask.accept(reply) }
    }

    @Test
    fun updateBlocksRedeliveryButAnEarlierOfflineCopyCanStillArrive() = paired { ask, answer ->
        val request = ask.request()
        ask.handoff(request)
        answer.review(request)
        val deadline = ask.deadlineSeconds()
        val saved = answer.reply(false)
        answer.handoff(saved)
        val offline = answer.resendReply()
        assertArrayEquals(saved, offline)
        answer.handoff(offline)
        rotate(owner = ask, peer = answer)
        assertEquals(deadline, ask.deadlineSeconds())
        assertThrows(ExchangeException.Stale::class.java) { answer.resendReply() }
        assertEquals(ContactDecision.DECLINED, ask.accept(offline).decision)
    }

    @Test
    fun updateClosesAnUnansweredRequest() = paired { ask, answer ->
        val request = ask.request()
        ask.handoff(request)
        answer.review(request)
        rotate(owner = ask, peer = answer)
        assertThrows(ExchangeException.Stale::class.java) { answer.reply(false) }
    }

    private fun rotate(owner: Exchange, peer: Exchange) {
        val offer = owner.rotateKey()
        owner.handoffUpdate(offer)
        val challenge = peer.challengeKey(offer)
        peer.handoffUpdate(challenge)
        val proof = owner.proveKey(challenge)
        owner.handoffUpdate(proof)
        peer.acceptKey(proof)
    }

    private fun paired(exchange: (Exchange, Exchange) -> Unit) {
        val context: Context = ApplicationProvider.getApplicationContext()
        val packages = context.packageManager
        if (!packages.supportsHardwareSigning()) {
            assertThrows(ExchangeException.Unavailable::class.java) {
                SigningKeys(packages).create()
            }
        }
        val root = Files.createTempDirectory(context.noBackupFilesDir.toPath(), "exchange-test")
        try {
            fun start(name: String): Exchange {
                val path = Files.createDirectory(root.resolve(name)).toString()
                return testExchange(path)
            }
            start("ask").use { ask ->
                start("answer").use { answer ->
                    val offer = ask.offer()
                    assertEquals(ask.compare(answer.offer()), answer.compare(offer))
                    val introduction = ask.introduce()
                    assertEquals(ask.inspect(answer.introduce()), answer.inspect(introduction))
                    ask.pair()
                    answer.pair()
                    exchange(ask, answer)
                }
            }
        } finally {
            check(root.toFile().deleteRecursively())
        }
    }
}

/** In-memory signing keys for the separate instrumentation APK. */
internal class TestKeys : ExchangeNative {
    private val approval = SigningPair()
    private val management = SigningPair()

    override fun keys() = approval.keys()

    override fun managementKeys() = management.keys()

    override fun signClassic(message: ByteArray, progress: Authorization) =
        approval.signClassic(message)

    override fun signQuantum(message: ByteArray, progress: Authorization) =
        approval.signQuantum(message)

    override fun signManagementClassic(message: ByteArray, progress: Authorization) =
        management.signClassic(message)

    override fun signManagementQuantum(message: ByteArray, progress: Authorization) =
        management.signQuantum(message)

    override fun clock() = readClock()

    override fun enroll(challenge: ByteArray): List<ByteArray> = emptyList()

    override fun confirm(prompt: String, extra: ByteArray, progress: Authorization): ByteArray =
        throw ExchangeException.Unavailable()

    override fun signConfirmation(): ByteArray = throw ExchangeException.Unavailable()
}

private class SigningPair {
    private val classic =
        KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()
    private val quantum =
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_ML_DSA_87).generateKeyPair()

    fun keys() =
        PublicKeys(
            rawPublicKey(SigningKey.CLASSIC, classic.public.encoded),
            rawPublicKey(SigningKey.QUANTUM, quantum.public.encoded),
        )

    fun signClassic(message: ByteArray): ByteArray =
        Signature.getInstance("SHA256withECDSA")
            .apply {
                initSign(classic.private)
                update(message)
            }
            .sign()

    fun signQuantum(message: ByteArray): ByteArray =
        Signature.getInstance(KeyProperties.KEY_ALGORITHM_ML_DSA_87)
            .apply {
                initSign(quantum.private)
                update(message)
            }
            .sign()
}

internal fun testExchange(path: String): Exchange =
    testVault(path).use { Exchange(TestKeys(), path, it, ExchangeLanguage.ENGLISH) }

internal class TestSlots : SecureStorage {
    private val slots = mutableMapOf<SecretItem, Pair<AccessPolicy, ByteArray>>()

    override fun contains(item: SecretItem) = slots.containsKey(item)

    override fun protect(
        item: SecretItem,
        policy: AccessPolicy,
        secret: ByteArray,
    ): ProtectionLevel {
        check(slots.put(item, policy to secret.copyOf()) == null)
        return ProtectionLevel.TRUSTED_ENVIRONMENT
    }

    override fun open(item: SecretItem, policy: AccessPolicy): ByteArray? =
        slots[item]?.let { (actual, secret) ->
            check(policy == actual)
            secret.copyOf()
        }

    override fun delete(item: SecretItem) {
        slots.remove(item)?.second?.fill(0)
    }
}

internal fun testVault(path: String, storage: TestSlots = TestSlots()): VaultController =
    VaultController(
        path,
        SecureStorageBridge(storage),
        object : VaultFilesProvider {
            override fun protectFiles() = Unit
        },
        object : VaultClockProvider {
            override fun readBootTime(): VaultBootTime? =
                readVaultBootTime(ApplicationProvider.getApplicationContext())?.let {
                    VaultBootTime(it.bootId, it.elapsedMillis)
                }
        },
    )
