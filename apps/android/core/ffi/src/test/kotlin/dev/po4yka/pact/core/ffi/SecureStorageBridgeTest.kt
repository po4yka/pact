// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.AccessPolicy as GeneratedAccessPolicy
import dev.po4yka.pact.core.ffi.generated.PactException
import dev.po4yka.pact.core.ffi.generated.ProtectionLevel as GeneratedProtectionLevel
import dev.po4yka.pact.core.ffi.generated.SecretItem as GeneratedSecretItem
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** A storage in memory that rejects each call with [rejection] when it is set. */
private class MemoryStorage(var rejection: PactErrorCategory? = null) : SecureStorage {
    val items = mutableMapOf<SecretItem, Pair<AccessPolicy, ByteArray>>()

    override fun contains(item: SecretItem): Boolean {
        rejection?.let { throw PactCoreException(it) }
        return item in items
    }

    override fun protect(
        item: SecretItem,
        policy: AccessPolicy,
        secret: ByteArray,
    ): ProtectionLevel {
        rejection?.let { throw PactCoreException(it) }
        items[item] = policy to secret.copyOf()
        return ProtectionLevel.TRUSTED_ENVIRONMENT
    }

    override fun open(item: SecretItem, policy: AccessPolicy): ByteArray? {
        rejection?.let { throw PactCoreException(it) }
        return items[item]?.second
    }

    override fun delete(item: SecretItem) {
        rejection?.let { throw PactCoreException(it) }
        items.remove(item)
    }
}

class SecureStorageBridgeTest {
    @Test
    fun cancellingAQueuedVaultCallRetiresTheHandleAndItsPrompt() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var promptRetired = false
        val vault =
            rustVaultSession(
                dispatcher,
                { throw AssertionError("cancelled work opened files") },
                MemoryStorage(),
                { throw AssertionError("cancelled work touched files") },
                { promptRetired = true },
            )
        val operation = launch(start = CoroutineStart.UNDISPATCHED) { vault.unlockVault() }
        operation.cancel()
        operation.join()
        assertEquals(true, promptRetired)
        val error =
            try {
                vault.unlockVault()
                throw AssertionError("retired handle opened a session")
            } catch (failure: PactCoreException) {
                failure.category
            }
        assertEquals(PactErrorCategory.LOCKED, error)
    }

    @Test
    fun aCheckedExceptionEndsTheVaultCallWithInternalFailureAndLocksTheSession() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var promptRetired = false
        // The platform lambda throws a checked exception that callCore does not map, as JNA can.
        val vault =
            rustVaultSession(
                dispatcher,
                { throw IOException("native detail") },
                MemoryStorage(),
                { throw AssertionError("files were touched without a controller") },
                { promptRetired = true },
            )
        val categories =
            List(2) {
                try {
                    vault.unlockVault()
                    throw AssertionError("the vault call succeeded")
                } catch (failure: PactCoreException) {
                    failure.category
                }
            }
        assertEquals(
            listOf(PactErrorCategory.INTERNAL_FAILURE, PactErrorCategory.LOCKED),
            categories,
        )
        assertEquals(true, promptRetired)
    }

    @Test
    fun anUnexpectedExceptionExposesNoNativeDetailsAndClearsTheInput() {
        val storage =
            object : SecureStorage by MemoryStorage() {
                override fun protect(
                    item: SecretItem,
                    policy: AccessPolicy,
                    secret: ByteArray,
                ): ProtectionLevel {
                    error("private provider detail")
                }
            }
        val secret = byteArrayOf(1, 2, 3)
        val failure =
            assertThrows(PactException.InternalFailure::class.java) {
                SecureStorageBridge(storage)
                    .protectItem(
                        GeneratedSecretItem.VAULT_DEK_A,
                        GeneratedAccessPolicy.USER_PRESENCE,
                        secret,
                    )
            }
        assertNull(failure.cause)
        assertEquals(PactException.InternalFailure().message, failure.message)
        assertArrayEquals(ByteArray(3), secret)
    }

    @Test
    fun theBridgeMovesTheValuesOfEachCall() {
        val storage = MemoryStorage()
        val bridge = SecureStorageBridge(storage)
        val secret = byteArrayOf(1, 2, 3)

        assertEquals(
            GeneratedProtectionLevel.TRUSTED_ENVIRONMENT,
            bridge.protectItem(
                GeneratedSecretItem.VAULT_DEK_A,
                GeneratedAccessPolicy.USER_PRESENCE,
                secret,
            ),
        )
        assertEquals(
            AccessPolicy.USER_PRESENCE,
            storage.items.getValue(SecretItem.VAULT_DEK_A).first,
        )
        assertArrayEquals(ByteArray(3), secret)
        assertEquals(true, bridge.containsItem(GeneratedSecretItem.VAULT_DEK_A))
        assertArrayEquals(
            byteArrayOf(1, 2, 3),
            bridge.openItem(GeneratedSecretItem.VAULT_DEK_A, GeneratedAccessPolicy.USER_PRESENCE),
        )
        bridge.deleteItem(GeneratedSecretItem.VAULT_DEK_A)
        assertEquals(false, bridge.containsItem(GeneratedSecretItem.VAULT_DEK_A))
        assertNull(
            bridge.openItem(GeneratedSecretItem.VAULT_DEK_A, GeneratedAccessPolicy.USER_PRESENCE),
        )
    }

    @Test
    fun eachRejectionOfTheStorageReachesTheCoreAsItsCategory() {
        for (category in PactErrorCategory.entries) {
            val bridge = SecureStorageBridge(MemoryStorage(rejection = category))
            val thrown =
                assertThrows(PactException::class.java) {
                    bridge.openItem(
                        GeneratedSecretItem.VAULT_DEK_A,
                        GeneratedAccessPolicy.USER_PRESENCE,
                    )
                }
            assertEquals(category, thrown.toCategory())
        }
    }

    @Test
    fun theLevelsAndPoliciesMapBothWays() {
        for (level in ProtectionLevel.entries) assertEquals(level, level.toGenerated().toModel())
        for (policy in AccessPolicy.entries) assertEquals(policy, policy.toGenerated().toModel())
        assertEquals(SecretItem.entries, GeneratedSecretItem.entries.map { it.toModel() })
    }

    @Test
    fun nativeCancellationKeepsItsCategory() {
        assertThrows(PactException.Cancelled::class.java) {
            bridged<Unit> { throw CancellationException() }
        }
    }
}
