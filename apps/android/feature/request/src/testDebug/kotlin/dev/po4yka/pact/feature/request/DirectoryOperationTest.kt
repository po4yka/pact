// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DirectoryOperationTest {
    @Test
    fun aStalePickerCallbackCannotSignAfterChangingTheSelectedDevice() = runTest {
        val engine = Directory()
        val model = InboxModel(engine, this, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        val action = DirectoryOperation(model, checkNotNull(model.book.value))
        model.select(engine.first)
        runCurrent()
        val selected = model.book.value
        action.run(1) { error("A stale prompt ran") }
        action.refreshOnClose()
        runCurrent()
        assertEquals(selected, model.book.value)
        assertEquals(engine.first, model.book.value?.selected)
    }

    @Test
    fun closingADeviceTaskReloadsTheDirectoryAfterItsFinalWrite() = runTest {
        val directory = Directory()
        val introduced = SavedContact(byteArrayOf(3), "Phone", "C")
        var devices = directory.contacts()
        val engine =
            object : PersistentRequests by directory {
                override suspend fun snapshot(requested: SavedContact?) = composed(requested)

                override suspend fun contacts() = devices
            }
        val model = InboxModel(engine, this, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        val operation = DirectoryOperation(model, checkNotNull(model.book.value))
        val write = CompletableDeferred<Unit>()
        operation.run(1) {
            write.await()
            devices = devices.adding(introduced)
            directory.beginPairing()
        }
        operation.refreshOnClose()
        runCurrent()
        assertEquals(directory.first, model.book.value?.selected)
        write.complete(Unit)
        runCurrent()
        assertEquals(devices, model.book.value?.devices)
        assertNull(checkNotNull(model.book.value).selected)
        assertNull(model.textToSend(SendKind.Request))
    }

    @Test
    fun retryAfterRejectedProofResumesTheSameSelectedContact() = runTest {
        val engine = Directory()
        val model = InboxModel(engine, this, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(engine.first)
        runCurrent()
        val action = DirectoryOperation(model, checkNotNull(model.book.value))
        action.run(1) {
            engine.lock()
            throw RequestException(RequestFailure.Rejected)
        }
        runCurrent()
        var resumed: String? = null
        action.run(1) { resumed = engine.contact() }
        runCurrent()
        assertEquals(engine.first.deviceId, resumed)
    }

    @Test
    fun aCancelledChallengeClearsThePausedSelectionAndKeepsOtherContactsAvailable() = runTest {
        val directory = Directory()
        var paused = false
        val engine =
            object : PersistentRequests by directory {
                override suspend fun snapshot(requested: SavedContact?) = composed(requested)

                override suspend fun select(contact: SavedContact): ResumedContact? {
                    if (paused && contact === directory.first) {
                        directory.beginPairing()
                        return null
                    }
                    return directory.select(contact)
                }
            }
        val model = InboxModel(engine, this, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        assertNotNull(model.textToSend(SendKind.Request))
        val action = DirectoryOperation(model, checkNotNull(model.book.value))
        action.run(1) {
            paused = true
            throw RequestException(RequestFailure.Cancelled)
        }
        runCurrent()
        assertEquals(InboxMessage.RotationPending, model.state.value.message)
        assertNull(checkNotNull(model.book.value).selected)
        assertNull(model.textToSend(SendKind.Request))
        model.select(directory.second)
        runCurrent()
        assertEquals(directory.second, model.book.value?.selected)
        assertNotNull(model.state.value.incoming)
        model.select(directory.first)
        runCurrent()
        assertEquals(InboxMessage.RotationPending, model.state.value.message)
        assertNull(checkNotNull(model.book.value).selected)
        assertNull(model.state.value.incoming)
    }

    @Test
    fun rejectedFilesAreRetryableButAnUncertainCommitLocksTheDirectory() = runTest {
        val model = InboxModel(Directory(), this, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        val action = DirectoryOperation(model, checkNotNull(model.book.value))
        action.run(1) { throw RequestException(RequestFailure.Rejected) }
        runCurrent()
        assertEquals(1, action.notice)
        assertNotNull(model.book.value)
        action.run(2) { throw RequestException(RequestFailure.OutcomeUnknown) }
        runCurrent()
        assertNull(model.book.value)
        assertEquals(InboxMessage.StorageFailed, model.state.value.message)
    }
}
