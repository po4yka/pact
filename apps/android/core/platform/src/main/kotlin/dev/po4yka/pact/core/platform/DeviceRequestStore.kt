// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.KeyguardManager
import android.content.Context
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.RequestStore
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
public class DeviceRequestStore
internal constructor(
    private val directory: File,
    private val keys: WrappingKeys,
    private val secure: () -> Boolean,
    private val boot: () -> String?,
    private val sync: (File) -> Unit = ::fsyncDirectory,
) : RequestStore {
    public constructor(
        context: Context,
    ) : this(
        credentialProtectedNoBackupDirectory(context),
        AndroidKeyStoreWrappingKeys(),
        { context.getSystemService(KeyguardManager::class.java).isDeviceSecure },
        { readVaultBootTime(context)?.bootId },
    )

    private val file = File(directory, "request-state")
    private val policy = AccessPolicy.UNLOCKED_DEVICE

    override fun bootId(): String = boot() ?: process

    override fun load(): ByteArray = synchronized(lock) { read().second }

    override fun commit(expected: ByteArray, next: ByteArray): Unit =
        synchronized(lock) {
            require(next.size in 1..MAX_BYTES)
            val (slot, previous) = read()
            try {
                check(MessageDigest.isEqual(expected, previous))
            } finally {
                previous.fill(0)
            }
            val target = 1 - slot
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
                val saved = read().second
                try {
                    check(MessageDigest.isEqual(saved, next))
                } finally {
                    saved.fill(0)
                }
                if (keys.contains(alias(slot))) keys.delete(alias(slot))
            } finally {
                if (!published) keys.delete(name)
            }
        }

    private fun read(): Pair<Int, ByteArray> {
        check(secure())
        val path = file.toPath()
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            check(!keys.contains(alias(0)) && !keys.contains(alias(1)))
            return 0 to byteArrayOf()
        }
        check(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
        return file.inputStream().use { input ->
            val slot = input.read()
            check(slot == 0 || slot == 1)
            val key = checkNotNull(keys.get(alias(slot)))
            val iv = input.readNBytes(NONCE)
            check(iv.size == NONCE)
            val encrypted = input.readNBytes(MAX_BYTES + TAG)
            check(encrypted.size > TAG && input.read() == -1)
            val cipher = cipher(key)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG * Byte.SIZE_BITS, iv))
            slot to cipher.doFinal(encrypted)
        }
    }

    private fun alias(slot: Int) = "pact.trial.requests.v1.$slot"

    private fun cipher(key: SecretKey): Cipher {
        keys.protectionOf(key).require(policy)
        return Cipher.getInstance("AES/GCM/NoPadding")
    }

    private companion object {
        val lock = Any()
        val process by lazy { "process-${UUID.randomUUID()}" }
        const val MAX_BYTES = 4 * 1024 * 1024
        const val TAG = 16
        const val NONCE = 12
    }
}
