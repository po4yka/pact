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
        return items[item]?.second?.copyOf()
    }

    override fun delete(item: SecretItem) {
        rejection?.let { throw PactCoreException(it) }
        items.remove(item)
    }
}

/** The value that the transfer moves for an item of [size] bytes. */
private fun pattern(size: Int) = ByteArray(size) { it.toByte() }

private class TestTransfer : SlotTransfer {
    var taken: ByteArray? = null
    var supplied: ByteArray? = null

    override fun read(id: ULong, destination: ByteArray) {
        assertEquals(1uL, id)
        pattern(destination.size).copyInto(destination)
        taken = destination
    }

    override fun write(id: ULong, source: ByteArray) {
        assertEquals(2uL, id)
        assertArrayEquals(pattern(source.size), source)
        supplied = source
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
                VaultFileAccess(
                    { throw AssertionError("cancelled work opened files") },
                    { throw AssertionError("cancelled work touched files") },
                ),
                MemoryStorage(),
                { throw AssertionError("cancelled work accessed the clock") },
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
        val vault =
            rustVaultSession(
                dispatcher,
                VaultFileAccess(
                    { throw IOException("native detail") },
                    { throw AssertionError("files were touched without a controller") },
                ),
                MemoryStorage(),
                { throw AssertionError("clock was read without a controller") },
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
        val slots = TestTransfer()
        val failure =
            assertThrows(PactException.InternalFailure::class.java) {
                SecureStorageBridge(storage, slots)
                    .protectItem(
                        GeneratedSecretItem.VAULT_DEK_A,
                        GeneratedAccessPolicy.USER_PRESENCE,
                        1uL,
                    )
            }
        assertNull(failure.cause)
        assertEquals(PactException.InternalFailure().message, failure.message)
        assertArrayEquals(ByteArray(SecureStorage.ITEM_BYTES), slots.taken)
    }

    @Test
    fun theBridgeMovesTheValuesOfEachCall() {
        val storage = MemoryStorage()
        val slots = TestTransfer()
        val bridge = SecureStorageBridge(storage, slots)

        assertEquals(
            GeneratedProtectionLevel.TRUSTED_ENVIRONMENT,
            bridge.protectItem(
                GeneratedSecretItem.VAULT_DEK_A,
                GeneratedAccessPolicy.USER_PRESENCE,
                1uL,
            ),
        )
        assertEquals(
            AccessPolicy.USER_PRESENCE,
            storage.items.getValue(SecretItem.VAULT_DEK_A).first,
        )
        assertArrayEquals(ByteArray(SecureStorage.ITEM_BYTES), slots.taken)
        assertEquals(true, bridge.containsItem(GeneratedSecretItem.VAULT_DEK_A))
        assertEquals(
            true,
            bridge.openItem(
                GeneratedSecretItem.VAULT_DEK_A,
                GeneratedAccessPolicy.USER_PRESENCE,
                2uL,
            ),
        )
        assertArrayEquals(ByteArray(SecureStorage.ITEM_BYTES), slots.supplied)
        bridge.deleteItem(GeneratedSecretItem.VAULT_DEK_A)
        assertEquals(false, bridge.containsItem(GeneratedSecretItem.VAULT_DEK_A))
        assertEquals(
            false,
            bridge.openItem(
                GeneratedSecretItem.VAULT_DEK_A,
                GeneratedAccessPolicy.USER_PRESENCE,
                3uL,
            ),
        )
    }

    @Test
    fun aMissingNativeSymbolIsATypedInternalFailure() {
        val opened = ByteArray(SecureStorage.ITEM_BYTES) { 7 }
        val storage =
            object : SecureStorage by MemoryStorage() {
                override fun open(item: SecretItem, policy: AccessPolicy): ByteArray = opened
            }
        val unlinked =
            object : SlotTransfer {
                override fun read(id: ULong, destination: ByteArray) {
                    throw UnsatisfiedLinkError("pact_slot_read_v1")
                }

                override fun write(id: ULong, source: ByteArray) {
                    throw UnsatisfiedLinkError("pact_slot_write_v1")
                }
            }
        val bridge = SecureStorageBridge(storage, unlinked)

        val read =
            assertThrows(PactException.InternalFailure::class.java) {
                bridge.protectItem(
                    GeneratedSecretItem.VAULT_DEK_A,
                    GeneratedAccessPolicy.USER_PRESENCE,
                    1uL,
                )
            }
        val write =
            assertThrows(PactException.InternalFailure::class.java) {
                bridge.openItem(
                    GeneratedSecretItem.VAULT_DEK_A,
                    GeneratedAccessPolicy.USER_PRESENCE,
                    2uL,
                )
            }
        assertNull(read.cause)
        assertNull(write.cause)
        assertArrayEquals(ByteArray(SecureStorage.ITEM_BYTES), opened)
    }

    @Test
    fun invalidOpenLengthsAreClearedBeforeNativeAllocation() {
        val cases =
            listOf(0, 31, 33, 72, 1025).map { it to GeneratedSecretItem.VAULT_DEK_A } +
                listOf(0, 32, 71, 73).map { it to GeneratedSecretItem.VAULT_ANCHOR_A }
        for ((size, item) in cases) {
            val bytes = ByteArray(size) { 7 }
            val storage =
                object : SecureStorage by MemoryStorage() {
                    override fun open(item: SecretItem, policy: AccessPolicy): ByteArray = bytes
                }
            val slots = TestTransfer()
            assertThrows(PactException.StorageFailure::class.java) {
                SecureStorageBridge(storage, slots)
                    .openItem(item, GeneratedAccessPolicy.USER_PRESENCE, 2uL)
            }
            assertNull(slots.supplied)
            assertArrayEquals(ByteArray(size), bytes)
        }
    }

    @Test
    fun anAnchorMovesItsOwnLengthInBothDirections() {
        val storage = MemoryStorage()
        val slots = TestTransfer()
        val bridge = SecureStorageBridge(storage, slots)
        bridge.protectItem(
            GeneratedSecretItem.VAULT_ANCHOR_B,
            GeneratedAccessPolicy.UNLOCKED_DEVICE,
            1uL,
        )
        assertArrayEquals(
            pattern(SecureStorage.ANCHOR_BYTES),
            storage.items.getValue(SecretItem.VAULT_ANCHOR_B).second,
        )
        assertArrayEquals(ByteArray(SecureStorage.ANCHOR_BYTES), slots.taken)
        assertEquals(
            true,
            bridge.openItem(
                GeneratedSecretItem.VAULT_ANCHOR_B,
                GeneratedAccessPolicy.UNLOCKED_DEVICE,
                2uL,
            ),
        )
        assertArrayEquals(ByteArray(SecureStorage.ANCHOR_BYTES), slots.supplied)
    }

    @Test
    fun failedTransferClearsTheOpenedSecret() {
        val slots = TestTransfer()
        val failing =
            object : SlotTransfer by slots {
                override fun write(id: ULong, source: ByteArray) {
                    slots.write(id, source)
                    throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
                }
            }
        val bridge = SecureStorageBridge(MemoryStorage(), failing)
        bridge.protectItem(
            GeneratedSecretItem.VAULT_DEK_A,
            GeneratedAccessPolicy.USER_PRESENCE,
            1uL,
        )
        assertThrows(PactException.StorageFailure::class.java) {
            bridge.openItem(
                GeneratedSecretItem.VAULT_DEK_A,
                GeneratedAccessPolicy.USER_PRESENCE,
                2uL,
            )
        }
        assertArrayEquals(ByteArray(SecureStorage.ITEM_BYTES), slots.supplied)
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
                        2uL,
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
