// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.DeviceChange
import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private val EDITED = ProposalDraft.Device(DeviceChange.Admission)
private val DRAFT = PaymentInput("500", "GEL", "Dana", "Ab010012", "Rent")

/** A task of the inbox must not lose the directory or the draft of the user. */
@OptIn(ExperimentalCoroutinesApi::class)
class InboxTaskTest {
    private val directory = Directory()

    private fun TestScope.inbox(api: PersistentRequests, pending: Boolean = false): InboxModel {
        val model = InboxModel(api, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        if (!pending) {
            model.cancel()
            runCurrent()
        }
        return model
    }

    @Test
    fun aCancelOfAnExpiredRequestKeepsTheDirectoryOpen() = runTest {
        val model =
            inbox(
                object : PersistentRequests by directory {
                    override suspend fun cancelPending() {
                        directory.beginPairing()
                        throw RequestException(RequestFailure.Stale)
                    }
                },
                pending = true,
            )
        model.cancel()
        runCurrent()
        assertEquals(directory.first, model.book.value?.selected)
        assertEquals(InboxMessage.NotSendable, model.state.value.message)
    }

    @Test
    fun aCancelWithAStorageFailureStillLocksTheDirectory() = runTest {
        val model =
            inbox(
                object : PersistentRequests by directory {
                    override suspend fun cancelPending() =
                        throw RequestException(RequestFailure.Internal)
                },
                pending = true,
            )
        model.cancel()
        runCurrent()
        assertNull(model.book.value)
        assertEquals(InboxMessage.StorageFailed, model.state.value.message)
    }

    @Test
    fun aCancelledPromptKeepsThePaymentDraftAndTheUserCanSignAgain() = runTest {
        var prompts = 0
        val model =
            inbox(
                object : PersistentRequests by directory {
                    override suspend fun requestPayment(payment: PaymentInput): ByteArray {
                        if (++prompts == 1) throw RequestException(RequestFailure.Cancelled)
                        return byteArrayOf(1)
                    }
                },
            )
        model.drafts.payment()
        val screen = model.route.value as RequestRoute.Payment
        screen.editor.edit(DRAFT)
        model.drafts.sendPayment(screen, DRAFT)
        runCurrent()
        val again = model.route.value as RequestRoute.Payment
        assertSame(screen.editor, again.editor)
        assertEquals(DRAFT, again.editor.input)
        assertNull(model.state.value.message)
        assertFalse(model.sending.value)
        model.drafts.sendPayment(again, DRAFT)
        runCurrent()
        assertTrue(model.route.value is RequestRoute.Send)
    }

    @Test
    fun aCancelledPromptKeepsTheConsentDraft() = runTest {
        val model =
            inbox(
                object : PersistentRequests by directory {
                    override suspend fun requestConsent(terms: Consent) =
                        throw RequestException(RequestFailure.Cancelled)
                },
            )
        model.drafts.propose()
        val screen = model.route.value as RequestRoute.Proposal
        screen.editor.edit(EDITED)
        model.drafts.sendConsent(screen, Consent.Device(DeviceChange.Admission, "A", "ABCD"))
        runCurrent()
        val again = model.route.value as RequestRoute.Proposal
        assertSame(screen.editor, again.editor)
        assertEquals(EDITED, again.editor.draft)
    }

    @Test
    fun backDoesNotLeaveADraftWhileItsPromptIsOpen() = runTest {
        val signature = CompletableDeferred<ByteArray>()
        val model =
            inbox(
                object : PersistentRequests by directory {
                    override suspend fun requestPayment(payment: PaymentInput) = signature.await()
                },
            )
        model.drafts.payment()
        val screen = model.route.value as RequestRoute.Payment
        model.drafts.sendPayment(screen, DRAFT)
        runCurrent()
        assertTrue(model.sending.value)
        model.back()
        assertSame(screen, model.route.value)
        signature.complete(byteArrayOf(1))
        runCurrent()
        assertFalse(model.sending.value)
        assertTrue(model.route.value is RequestRoute.Send)
    }

    @Test
    fun aSecondPasteOfUnknownTextIsANewMessage() = runTest {
        val model = inbox(directory)
        model.paste("unknown")
        val first = model.state.value
        model.paste("unknown")
        assertEquals(InboxMessage.NothingUsable, model.state.value.message)
        assertTrue(first != model.state.value)
    }

    @Test
    fun aLockDuringThePromptEndsTheDraft() = runTest {
        val model =
            inbox(
                object : PersistentRequests by directory {
                    override suspend fun requestPayment(payment: PaymentInput) =
                        CompletableDeferred<ByteArray>().await()
                },
            )
        model.drafts.payment()
        model.drafts.sendPayment(model.route.value as RequestRoute.Payment, DRAFT)
        runCurrent()
        model.lock()
        runCurrent()
        assertFalse(model.sending.value)
        assertEquals(RequestRoute.Inbox, model.route.value)
    }
}
