// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.SecretItem
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
internal class RequestJournalTest : KeystoreFixture() {
    private val files = DeviceRequestStore(directory, keys, { deviceIsSecure }, { "23" }) {}
    private val legacy = byteArrayOf(0x87.toByte()) + secret
    private val empty = byteArrayOf()
    private val wrapping =
        KeystoreSecureStorage(
            SecretFileStore(directory) {},
            keys,
            authorizer,
            VaultDomain.REQUESTS,
        ) {
            deviceIsSecure
        }

    private fun journal() = RequestJournal({ files }, { wrapping })

    @Test
    fun aFreshPromptIsNecessaryToRecoverTheSameSnapshotAfterLock() {
        val first = journal()
        assertThrows(IllegalStateException::class.java) { first.load() }
        assertTrue(first.beginUnlock()())
        first.commit(empty, secret)
        assertFalse(files.load().contentEquals(secret))
        assertArrayEquals(secret, first.load())
        assertEquals(1, authorizer.calls)
        first.lock()
        assertThrows(IllegalStateException::class.java) { first.load() }
        assertThrows(IllegalStateException::class.java) { first.commit(secret, legacy) }
        val next = journal()
        authorizer.rejection = PactErrorCategory.CANCELLED
        assertFalse(next.beginUnlock()())
        assertThrows(IllegalStateException::class.java) { next.load() }
        authorizer.rejection = null
        assertTrue(next.beginUnlock()())
        assertArrayEquals(secret, next.load())
        assertEquals(3, authorizer.calls)
        assertThrows(IllegalStateException::class.java) { next.commit(empty, legacy) }
        assertThrows(IllegalArgumentException::class.java) {
            next.commit(secret, ByteArray(4 * 1024 * 1024 + 1))
        }
    }

    @Test
    fun reopeningAnUncertainCommitRetiresThePreviousSnapshot() {
        val file = File(directory, "request-state")
        val store = journal()
        assertTrue(store.beginUnlock()())
        store.commit(empty, secret)
        val previous = file.readBytes()
        store.lock()
        val interrupted =
            DeviceRequestStore(directory, keys, { true }, { "23" }) {
                throw IOException()
            }
        val writer = RequestJournal({ interrupted }, { wrapping })
        assertTrue(writer.beginUnlock()())
        assertThrows(IOException::class.java) { writer.commit(secret, legacy) }
        writer.lock()
        assertTrue(store.beginUnlock()())
        assertArrayEquals(legacy, store.load())
        file.writeBytes(previous)
        assertThrows(IllegalStateException::class.java) { store.load() }
    }

    @Test
    fun aCancelledMigrationKeepsThePreviousSnapshotUntilAuthorization() {
        val key = keys.create("pact.trial.requests.v1.1", AccessPolicy.UNLOCKED_DEVICE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        File(directory, "request-state")
            .writeBytes(byteArrayOf(1) + cipher.iv + cipher.doFinal(legacy))
        val store = journal()
        authorizer.rejection = PactErrorCategory.CANCELLED
        assertFalse(store.beginUnlock()())
        assertArrayEquals(legacy, files.load())
        authorizer.rejection = null
        assertTrue(store.beginUnlock()())
        assertFalse(files.load().contentEquals(legacy))
        assertArrayEquals(legacy, store.load())
        store.lock()
        assertTrue(store.beginUnlock()())
        assertArrayEquals(legacy, store.load())
    }

    @Test
    fun aLostOrReplacedSessionKeyNeverOpensTheJournal() {
        val store = journal()
        assertTrue(store.beginUnlock()())
        store.commit(empty, secret)
        store.lock()
        val item = SecretItem.VAULT_DEK_A
        wrapping.delete(item)
        assertThrows(RequestException::class.java) { store.beginUnlock()() }
        assertFalse(wrapping.contains(item))
        wrapping.protect(item, policy, secret)
        assertThrows(RequestException::class.java) { store.beginUnlock()() }
        assertThrows(IllegalStateException::class.java) { store.load() }
    }

    @Test
    fun aLockInvalidatesQueuedAndInFlightUnlocks() {
        val session = journal()
        val queued = session.beginUnlock()
        session.lock()
        assertFalse(queued())
        assertEquals(0, authorizer.calls)
        val target = AtomicReference<RequestJournal>()
        val provider =
            KeystoreSecureStorage(
                SecretFileStore(directory) {},
                keys,
                CipherAuthorizer { cipher ->
                    target.get().lock()
                    cipher
                },
                VaultDomain.REQUESTS,
            ) {
                true
            }
        val late = RequestJournal({ files }, { provider }).also(target::set)
        assertFalse(late.beginUnlock()())
        assertThrows(IllegalStateException::class.java) { late.load() }
    }

    @Test
    fun onlyAnUnpublishedKeyCanBeRecreated() {
        val item = SecretItem.VAULT_DEK_A
        val alias = "dev.po4yka.pact.trial-requests-secure-storage.${item.fileName()}"
        val first = keys.create(alias, policy)
        val store = journal()
        assertTrue(store.beginUnlock()())
        val saved = keys.get(alias)
        assertFalse(first === saved)
        store.commit(empty, secret)
        store.lock()
        SecretFileStore(directory) {}.delete(item)
        assertThrows(RequestException::class.java) { store.beginUnlock()() }
        assertTrue(saved === keys.get(alias))
    }

    @Test
    fun aStorageInitializationFailureIsARequestFailure() {
        val store =
            RequestJournal(
                { throw PactCoreException(PactErrorCategory.STORAGE_FAILURE) },
                { storage },
            )
        val failure = assertThrows(RequestException::class.java) { store.beginUnlock()() }
        assertEquals(RequestFailure.Unavailable, failure.failure)
    }
}
