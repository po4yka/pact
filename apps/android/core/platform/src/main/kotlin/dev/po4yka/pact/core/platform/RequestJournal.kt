// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.content.Context
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestStore
import dev.po4yka.pact.core.ffi.SecretItem
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The system prompt authorizes the Keystore operation for a separate journal key. The rolling
 * device keys still protect each snapshot from rollback. No Rust callback can open a prompt.
 */
public class RequestJournal
internal constructor(
    backend: () -> DeviceRequestStore,
    private val storage: () -> KeystoreSecureStorage,
) : RequestStore {
    public constructor(
        context: Context,
        host: PromptHost,
        title: CharSequence,
        subtitle: CharSequence,
    ) : this(
        { DeviceRequestStore(context) },
        { KeystoreSecureStorage(context, host, title, subtitle, VaultDomain.REQUESTS) },
    )

    private val files by lazy(backend)
    private val active = AtomicReference<Access?>()

    /** Capture the attempt before dispatch. A lock also cancels a queued unlock. */
    public fun beginUnlock(): () -> Boolean {
        val attempt = Access()
        active.getAndSet(attempt)?.retire()
        return { unlock(attempt) }
    }

    private fun unlock(attempt: Access): Boolean {
        return try {
            active.get() === attempt && authorize(attempt, storage())
        } catch (failure: PactCoreException) {
            if (
                failure.category == PactErrorCategory.CANCELLED ||
                    failure.category == PactErrorCategory.LOCKED
            )
                false
            else throw RequestException(RequestFailure.Unavailable)
        } catch (_: Exception) {
            throw RequestException(RequestFailure.Unavailable)
        } finally {
            if (!attempt.ready() && active.compareAndSet(attempt, null)) attempt.retire()
        }
    }

    private fun authorize(attempt: Access, provider: KeystoreSecureStorage): Boolean {
        if (!attempt.start(provider)) return false
        val key = openKey(provider)
        return try {
            if (active.get() === attempt) {
                migrate(key)
                attempt.install(key)
            } else false
        } finally {
            key.fill(0)
        }
    }

    private fun openKey(provider: KeystoreSecureStorage): ByteArray {
        val item = SecretItem.VAULT_DEK_A
        val policy = AccessPolicy.USER_PRESENCE
        provider.recoverUnpublishedJournalKey(files::canInitialize)
        if (provider.contains(item)) return checkNotNull(provider.open(item, policy))
        check(files.canInitialize())
        val key = ByteArray(item.byteCount)
        try {
            SecureRandom().nextBytes(key)
            provider.protect(item, policy, key)
            return key.copyOf()
        } finally {
            key.fill(0)
        }
    }

    /** The first trial format has a seven-element CBOR array under the rotating device key. */
    private fun migrate(key: ByteArray) {
        val previous = files.load()
        try {
            if (previous.firstOrNull() == Envelope.LEGACY) {
                files.commit(previous, Envelope.seal(SecretKeySpec(key, "AES"), previous))
            } else if (previous.isNotEmpty()) {
                Envelope.open(SecretKeySpec(key, "AES"), previous).fill(0)
                files.finishRecovery(previous)
            }
        } finally {
            previous.fill(0)
        }
    }

    override fun lock() {
        active.getAndSet(null)?.retire()
    }

    override fun bootId(): String = files.bootId()

    private fun sessionKey() = checkNotNull(active.get()).key()

    override fun load(): ByteArray = Envelope.open(sessionKey(), files.load())

    override fun commit(expected: ByteArray, next: ByteArray) {
        val key = sessionKey()
        val old = files.load()
        val plain = Envelope.open(key, old)
        try {
            check(MessageDigest.isEqual(plain, expected))
        } finally {
            plain.fill(0)
        }
        files.commit(old, Envelope.seal(key, next))
    }

    private class Access {
        private var retired = false
        private var provider: KeystoreSecureStorage? = null
        private var secret: ByteArray? = null

        @Synchronized
        fun start(storage: KeystoreSecureStorage): Boolean {
            if (retired || provider != null) return false
            provider = storage
            return true
        }

        @Synchronized
        fun install(bytes: ByteArray): Boolean {
            if (retired) return false
            secret = bytes.copyOf()
            return true
        }

        @Synchronized fun ready(): Boolean = secret != null

        @Synchronized fun key() = SecretKeySpec(checkNotNull(secret), "AES")

        @Synchronized
        fun retire() {
            retired = true
            secret?.fill(0)
            secret = null
            provider?.retire()
        }
    }

    private object Envelope {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val LEGACY = 0x87.toByte()
        private const val VERSION: Byte = 1
        private const val IV_BYTES = 12
        private const val HEADER = 1 + IV_BYTES
        private const val TAG_BYTES = 16
        private const val MAX_BYTES = 4 * 1024 * 1024
        const val MAX_ENVELOPE = MAX_BYTES + HEADER + TAG_BYTES

        fun seal(key: SecretKeySpec, bytes: ByteArray): ByteArray {
            require(bytes.size in 1..MAX_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            check(cipher.iv.size == IV_BYTES)
            return byteArrayOf(VERSION) + cipher.iv + cipher.doFinal(bytes)
        }

        fun open(key: SecretKeySpec, bytes: ByteArray): ByteArray {
            if (bytes.isEmpty()) return bytes
            check(bytes.first() == VERSION && bytes.size in (HEADER + TAG_BYTES + 1)..MAX_ENVELOPE)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(TAG_BYTES * Byte.SIZE_BITS, bytes, 1, IV_BYTES),
            )
            return cipher.doFinal(bytes, HEADER, bytes.size - HEADER)
        }
    }

    internal companion object {
        const val MAX_ENVELOPE = Envelope.MAX_ENVELOPE
    }
}
