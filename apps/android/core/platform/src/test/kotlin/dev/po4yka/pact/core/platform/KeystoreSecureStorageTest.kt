// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.ProtectionLevel
import dev.po4yka.pact.core.ffi.SecretItem
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.ProviderException
import java.util.concurrent.CancellationException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** In-memory wrapping keys with injectable KeyInfo properties. */
internal class FakeKeys : WrappingKeys {
    override fun contains(alias: String): Boolean = alias in keys

    val keys = mutableMapOf<String, SecretKey>()
    private val policies = mutableMapOf<SecretKey, AccessPolicy>()
    var createFailure: PactErrorCategory? = null
    var protection =
        WrappingKeyProtection(
            securityLevel = KeyProperties.SECURITY_LEVEL_STRONGBOX,
            authenticationRequired = true,
            hardwareEnforced = true,
            validitySeconds = -1,
            authenticators =
                KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
            unlockedDeviceRequired = true,
        )

    override fun create(alias: String, policy: AccessPolicy): SecretKey {
        createFailure?.let { throw PactCoreException(it) }
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        keys[alias] = key
        policies[key] = policy
        return key
    }

    override fun protectionOf(key: SecretKey): WrappingKeyProtection {
        check(key in keys.values)
        return if (policies[key] == AccessPolicy.UNLOCKED_DEVICE) {
            protection.copy(
                authenticationRequired = false,
                hardwareEnforced = false,
                validitySeconds = 0,
                authenticators = 0,
            )
        } else {
            protection
        }
    }

    override fun get(alias: String): SecretKey? = keys[alias]

    override fun delete(alias: String) {
        keys.remove(alias)
    }
}

/** Authorizes each cipher, or rejects each one with [rejection]. */
internal class FakeAuthorizer(var rejection: PactErrorCategory? = null) : CipherAuthorizer {
    var calls = 0

    override fun authorize(cipher: Cipher): Cipher {
        calls += 1
        rejection?.let { throw PactCoreException(it) }
        return cipher
    }
}

internal abstract class KeystoreFixture {
    protected val directory: File = Files.createTempDirectory("secure-storage").toFile()
    protected val keys = FakeKeys()
    protected val authorizer = FakeAuthorizer()
    protected var deviceIsSecure = true
    protected val synced = mutableListOf<File>()
    protected val storage =
        KeystoreSecureStorage(SecretFileStore(directory) { synced += it }, keys, authorizer) {
            deviceIsSecure
        }
    protected val secret = ByteArray(32) { it.toByte() }
    protected val policy = AccessPolicy.USER_PRESENCE

    protected fun rejection(call: () -> Unit): PactErrorCategory =
        try {
            call()
            throw AssertionError("the call did not throw")
        } catch (exception: PactCoreException) {
            exception.category
        }
}

@RunWith(AndroidJUnit4::class)
internal class KeystoreSecureStorageTest : KeystoreFixture() {
    @Test
    fun presenceReadsOnlyMetadataAndRejectsAnIncompleteSlot() {
        val item = SecretItem.RECIPIENT_SEED_A
        assertFalse(storage.contains(item))
        storage.protect(item, policy, secret)
        val calls = authorizer.calls
        assertTrue(storage.contains(item))
        assertEquals(calls, authorizer.calls)
        keys.keys.clear()
        assertEquals(PactErrorCategory.STORAGE_FAILURE, rejection { storage.contains(item) })
        assertEquals(calls, authorizer.calls)
    }

    @Test
    fun aProtectedSecretOpensAfterTheAuthorization() {
        assertEquals(
            ProtectionLevel.STRONG_BOX,
            storage.protect(SecretItem.VAULT_DEK_A, policy, secret),
        )
        assertArrayEquals(secret, storage.open(SecretItem.VAULT_DEK_A, policy))
        assertEquals(2, authorizer.calls)
    }

    @Test
    fun theFileDoesNotContainTheSecret() {
        storage.protect(SecretItem.VAULT_DEK_A, policy, secret)
        val content = File(directory, "vault-dek.bin").readBytes()
        assertFalse(content.toList().windowed(secret.size).any { it == secret.toList() })
    }

