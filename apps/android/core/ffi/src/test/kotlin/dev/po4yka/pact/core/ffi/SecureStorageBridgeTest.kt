// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.AccessPolicy as GeneratedAccessPolicy
import dev.po4yka.pact.core.ffi.generated.PactException
import dev.po4yka.pact.core.ffi.generated.ProtectionLevel as GeneratedProtectionLevel
import dev.po4yka.pact.core.ffi.generated.SecretItem as GeneratedSecretItem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** A storage in memory that rejects each call with [rejection] when it is set. */
private class MemoryStorage(var rejection: PactErrorCategory? = null) : SecureStorage {
    val items = mutableMapOf<SecretItem, Pair<AccessPolicy, ByteArray>>()

    override fun protect(
        item: SecretItem,
        policy: AccessPolicy,
        secret: ByteArray,
    ): ProtectionLevel {
        rejection?.let { throw PactCoreException(it) }
        items[item] = policy to secret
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
    fun theBridgeMovesTheValuesOfEachCall() {
        val storage = MemoryStorage()
        val bridge = SecureStorageBridge(storage)
        val secret = byteArrayOf(1, 2, 3)

        assertEquals(
            GeneratedProtectionLevel.TRUSTED_ENVIRONMENT,
            bridge.protectItem(
                GeneratedSecretItem.VAULT_DEK,
                GeneratedAccessPolicy.USER_PRESENCE,
                secret,
            ),
        )
        assertEquals(AccessPolicy.USER_PRESENCE, storage.items.getValue(SecretItem.VAULT_DEK).first)
        assertArrayEquals(
            secret,
            bridge.openItem(GeneratedSecretItem.VAULT_DEK, GeneratedAccessPolicy.USER_PRESENCE),
        )
        bridge.deleteItem(GeneratedSecretItem.VAULT_DEK)
        assertNull(
            bridge.openItem(GeneratedSecretItem.VAULT_DEK, GeneratedAccessPolicy.USER_PRESENCE),
        )
    }

    @Test
    fun eachRejectionOfTheStorageReachesTheCoreAsItsCategory() {
        for (category in PactErrorCategory.entries) {
            val bridge = SecureStorageBridge(MemoryStorage(rejection = category))
            val thrown =
                assertThrows(PactException::class.java) {
                    bridge.openItem(
                        GeneratedSecretItem.VAULT_DEK,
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
}
