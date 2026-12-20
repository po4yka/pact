// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.NoHandle
import dev.po4yka.pact.core.ffi.generated.trial.TrialArchive
import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import dev.po4yka.pact.core.ffi.generated.trial.TrialExchange
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrialArchiveTest {
    @Test
    fun successfulExportTransfersOwnershipToTheCaller() = runTest {
        val archive = TrackedArchive()
        val session = session(archive)
        session.exportArchive(true).use { assertEquals(0, archive.closes) }
        assertEquals(1, archive.closes)
    }

    @Test
    fun cancellationOnTheReturnToTheCallerClosesTheArchive() = runTest {
        val archive = TrackedArchive()
        val session = session(archive)
        val export = launch {
            val job = coroutineContext.job
            archive.onRead = { job.cancel() }
            session.exportArchive(true)
            error("Cancelled export returned")
        }
        export.join()
        assertTrue(export.isCancelled)
        assertEquals(1, archive.closes)
    }

    @Test
    fun lockingBeforeTheTicketCheckClosesTheArchive() = runTest {
        val archive = TrackedArchive()
        val session = session(archive)
        archive.onRead = session::lock
        val error = runCatching { session.exportArchive(true) }.exceptionOrNull()
        assertEquals(RequestFailure.Cancelled, (error as RequestException).failure)
        assertEquals(1, archive.closes)
    }

    @Test
    fun failedFileReadClosesTheArchiveOnce() = runTest {
        val archive = TrackedArchive()
        archive.onRead = { throw TrialException.Cancelled() }
        val error = runCatching { session(archive).exportArchive(true) }.exceptionOrNull()
        assertEquals(RequestFailure.Cancelled, (error as RequestException).failure)
        assertEquals(1, archive.closes)
    }

    private fun TestScope.session(archive: TrialArchive): TrialRequestSession {
        val exchange =
            object : TrialExchange(NoHandle) {
                override fun exportArchive(haptics: Boolean) = archive

                override fun lock() = Unit
            }
        val store =
            object : RequestStore {
                override fun lock() = Unit

                override fun load(): ByteArray = error("Unexpected read")

                override fun commit(expected: ByteArray, next: ByteArray): Unit =
                    error("Unexpected write")

                override fun bootId(): String = error("Unexpected boot ID request")
            }
        return TrialRequestSession(
            { error("Unexpected signature") },
            StandardTestDispatcher(testScheduler),
            { emptyList() },
            store,
        ) {
            exchange
        }
    }

    private class TrackedArchive : TrialArchive(NoHandle) {
        var closes = 0
        var onRead: () -> Unit = {}

        override fun file(): ByteArray {
            onRead()
            return byteArrayOf(1)
        }

        override fun close() {
            closes++
            super.close()
        }
    }
}