    @Test
    fun aMissingItemOpensAsNullWithoutAPrompt() {
        assertNull(storage.open(SecretItem.VAULT_DEK_A, policy))
        assertEquals(0, authorizer.calls)
    }

    @Test
    fun protectDoesNotReplaceAnItem() {
        storage.protect(SecretItem.VAULT_DEK_A, policy, secret)
        val failure = rejection { storage.protect(SecretItem.VAULT_DEK_A, policy, ByteArray(32)) }
        assertEquals(PactErrorCategory.STORAGE_FAILURE, failure)
        assertArrayEquals(secret, storage.open(SecretItem.VAULT_DEK_A, policy))
    }

    @Test
    fun theDeleteRemovesTheFileAndTheKey() {
        storage.protect(SecretItem.VAULT_DEK_A, policy, secret)
        storage.delete(SecretItem.VAULT_DEK_A)
        assertNull(storage.open(SecretItem.VAULT_DEK_A, policy))
        assertTrue(keys.keys.isEmpty())
        storage.delete(SecretItem.VAULT_DEK_A)
    }

    @Test
    fun anUnlockedDeviceItemShowsNoPromptAndARestoredOlderFileFails() {
        val item = SecretItem.VAULT_ANCHOR_A
        val unlocked = AccessPolicy.UNLOCKED_DEVICE
        val older = ByteArray(72) { 1 }
        assertEquals(ProtectionLevel.STRONG_BOX, storage.protect(item, unlocked, older))
        assertArrayEquals(older, storage.open(item, unlocked))
        val file = File(directory, "vault-anchor-a.bin")
        val saved = file.readBytes()
        storage.delete(item)
        storage.protect(item, unlocked, ByteArray(72) { 2 })
        file.writeBytes(saved)
        assertEquals(PactErrorCategory.STORAGE_FAILURE, rejection { storage.open(item, unlocked) })
        assertEquals(0, authorizer.calls)
        deviceIsSecure = false
        assertEquals(
            PactErrorCategory.UNSUPPORTED_CAPABILITY,
            rejection { storage.open(item, unlocked) },
        )
    }

    @Test
    fun eachPolicyNeedsItsExactKeyRestrictions() {
        val presence = keys.protection
        val unlocked = presence.copy(authenticationRequired = false, authenticators = 0)
        assertEquals(ProtectionLevel.STRONG_BOX, presence.require(AccessPolicy.USER_PRESENCE))
        assertEquals(ProtectionLevel.STRONG_BOX, unlocked.require(AccessPolicy.UNLOCKED_DEVICE))
        for ((protection, policy) in
            listOf(
                presence to AccessPolicy.UNLOCKED_DEVICE,
                unlocked to AccessPolicy.USER_PRESENCE,
                unlocked.copy(unlockedDeviceRequired = false) to AccessPolicy.UNLOCKED_DEVICE,
                presence to AccessPolicy.CURRENT_BIOMETRY,
            )) {
            assertEquals(
                PactErrorCategory.UNSUPPORTED_CAPABILITY,
                rejection { protection.require(policy) },
            )
        }
    }

    @Test
    fun currentBiometryFailsClosed() {
        val protect = rejection {
            storage.protect(SecretItem.VAULT_DEK_A, AccessPolicy.CURRENT_BIOMETRY, secret)
        }
        val open = rejection { storage.open(SecretItem.VAULT_DEK_A, AccessPolicy.CURRENT_BIOMETRY) }
        assertEquals(PactErrorCategory.UNSUPPORTED_CAPABILITY, protect)
        assertEquals(PactErrorCategory.UNSUPPORTED_CAPABILITY, open)
        assertEquals(0, authorizer.calls)
    }

    @Test
    fun protectNeedsASecureLockScreen() {
        deviceIsSecure = false
        val failure = rejection { storage.protect(SecretItem.VAULT_DEK_A, policy, secret) }
        assertEquals(PactErrorCategory.UNSUPPORTED_CAPABILITY, failure)
        assertTrue(keys.keys.isEmpty())
    }

