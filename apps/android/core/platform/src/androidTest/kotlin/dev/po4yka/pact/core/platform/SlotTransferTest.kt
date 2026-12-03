// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.ProtectionLevel
import dev.po4yka.pact.core.ffi.SecretItem
import dev.po4yka.pact.core.ffi.SecureStorage
import dev.po4yka.pact.core.ffi.rustPactCore
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the packaged Rust library and JNA using only the public probe value. */
@RunWith(AndroidJUnit4::class)
class SlotTransferTest {
    @Test
    fun theNativeRoundTripClearsBothJvmBuffers() {
        val storage = Probe()
        val level =
            Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
                runBlocking {
                    rustPactCore(dispatcher).probeSecureStorage(storage, AccessPolicy.USER_PRESENCE)
                }
            }
        assertEquals(ProtectionLevel.TRUSTED_ENVIRONMENT, level)
        assertArrayEquals(ByteArray(SecureStorage.ITEM_BYTES), storage.input)
        assertArrayEquals(ByteArray(SecureStorage.ITEM_BYTES), storage.output)
    }

    private class Probe : SecureStorage {
        var input: ByteArray? = null
        var output: ByteArray? = null
        private var saved: ByteArray? = null

        override fun contains(item: SecretItem): Boolean = saved != null

        override fun protect(
            item: SecretItem,
            policy: AccessPolicy,
            secret: ByteArray,
        ): ProtectionLevel {
            check(item == SecretItem.STORAGE_PROBE)
            input = secret
            saved = secret.copyOf()
            return ProtectionLevel.TRUSTED_ENVIRONMENT
        }

        override fun open(item: SecretItem, policy: AccessPolicy): ByteArray? =
            saved?.copyOf()?.also { output = it }

        override fun delete(item: SecretItem) {
            saved = null
        }
    }
}
