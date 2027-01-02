// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InboxHistoryTest {
    @Test
    fun anUnknownDecisionNeedsExplicitUnlockBeforeHistoryAndNeverSignsTwice() = runTest {
        val session = FakeSession().apply { decisionFailure = DecisionFailure.OutcomeUnknown }
        val directory = Directory(session)
        var allowed = true
        val model = InboxModel(directory, backgroundScope, authorizeDirectory = { allowed })
        model.unlock()
        runCurrent()
        model.select(directory.second)
        runCurrent()
        model.openIncoming()
        runCurrent()
        val review = model.route.value as RequestRoute.Review
        review.flow.select(Decision.Decline)
        runCurrent()
        assertNull(model.book.value)
        assertNull(model.state.value.incoming)
        assertTrue(model.state.value.checkHistoryAfterUnlock)
        model.back()
        allowed = false
        model.unlock()
        runCurrent()
        assertNull(model.book.value)
        assertEquals(RequestRoute.Inbox, model.route.value)
        allowed = true
        model.unlock()
        runCurrent()
        assertEquals(false, (model.route.value as RequestRoute.History).lookup)
        assertEquals(1, session.calls.count { it == "decide" })
        model.lock()
        model.unlock()
        runCurrent()
        assertEquals(RequestRoute.Inbox, model.route.value)
    }

    @Test
    fun onlyTheRequestedDeviceCanOpenItsInboxAfterSelection() = runTest {
        val directory = Directory()
        val model = InboxModel(directory, backgroundScope, authorizeDirectory = { true })
        var opens = 0
        model.unlock()
        runCurrent()
        model.select(directory.second) { opens++ }
        runCurrent()
        assertEquals(1, opens)
        assertEquals(directory.second, model.book.value?.selected)
        model.select(directory.first) { opens++ }
        model.lock()
        runCurrent()
        assertEquals(1, opens)
        assertNull(model.book.value)
    }

    @Test
    fun newRequestsRefreshHistoryWithoutNotificationOptIn() = runTest {
        val directory = Directory()
        var reads = 0
        val engine =
            object : PersistentRequests by directory {
                override suspend fun snapshot(requested: SavedContact?) = composed(requested)

                override suspend fun history() = directory.history().also { reads++ }
            }
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        model.cancel()
        runCurrent()
        val beforeSend = reads
        model.sendContactCheck()
        runCurrent()
        assertTrue(model.route.value is RequestRoute.Send)
        model.back()
        assertTrue(reads > beforeSend)
        model.cancel()
        runCurrent()
        val beforeReview = reads
        model.receivePacket(byteArrayOf(2))
        runCurrent()
        assertTrue(model.route.value is RequestRoute.Review)
        model.back()
        assertTrue(reads > beforeReview)
    }

    @Test
    fun aDeliveryRecheckKeepsTheHistoryCountUntilLock() = runTest {
        val directory = Directory()
        val model = InboxModel(directory, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        model.send(SendKind.Request)
        var shared = false
        model.deliver(model.route.value as RequestRoute.Send) { shared = true }
        runCurrent()
        assertTrue(shared)
        model.back()
        assertEquals(directory.history().size, model.state.value.historyCount)
        model.lock()
        assertNull(model.state.value.historyCount)
    }
}
