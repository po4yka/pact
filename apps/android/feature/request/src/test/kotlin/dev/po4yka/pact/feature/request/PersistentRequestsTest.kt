// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestRecord
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PersistentRequestsTest {
    @Test
    fun revocationIsSeparateBoundedCanonicalText() {
        val maximum = ByteArray(8192) { it.toByte() }
        assertArrayEquals(maximum, RevocationText.decode(RevocationText.encode(maximum)))
        assertNull(RevocationText.decode(RevocationText.encode(ByteArray(8193))))
        assertNull(RevocationText.decode(CapsuleText.encode(maximum)))
        assertNull(RevocationText.decode("pact-revoke1:"))
        assertNull(RevocationText.decode("pact-revoke1:AA=="))
        assertNull(RevocationText.decode("pact-revoke1:AB"))
        assertNull(CapsuleText.decode(RevocationText.encode(maximum)))
    }

    @Test
    fun noImplicitOrRejectedUnlockCanExposeContacts() = runTest {
        var prompts = 0
        val engine = Directory()
        val model =
            InboxModel(
                engine,
                backgroundScope,
                authorizeDirectory = {
                    prompts++
                    false
                },
            )
        model.refresh()
        model.select(engine.first)
        model.journal()
        runCurrent()
        assertEquals(0, prompts)
        assertNull(model.book.value)
        assertEquals(RequestRoute.Inbox, model.route.value)
        model.unlock()
        runCurrent()
        assertEquals(1, prompts)
        assertNull(model.book.value)
        assertEquals(InboxMessage.Locked, model.state.value.message)
    }

    @Test
    fun anUncertainRequestOrRevocationClosesTheDirectoryUntilAnotherUnlock() = runTest {
        val directory = Directory()
        val engine =
            object : PersistentRequests by directory {
                override suspend fun request(): ByteArray =
                    throw RequestException(RequestFailure.OutcomeUnknown)

                override suspend fun applyRevocation(event: ByteArray): Unit =
                    throw RequestException(RequestFailure.OutcomeUnknown)
            }
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        model.cancel()
        runCurrent()
        model.sendContactCheck()
        runCurrent()
        assertEquals(InboxMessage.StorageFailed, model.state.value.message)
        assertNull(model.book.value)
        assertNull(model.textToSend(SendKind.Request))
        model.unlock()
        runCurrent()
        assertTrue(model.book.value != null)
        model.applyRevocation(RevocationText.encode(byteArrayOf(1)))
        runCurrent()
        assertEquals(InboxMessage.StorageFailed, model.state.value.message)
        assertNull(model.book.value)
    }

    @Test
    fun cancellingTheRevocationPromptReportsNoStorageFailure() = runTest {
        val engine =
            object : PersistentRequests by Directory() {
                override suspend fun selfRevocation(): ByteArray =
                    throw RequestException(RequestFailure.Cancelled)
            }
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.exportRevocation()
        runCurrent()
        assertEquals(InboxMessage.PromptCancelled, model.state.value.message)
        assertTrue(model.book.value != null)
        assertEquals(RequestRoute.Inbox, model.route.value)
    }

    @Test
    fun aReplyForAnotherOperationDoesNotRemoveTheRequest() = runTest {
        val engine = Directory()
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(engine.first)
        runCurrent()
        model.paste(CapsuleText.encode(byteArrayOf(2)))
        runCurrent()
        assertTrue(model.route.value is RequestRoute.Result)
        assertEquals(CapsuleText.encode(byteArrayOf(1)), model.textToSend(SendKind.Request))
        model.back()
        model.select(engine.second)
        runCurrent()
        assertEquals(CLAIM, model.state.value.incoming?.terms)
        model.cancel()
        runCurrent()
        assertNull(model.state.value.incoming)
        assertFalse(model.state.value.answer)
    }

    @Test
    fun expiredBytesNeverReachTheShareSheet() = runTest {
        val engine = Directory()
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(engine.first)
        runCurrent()
        model.send(SendKind.Request)
        engine.cancelPending()
        model.deliver(SendKind.Request) { error("Expired") }
        runCurrent()
        assertEquals(InboxMessage.NotSendable, model.state.value.message)
        assertNull(model.textToSend(SendKind.Request))
    }

    @Test
    fun switchingDevicesReplacesRedeliveryBytesAndRestoresReview() = runTest {
        val engine = Directory()
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.refresh()
        runCurrent()
        assertFalse(model.state.value.hasContact)
        model.select(engine.first)
        runCurrent()
        assertEquals(CapsuleText.encode(byteArrayOf(1)), model.textToSend(SendKind.Request))
        model.select(engine.second)
        runCurrent()
        assertNull(model.textToSend(SendKind.Request))
        assertEquals(CLAIM, model.state.value.incoming?.terms)
        model.openIncoming()
        assertTrue(model.route.value is RequestRoute.Review)
        model.lock()
        assertNull(model.book.value)
        assertNull(model.state.value.incoming)
        model.refresh()
        runCurrent()
        assertNull(model.book.value)
        model.unlock()
        runCurrent()
        model.select(engine.first)
        runCurrent()
        model.cancel()
        runCurrent()
        assertNull(model.textToSend(SendKind.Request))
        assertEquals(InboxMessage.Cancelled, model.state.value.message)
        model.revoke(engine.first)
        runCurrent()
        assertEquals(listOf(engine.second), model.book.value?.devices)
        assertFalse(model.state.value.hasContact)
    }
}

internal class Directory : PersistentRequests, RequestSession by FakeSession() {
    val first = SavedContact(byteArrayOf(1), "Phone", "A")
    val second = SavedContact(byteArrayOf(2), "Phone", "B")
    private var active: SavedContact? = null
    private var devices = persistentListOf(first, second)
    private var pending = true
    private var reviewing = true

    override suspend fun accept(reply: ByteArray) = REJECTED_RESULT

    override suspend fun contact(): String? = active?.deviceId

    override suspend fun hasIdentity() = true

    override suspend fun contacts() = devices

    override suspend fun select(contact: SavedContact): ResumedContact {
        active = contact
        return if (contact == first) {
            ResumedContact(first, if (pending) byteArrayOf(1) else null, null, null)
        } else {
            ResumedContact(
                second,
                null,
                if (reviewing) dev.po4yka.pact.feature.request.request(terms = CLAIM) else null,
                null,
            )
        }
    }

    override suspend fun revoke(contact: SavedContact) {
        devices = persistentListOf(*devices.filterNot { it == contact }.toTypedArray())
        active = null
    }

    override suspend fun cancelPending() {
        if (active == first) pending = false else reviewing = false
    }

    override fun lock() {
        active = null
    }

    override suspend fun beginPairing() {
        active = null
    }

    override suspend fun history() = persistentListOf<RequestRecord>()

    override suspend fun clearHistory() = error("Unexpected clear")

    override suspend fun preview(payment: PaymentInput) = error("Unexpected preview")

    override suspend fun requestPayment(payment: PaymentInput) = error("Unexpected payment")

    override suspend fun selfRevocation() = byteArrayOf(7)

    override suspend fun applyRevocation(event: ByteArray) = error("Unexpected code")
}