    @Test
    fun aDeclinedPromptLeavesNoItem() {
        authorizer.rejection = PactErrorCategory.CANCELLED
        val failure = rejection { storage.protect(SecretItem.VAULT_DEK_A, policy, secret) }
        assertEquals(PactErrorCategory.CANCELLED, failure)
        assertTrue(keys.keys.isEmpty())
        authorizer.rejection = null
        assertNull(storage.open(SecretItem.VAULT_DEK_A, policy))
    }

    @Test
    fun aDeclinedPromptOnOpenIsARejection() {
        storage.protect(SecretItem.VAULT_DEK_A, policy, secret)
        authorizer.rejection = PactErrorCategory.CANCELLED
        val failure = rejection { storage.open(SecretItem.VAULT_DEK_A, policy) }
        assertEquals(PactErrorCategory.CANCELLED, failure)
    }

    @Test
    fun aStoredPolicyThatDiffersIsRejectedWithoutAPrompt() {
        storage.protect(SecretItem.VAULT_DEK_A, policy, secret)
        val file = File(directory, "vault-dek.bin")
        val bytes = file.readBytes()
        bytes[1] = AccessPolicy.CURRENT_BIOMETRY.code()
        file.writeBytes(bytes)
        val callsBefore = authorizer.calls
        val failure = rejection { storage.open(SecretItem.VAULT_DEK_A, policy) }
        assertEquals(PactErrorCategory.STORAGE_FAILURE, failure)
        assertEquals(callsBefore, authorizer.calls)
    }

    @Test
    fun aFileOfADifferentItemDoesNotDecrypt() {
        storage.protect(SecretItem.VAULT_DEK_A, policy, secret)
        storage.protect(SecretItem.STORAGE_PROBE, policy, ByteArray(32))
        File(directory, "storage-probe.bin").copyTo(File(directory, "vault-dek.bin"), true)
        val failure = rejection { storage.open(SecretItem.VAULT_DEK_A, policy) }
        assertEquals(PactErrorCategory.STORAGE_FAILURE, failure)
    }

    @Test
    fun aChangedCiphertextIsRejected() {
        storage.protect(SecretItem.VAULT_DEK_A, policy, secret)
        val file = File(directory, "vault-dek.bin")
        val bytes = file.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        file.writeBytes(bytes)
        val failure = rejection { storage.open(SecretItem.VAULT_DEK_A, policy) }
        assertEquals(PactErrorCategory.STORAGE_FAILURE, failure)
    }

    @Test
    fun aMissingKeyIsAStorageFailure() {
        storage.protect(SecretItem.VAULT_DEK_A, policy, secret)
        keys.keys.clear()
        val failure = rejection { storage.open(SecretItem.VAULT_DEK_A, policy) }
        assertEquals(PactErrorCategory.STORAGE_FAILURE, failure)
    }

    private fun rejectedProtections(): List<WrappingKeyProtection> =
        with(keys.protection) {
            listOf(
                copy(securityLevel = KeyProperties.SECURITY_LEVEL_SOFTWARE),
                copy(securityLevel = KeyProperties.SECURITY_LEVEL_UNKNOWN),
                copy(authenticationRequired = false),
                copy(hardwareEnforced = false),
                copy(validitySeconds = 1),
                copy(validitySeconds = -2),
                copy(authenticators = KeyProperties.AUTH_DEVICE_CREDENTIAL),
                copy(unlockedDeviceRequired = false),
            )
        }

    @Test
    fun aRejectedWrappingKeyNeverPromptsOrWritesAFile() {
        for (protection in rejectedProtections()) {
            keys.protection = protection
            val failure = rejection { storage.protect(SecretItem.VAULT_DEK_A, policy, secret) }
            assertEquals(protection.toString(), PactErrorCategory.UNSUPPORTED_CAPABILITY, failure)
            assertTrue(keys.keys.isEmpty())
            assertEquals(emptyList<String>(), directory.list()?.toList())
        }
        assertEquals(0, authorizer.calls)
        assertTrue(synced.isEmpty())
    }

