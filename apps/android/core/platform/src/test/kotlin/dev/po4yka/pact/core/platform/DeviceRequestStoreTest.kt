// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.IOException
import javax.crypto.AEADBadTagException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
internal class DeviceRequestStoreTest : KeystoreFixture() {
    private val file = File(directory, "request-state")
    private val empty = byteArrayOf()
    private val next = byteArrayOf(11, 12)

    private fun open() =
        DeviceRequestStore(directory, keys, { deviceIsSecure }, { "23" }) {
            synced += it
        }

    @Test
    fun restoreAcrossHandlesWithStaleWriteAndRollbackRejection() {
        val first = open()
        assertArrayEquals(empty, first.load())
        first.commit(empty, secret)
        val previous = file.readBytes()
        assertFalse(previous.contentEquals(secret))
        val second = open()
        assertEquals("23", second.bootId())
        assertArrayEquals(secret, second.load())
        assertThrows(IllegalStateException::class.java) { second.commit(empty, next) }
        first.commit(secret, next)
        assertArrayEquals(next, second.load())
        assertEquals(listOf(directory, directory, directory), synced)
        assertEquals(1, keys.keys.size)
        file.writeBytes(previous)
        assertThrows(IllegalStateException::class.java) { first.load() }
    }

    @Test
    fun corruptionOrLossCannotResetTrust() {
        val store = open()
        store.commit(empty, secret)
        val bytes = file.readBytes()
        bytes[bytes.lastIndex]++
        file.writeBytes(bytes)
        assertThrows(AEADBadTagException::class.java) { store.load() }
        assertThrows(AEADBadTagException::class.java) { store.commit(secret, next) }
        check(file.delete())
        assertThrows(IllegalStateException::class.java) { store.load() }
    }

    @Test
    fun rejectsUnlockedPolicyFailureAndOversizeWrites() {
        val store = open()
        assertThrows(IllegalArgumentException::class.java) { store.commit(empty, empty) }
        assertThrows(IllegalArgumentException::class.java) {
            store.commit(empty, ByteArray(RequestJournal.MAX_ENVELOPE + 1))
        }
        store.commit(empty, secret)
        deviceIsSecure = false
        assertThrows(IllegalStateException::class.java) { store.load() }
        assertThrows(IllegalStateException::class.java) { store.commit(secret, next) }
        deviceIsSecure = true
        assertArrayEquals(secret, store.load())
    }

    @Test
    fun aCrashBeforeTheFirstDataWriteCanResumeOnlyFromTheEmptySlot() {
        val interrupted =
            DeviceRequestStore(directory, keys, { true }, { null }) {
                throw IOException()
            }
        assertThrows(IOException::class.java) { interrupted.commit(empty, secret) }
        keys.create(
            "pact.trial.requests.v2.2",
            dev.po4yka.pact.core.ffi.AccessPolicy.UNLOCKED_DEVICE,
        )
        val nextStore = open()
        assertArrayEquals(empty, nextStore.load())
        nextStore.commit(empty, secret)
        assertArrayEquals(secret, nextStore.load())
        assertEquals(1, keys.keys.size)
    }

    @Test
    fun uncertainCommitDoesNotDeleteThePublishedKey() {
        var writes = 0
        val broken =
            DeviceRequestStore(directory, keys, { true }, { null }) {
                if (++writes == 2) throw IOException()
            }
        assertThrows(IOException::class.java) { broken.commit(empty, secret) }
        assertArrayEquals(secret, open().load())
    }
}
