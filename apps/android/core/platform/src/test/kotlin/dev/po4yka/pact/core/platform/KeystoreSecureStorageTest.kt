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
import java.nio.file.Files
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
private class FakeKeys : WrappingKeys {
    override fun contains(alias: String): Boolean = alias in keys

    val keys = mutableMapOf<String, SecretKey>()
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

    override fun create(alias: String): SecretKey {
        createFailure?.let { throw PactCoreException(it) }
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        keys[alias] = key
        return key
    }

    override fun protectionOf(key: SecretKey): WrappingKeyProtection {
        check(key in keys.values)
        return protection
    }

    override fun get(alias: String): SecretKey? = keys[alias]

    override fun delete(alias: String) {
        keys.remove(alias)
    }
}

/** Authorizes each cipher, or rejects each one with [rejection]. */
private class FakeAuthorizer(var rejection: PactErrorCategory? = null) : CipherAuthorizer {
    var calls = 0

    override fun authorize(cipher: Cipher): Cipher {
        calls += 1
        rejection?.let { throw PactCoreException(it) }
        return cipher
    }
}

@RunWith(AndroidJUnit4::class)
class KeystoreSecureStorageTest {
    private val directory: File = Files.createTempDirectory("secure-storage").toFile()
    private val keys = FakeKeys()
    private val authorizer = FakeAuthorizer()
    private var deviceIsSecure = true
    private val synced = mutableListOf<File>()
    private val storage =
        KeystoreSecureStorage(SecretFileStore(directory) { synced += it }, keys, authorizer) {
            deviceIsSecure
        }
    private val secret = ByteArray(32) { it.toByte() }
    private val policy = AccessPolicy.USER_PRESENCE

    private fun rejection(call: () -> Unit): PactErrorCategory =
        try {
            call()
            throw AssertionError("the call did not throw")
        } catch (exception: PactCoreException) {
            exception.category
        }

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
        // The probe file under the name of the DEK, with the key of the DEK.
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
}