    @Test
    fun openChecksTheKeyAgainBeforeAuthorizationAndPreservesTheItem() {
        val original = keys.protection
        storage.protect(SecretItem.VAULT_DEK_A, policy, secret)
        for (protection in rejectedProtections()) {
            keys.protection = protection
            val failure = rejection { storage.open(SecretItem.VAULT_DEK_A, policy) }
            assertEquals(protection.toString(), PactErrorCategory.UNSUPPORTED_CAPABILITY, failure)
        }
        assertEquals(1, authorizer.calls)
        keys.protection = original
        assertArrayEquals(secret, storage.open(SecretItem.VAULT_DEK_A, policy))
    }

    @Test
    fun aTeeKeyWithZeroTimeoutProtectsAndOpens() {
        keys.protection =
            keys.protection.copy(
                securityLevel = KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT,
                validitySeconds = 0,
            )
        assertEquals(
            ProtectionLevel.TRUSTED_ENVIRONMENT,
            storage.protect(SecretItem.VAULT_DEK_A, policy, secret),
        )
        assertArrayEquals(secret, storage.open(SecretItem.VAULT_DEK_A, policy))
    }
}

@RunWith(AndroidJUnit4::class)
internal class KeystoreRecoveryTest : KeystoreFixture() {
    @Test
    fun aWriteSyncsTheDirectoryAndLeavesNoTemporaryFile() {
        storage.protect(SecretItem.VAULT_DEK_A, policy, secret)
        assertEquals(listOf(directory.parentFile, directory), synced)
        assertEquals(listOf("vault-dek.bin"), directory.list()?.toList())
        storage.delete(SecretItem.VAULT_DEK_A)
        assertEquals(listOf(directory.parentFile, directory, directory), synced)
    }

    @Test
    fun aFailedDirectorySyncIsAStorageFailureAndLeavesNoKey() {
        val failing =
            KeystoreSecureStorage(
                SecretFileStore(directory) { throw java.io.IOException("sync") },
                keys,
                authorizer,
            ) {
                true
            }
        val failure = rejection { failing.protect(SecretItem.VAULT_DEK_A, policy, secret) }
        assertEquals(PactErrorCategory.STORAGE_FAILURE, failure)
        assertTrue(keys.keys.isEmpty())
    }

    @Test
    fun aFailedKeyCreationLeavesNoItem() {
        keys.createFailure = PactErrorCategory.UNSUPPORTED_CAPABILITY
        val failure = rejection { storage.protect(SecretItem.VAULT_DEK_A, policy, secret) }
        assertEquals(PactErrorCategory.UNSUPPORTED_CAPABILITY, failure)
        assertTrue(keys.keys.isEmpty())
        assertNull(storage.open(SecretItem.VAULT_DEK_A, policy))
    }

    @Test
    fun failureAfterRenameRollsBackBeforeKeyDeletionAndAllowsRetry() {
        val item = SecretItem.VAULT_DEK_A
        val other = SecretItem.RECIPIENT_SEED_A
        storage.protect(other, policy, secret)
        val target = File(directory, "vault-dek.bin")
        var rolledBack = false
        val files =
            SecretFileStore(directory) { dir ->
                if (dir == directory) {
                    assertEquals(2, keys.keys.size)
                    if (target.exists()) throw IOException("sync after rename")
                    rolledBack = true
                }
            }
        val failing = KeystoreSecureStorage(files, keys, authorizer) { true }
        assertEquals(
            PactErrorCategory.STORAGE_FAILURE,
            rejection { failing.protect(item, policy, secret) },
        )
        assertTrue(rolledBack)
        assertFalse(storage.contains(item))
        assertFalse(File(directory, "vault-dek.tmp").exists())
        storage.protect(item, policy, secret)
        assertArrayEquals(secret, storage.open(item, policy))
        assertArrayEquals(secret, storage.open(other, policy))
    }

