// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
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
        action.run(1) { error("A stale prompt ran") }
        runCurrent()
        assertEquals(engine.first, model.book.value?.selected)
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
