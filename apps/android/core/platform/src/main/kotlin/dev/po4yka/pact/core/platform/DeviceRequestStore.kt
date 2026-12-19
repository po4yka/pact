// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.KeyguardManager
import android.content.Context
import dev.po4yka.pact.core.ffi.AccessPolicy
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The request engine stores one bounded snapshot. Two Keystore slots let the old key stay usable
 * until the new ciphertext is durable. The next commit destroys the inactive key before reusing its
 * slot. All app sessions use the same process lock.
 */
internal class DeviceRequestStore(
    private val directory: File,
    private val keys: WrappingKeys,
    private val secure: () -> Boolean,
    private val boot: () -> String?,
    private val sync: (File) -> Unit = ::fsyncDirectory,
) {
    constructor(
        context: Context,
    ) : this(
        credentialProtectedNoBackupDirectory(context),
        AndroidKeyStoreWrappingKeys(),
        { context.getSystemService(KeyguardManager::class.java).isDeviceSecure },
        { readVaultBootTime(context)?.bootId },
    )

    private val file = File(directory, "request-state")
    private val policy = AccessPolicy.UNLOCKED_DEVICE

    fun bootId(): String = boot() ?: process

    fun load(): ByteArray = synchronized(lock) { read().second }

    /** A version-two slot needs the existing presence key, even if a file is missing. */
    fun canInitialize(): Boolean =
        synchronized(lock) {
            !keys.contains(alias(FIRST)) && !keys.contains(alias(SECOND))
        }

    fun commit(expected: ByteArray, next: ByteArray): Unit =
        synchronized(lock) {
            require(next.size in 1..MAX_BYTES)
            val (slot, previous) = read()
            try {
                check(MessageDigest.isEqual(expected, previous))
            } finally {
                previous.fill(0)
            }
            // Create a durable empty slot before the first data key. If the process exits
            // during key creation, the next writer can distinguish first use from file loss.
            if (slot == ABSENT) publish(EMPTY, byteArrayOf())
            val target = if (slot == FIRST) SECOND else FIRST
            publish(target, next)
            val saved = read().second
            try {
                check(MessageDigest.isEqual(saved, next))
            } finally {
                saved.fill(0)
            }
            inactiveAliases(target).forEach(keys::delete)
        }

    /**
     * A crash after rename can leave the previous key usable. Retire it only after authentication
     * of both layers and a successful directory sync.
     */
    fun finishRecovery(authenticated: ByteArray): Unit =
        synchronized(lock) {
            val (slot, saved) = read()
            try {
                check(slot in FIRST..SECOND && MessageDigest.isEqual(saved, authenticated))
            } finally {
                saved.fill(0)
            }
            val stale = inactiveAliases(slot)
            if (stale.isNotEmpty()) {
                sync(directory)
                stale.forEach(keys::delete)
            }
        }

    private fun inactiveAliases(current: Int) =
        (0..EMPTY).filter { it != current }.map(::alias).filter(keys::contains)

    private fun publish(target: Int, next: ByteArray) {
        val name = alias(target)
        if (keys.contains(name)) keys.delete(name)
        val key = keys.create(name, policy)
        var published = false
        try {
            val cipher = cipher(key)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            check(cipher.iv.size == NONCE)
            val temporary = File.createTempFile("request-", ".tmp", directory)
            try {
                FileOutputStream(temporary).use { output ->
                    output.write(target)
                    output.write(cipher.iv)
                    output.write(cipher.doFinal(next))
                    output.fd.sync()
                }
                check(temporary.renameTo(file))
                published = true
                sync(directory)
            } finally {
                temporary.delete()
            }
        } finally {
            if (!published) keys.delete(name)
        }
    }

    private fun read(): Pair<Int, ByteArray> {
        check(secure())
        val path = file.toPath()
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            check(!keys.contains(alias(0)) && !keys.contains(alias(1)) && canInitialize())
            return ABSENT to byteArrayOf()
        }
        check(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
        return file.inputStream().use { input ->
            val slot = input.read()
            check(slot in 0..EMPTY)
            val key = checkNotNull(keys.get(alias(slot)))
            val iv = input.readNBytes(NONCE)
            check(iv.size == NONCE)
            val encrypted = input.readNBytes(MAX_BYTES + TAG)
            check(input.read() == -1)
            check(if (slot == EMPTY) encrypted.size == TAG else encrypted.size > TAG)
            val cipher = cipher(key)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG * Byte.SIZE_BITS, iv))
            slot to cipher.doFinal(encrypted)
        }
    }

    private fun alias(slot: Int) =
        if (slot < FIRST) "pact.trial.requests.v1.$slot" else "pact.trial.requests.v2.$slot"

    private fun cipher(key: SecretKey): Cipher {
        keys.protectionOf(key).require(policy)
        return Cipher.getInstance("AES/GCM/NoPadding")
    }

    private companion object {
        val lock = Any()
        val process by lazy { "process-${UUID.randomUUID()}" }
        const val ABSENT = -1
        const val FIRST = 2
        const val SECOND = 3
        const val EMPTY = 4
        const val MAX_BYTES = RequestJournal.MAX_ENVELOPE
        const val TAG = 16
        const val NONCE = 12
    }
}