    @Test
    fun uncertainFileRemovalPreservesTheKey() {
        val item = SecretItem.VAULT_DEK_A
        val files =
            SecretFileStore(directory) { dir ->
                if (dir == directory) throw IOException("sync")
            }
        val failing = KeystoreSecureStorage(files, keys, authorizer) { true }
        assertEquals(
            PactErrorCategory.STORAGE_FAILURE,
            rejection { failing.protect(item, policy, secret) },
        )
        assertEquals(1, keys.keys.size)
        assertEquals(PactErrorCategory.STORAGE_FAILURE, rejection { storage.contains(item) })
        assertEquals(
            PactErrorCategory.STORAGE_FAILURE,
            rejection { storage.protect(item, policy, secret) },
        )
        assertEquals(PactErrorCategory.STORAGE_FAILURE, rejection { failing.delete(item) })
        assertEquals(1, keys.keys.size)
        storage.delete(item)
        assertFalse(storage.contains(item))
    }

    @Test
    fun invalidLengthAfterRenameRollsBackTheSlot() {
        val item = SecretItem.VAULT_DEK_A
        val target = File(directory, "vault-dek.bin")
        val files =
            SecretFileStore(directory) { dir ->
                if (dir == directory && target.isFile) target.writeBytes(byteArrayOf())
            }
        val failing = KeystoreSecureStorage(files, keys, authorizer) { true }
        assertEquals(
            PactErrorCategory.STORAGE_FAILURE,
            rejection { failing.protect(item, policy, secret) },
        )
        assertFalse(storage.contains(item))
    }

    @Test
    fun aProviderFailureAfterKeyCreationRemovesTheNewKey() {
        val broken =
            object : WrappingKeys by keys {
                override fun create(alias: String, policy: AccessPolicy): SecretKey {
                    keys.create(alias, policy)
                    throw ProviderException("provider detail")
                }
            }
        val failing =
            KeystoreSecureStorage(SecretFileStore(directory) {}, broken, authorizer) { true }
        val item = SecretItem.VAULT_DEK_A
        assertEquals(
            PactErrorCategory.STORAGE_FAILURE,
            rejection { failing.protect(item, policy, secret) },
        )
        assertFalse(storage.contains(item))
        assertEquals(0, authorizer.calls)
    }

    @Test
    fun authenticationFailureDuringOpenIsLockedAndPreservesTheSlot() {
        val locked = CipherAuthorizer {
            throw ProviderException(
                java.security.InvalidKeyException(
                    android.security.keystore.UserNotAuthenticatedException(),
                ),
            )
        }
        val failing = KeystoreSecureStorage(SecretFileStore(directory) {}, keys, locked) { true }
        val item = SecretItem.VAULT_DEK_A
        storage.protect(item, policy, secret)
        assertEquals(PactErrorCategory.LOCKED, rejection { failing.open(item, policy) })
        assertArrayEquals(secret, storage.open(item, policy))
    }

    @Test
    fun cancelledAuthorizationLeavesNoSlot() {
        val cancelled = CipherAuthorizer { throw CancellationException() }
        val failing = KeystoreSecureStorage(SecretFileStore(directory) {}, keys, cancelled) { true }
        val item = SecretItem.VAULT_DEK_A
        assertEquals(
            PactErrorCategory.CANCELLED,
            rejection { failing.protect(item, policy, secret) },
        )
        assertFalse(storage.contains(item))
    }

    @Test
    fun failedInventoryCannotOverwriteAKeyOrClaimAbsence() {
        val item = SecretItem.VAULT_DEK_A
        val broken =
            object : WrappingKeys by keys {
                override fun contains(alias: String): Boolean = throw ProviderException()

                override fun delete(alias: String): Unit = throw ProviderException()
            }
        val failing =
            KeystoreSecureStorage(SecretFileStore(directory) {}, broken, authorizer) { true }
        assertEquals(PactErrorCategory.STORAGE_FAILURE, rejection { failing.contains(item) })
        assertEquals(
            PactErrorCategory.STORAGE_FAILURE,
            rejection { failing.protect(item, policy, secret) },
        )
        assertEquals(PactErrorCategory.STORAGE_FAILURE, rejection { failing.delete(item) })
        assertEquals(0, authorizer.calls)
    }
}
