// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.AuthorizationStep
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.OperationId
import dev.po4yka.pact.core.ffi.PairingChoice
import dev.po4yka.pact.core.ffi.PairingProgress
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.QrKind
import dev.po4yka.pact.core.ffi.QrParts
import dev.po4yka.pact.core.ffi.QrReader
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.ResponseResult
import dev.po4yka.pact.core.ffi.SavedContact
import dev.po4yka.pact.core.ffi.SignedAnswer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val REQUEST_BYTES = byteArrayOf(1, 2, 3)
private val ANSWER_BYTES = byteArrayOf(9, 8, 7)

private fun preparedRequest(): PreparedRequest = request()

internal class FakeSession : RequestSession {
    var contact: String? = "device"
    var rejectNext = false
    var decisionFailure: DecisionFailure? = null
    var closesOnError = false
    var locked = 0
    val calls = mutableListOf<String>()

    private fun <T> guarded(name: String, value: () -> T): T {
        calls += name
        if (rejectNext) {
            rejectNext = false
            contact = null
            throw RequestException(RequestFailure.Rejected)
        }
        return value()
    }

    override suspend fun contact(): String? = contact

    override suspend fun request(): ByteArray = guarded("request") { REQUEST_BYTES.copyOf() }

    override suspend fun review(capsule: ByteArray): PreparedRequest =
        guarded("review") { preparedRequest() }

    override suspend fun accept(reply: ByteArray): ResponseResult =
        guarded("accept") { confirmedResult() }

    override var deviceName = "Test phone"

    override fun normalizedDeviceName(name: String): String? = name.trim().ifEmpty { null }

    override suspend fun currentPairing(): PairingProgress? = null

    override suspend fun startPairing(choice: PairingChoice): PairingProgress =
        throw RequestException(RequestFailure.Internal)

    override suspend fun joinPairing(choice: PairingChoice, packet: ByteArray): PairingProgress =
        throw RequestException(RequestFailure.Unavailable)

    override suspend fun receivePairing(packet: ByteArray): PairingProgress =
        throw RequestException(RequestFailure.Unavailable)

    override suspend fun confirmPairing(): PairingProgress =
        throw RequestException(RequestFailure.Unavailable)

    override suspend fun closePairing() = Unit

    override fun qrParts(kind: QrKind, bytes: ByteArray): QrParts =
        throw RequestException(RequestFailure.Unavailable)

    override fun qrReader(kind: QrKind): QrReader =
        throw RequestException(RequestFailure.Unavailable)

    override fun lock() {
        locked++
        contact = null
    }

    override suspend fun decide(
        operationId: OperationId,
        decision: Decision,
        onStep: (AuthorizationStep) -> Unit,
    ): SignedAnswer {
        calls += "decide"
        decisionFailure?.let {
            if (closesOnError) contact = null
            throw DecisionException(it)
        }
        return SignedAnswer(ANSWER_BYTES, decision)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class InboxModelTest {
    private lateinit var scope: CoroutineScope

    private fun model(session: FakeSession, carrier: CarrierExplanation = CarrierExplanation()) =
        InboxModel(session, scope, carrier)

    private fun runModelTest(body: suspend TestScope.() -> Unit) = runTest {
        scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        try {
            body()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aPastedTextIsReviewedWhenNoRequestOfThisDeviceWaits() = runModelTest {
        val session = FakeSession()
        val model = model(session)
        model.paste(CapsuleText.encode(REQUEST_BYTES))
        advanceUntilIdle()
        assertEquals(listOf("review"), session.calls)
        assertTrue(model.route.value is RequestRoute.Review)
        assertTrue(model.state.value.incoming != null)
    }

    @Test
    fun aPastedTextIsTheAnswerWhenARequestOfThisDeviceWaits() = runModelTest {
        val session = FakeSession()
        val model = model(session)
        model.refresh()
        advanceUntilIdle()
        model.sendContactCheck()
        advanceUntilIdle()
        model.paste(CapsuleText.encode(ANSWER_BYTES))
        advanceUntilIdle()
        assertEquals(listOf("request", "accept"), session.calls)
        assertTrue(model.route.value is RequestRoute.Result)
        assertFalse(model.state.value.outgoing)
    }

    @Test
    fun aContactCheckKeepsTheBytesForTheSendScreen() = runModelTest {
        val model = model(FakeSession())
        model.refresh()
        advanceUntilIdle()
        model.sendContactCheck()
        advanceUntilIdle()
        assertEquals(RequestRoute.Send(SendKind.Request), model.route.value)
        assertTrue(model.state.value.outgoing)
        assertEquals(CapsuleText.encode(REQUEST_BYTES), model.textToSend(SendKind.Request))
    }

    @Test
    fun aContactCheckNeedsAContact() = runModelTest {
        val session = FakeSession().apply { contact = null }
        val model = model(session)
        model.refresh()
        advanceUntilIdle()
        model.sendContactCheck()
        advanceUntilIdle()
        assertTrue(session.calls.isEmpty())
    }

    @Test
    fun aRejectedTextGivesTheMessageAndDropsTheContact() = runModelTest {
        val session = FakeSession()
        val model = model(session)
        model.refresh()
        advanceUntilIdle()
        assertTrue(model.state.value.hasContact)
        session.rejectNext = true
        model.paste(CapsuleText.encode(REQUEST_BYTES))
        advanceUntilIdle()
        assertEquals(InboxMessage.CouldNotOpen, model.state.value.message)
        assertFalse(model.state.value.hasContact)
        assertEquals(RequestRoute.Inbox, model.route.value)
    }

    @Test
    fun aTextWithoutThePrefixGivesTheMessageAndCallsNothing() = runModelTest {
        val session = FakeSession()
        val model = model(session)
        model.paste("hello")
        model.paste(null)
        advanceUntilIdle()
        assertEquals(InboxMessage.NothingUsable, model.state.value.message)
        assertTrue(session.calls.isEmpty())
        model.dismissMessage()
        assertNull(model.state.value.message)
    }

    @Test
    fun lockEndsTheSessionAndClearsEverything() = runModelTest {
        val session = FakeSession()
        val model = model(session)
        model.refresh()
        advanceUntilIdle()
        model.sendContactCheck()
        advanceUntilIdle()
        model.lock()
        assertEquals(1, session.locked)
        assertEquals(InboxState(), model.state.value)
        assertEquals(RequestRoute.Inbox, model.route.value)
        assertNull(model.textToSend(SendKind.Request))
    }

    @Test
    fun aSignedAnswerStaysForTheSendUntilTheNextReview() = runModelTest {
        val session = FakeSession()
        val model = model(session)
        model.paste(CapsuleText.encode(REQUEST_BYTES))
        advanceUntilIdle()
        val review = model.route.value as RequestRoute.Review
        review.flow.select(Decision.Decline)
        advanceUntilIdle()
        assertTrue(model.state.value.answer)
        assertEquals(
            SentDeadline(review.request.freshness, review.request.expiresAt),
            model.state.value.answerDeadline,
        )
        assertNull(model.state.value.incoming)
        assertArrayEquals(
            ANSWER_BYTES,
            checkNotNull(model.textToSend(SendKind.Answer)).removePrefix("pact1:").let {
                java.util.Base64.getUrlDecoder().decode(it)
            },
        )
        model.reviewAgain()
        assertEquals(RequestRoute.Inbox, model.route.value)
        model.paste(CapsuleText.encode(REQUEST_BYTES))
        advanceUntilIdle()
        assertFalse(model.state.value.answer)
    }

    @Test
    fun reviewAgainPreparesTheKeptCapsuleAfterAFailure() = runModelTest {
        val session = FakeSession().apply { decisionFailure = DecisionFailure.Cancelled }
        val model = model(session)
        model.paste(CapsuleText.encode(REQUEST_BYTES))
        advanceUntilIdle()
        (model.route.value as RequestRoute.Review).flow.select(Decision.Decline)
        advanceUntilIdle()
        model.reviewAgain()
        advanceUntilIdle()
        assertEquals(listOf("review", "decide", "review"), session.calls)
        assertTrue(model.route.value is RequestRoute.Review)
    }

    @Test
    fun theBackActionLeavesTheReviewAndTheRequestStaysInTheInbox() = runModelTest {
        val session = FakeSession()
        val model = model(session)
        model.paste(CapsuleText.encode(REQUEST_BYTES))
        advanceUntilIdle()
        model.back()
        assertEquals(RequestRoute.Inbox, model.route.value)
        assertTrue(model.state.value.incoming != null)
        model.openIncoming()
        assertTrue(model.route.value is RequestRoute.Review)
        assertEquals(listOf("review"), session.calls)
    }

    @Test
    fun onlyTheDisplayedInboxRequestExpiresAtItsDeadline() = runModelTest {
        val model = model(FakeSession())
        model.paste(CapsuleText.encode(REQUEST_BYTES))
        advanceUntilIdle()
        val incoming = checkNotNull(model.state.value.incoming)
        model.expireIncoming(incoming, incoming.expiresAt)
        assertTrue(model.route.value is RequestRoute.Review)
        model.back()
        model.expireIncoming(incoming, incoming.expiresAt.minusMillis(1))
        assertEquals(incoming, model.state.value.incoming)
        model.expireIncoming(incoming, incoming.expiresAt)
        advanceUntilIdle()
        assertNull(model.state.value.incoming)
        assertTrue(model.state.value.hasContact)
        assertEquals(InboxMessage.Expired, model.state.value.message)
    }

    @Test
    fun aSavedRequestThatExpiresInTheListLeavesAMessage() = runModelTest {
        val directory = Directory(FakeSession())
        val model = InboxModel(directory, scope, authorizeDirectory = { true })
        model.unlock()
        advanceUntilIdle()
        model.select(directory.first)
        advanceUntilIdle()
        model.cancel()
        advanceUntilIdle()
        model.receivePacket(REQUEST_BYTES.copyOf())
        advanceUntilIdle()
        model.back()
        val incoming = checkNotNull(model.state.value.incoming)
        model.expireIncoming(incoming, incoming.expiresAt)
        advanceUntilIdle()
        assertEquals(InboxMessage.Expired, model.state.value.message)
        model.lock()
    }

    @Test
    fun closingAnExpiredReviewReadsTheSavedContactBeforeTheNextRequest() = runModelTest {
        val session = FakeSession()
        val directory = Directory(session)
        val historyReady = CompletableDeferred<Unit>()
        val engine =
            object : PersistentRequests by directory {
                override suspend fun snapshot(requested: SavedContact?) = composed(requested)

                override suspend fun history() =
                    directory.history().also { if ("review" in session.calls) historyReady.await() }
            }
        val model = InboxModel(engine, scope, authorizeDirectory = { true })
        model.unlock()
        advanceUntilIdle()
        model.select(directory.first)
        advanceUntilIdle()
        model.cancel()
        advanceUntilIdle()
        model.receivePacket(REQUEST_BYTES.copyOf())
        advanceUntilIdle()
        val review = model.route.value as RequestRoute.Review
        review.flow.expire()
        model.back()
        advanceUntilIdle()
        assertEquals(RequestRoute.Inbox, model.route.value)
        assertNull(model.state.value.incoming)
        historyReady.complete(Unit)
        advanceUntilIdle()
        assertEquals(directory.first, model.book.value?.selected)
        model.sendContactCheck()
        advanceUntilIdle()
        assertEquals(listOf("review", "request"), session.calls)
    }

    @Test
    fun theCarrierExplanationIsPendingUntilMarkedAndALockKeepsTheMark() = runModelTest {
        val model = model(FakeSession())
        assertTrue(model.carrierExplanationPending)
        model.markCarrierExplained()
        model.lock()
        assertFalse(model.carrierExplanationPending)
    }

    @Test
    fun aNewModelOfTheSameProcessKeepsTheCarrierMark() = runModelTest {
        val carrier = CarrierExplanation()
        model(FakeSession(), carrier).markCarrierExplained()
        assertFalse(model(FakeSession(), carrier).carrierExplanationPending)
    }

    @Test
    fun aFailureOnAClosedSessionDropsTheRequestAndHidesReviewAgain() = runModelTest {
        val session =
            FakeSession().apply {
                decisionFailure = DecisionFailure.Cancelled
                closesOnError = true
            }
        val model = model(session)
        model.paste(CapsuleText.encode(REQUEST_BYTES))
        advanceUntilIdle()
        (model.route.value as RequestRoute.Review).flow.select(Decision.Decline)
        advanceUntilIdle()
        assertNull(model.state.value.incoming)
        assertFalse(model.state.value.hasContact)
        assertTrue(model.route.value is RequestRoute.Review)
        model.reviewAgain()
        advanceUntilIdle()
        assertEquals(RequestRoute.Inbox, model.route.value)
        assertEquals(listOf("review", "decide"), session.calls)
    }

    @Test
    fun anUncertainDecisionCannotReopenEvenIfTheContactStaysOpen() = runModelTest {
        val session = FakeSession().apply { decisionFailure = DecisionFailure.OutcomeUnknown }
        val model = model(session)
        model.paste(CapsuleText.encode(REQUEST_BYTES))
        advanceUntilIdle()
        (model.route.value as RequestRoute.Review).flow.select(Decision.Decline)
        advanceUntilIdle()
        assertNull(model.state.value.incoming)
        model.back()
        model.reviewAgain()
        advanceUntilIdle()
        assertEquals(RequestRoute.Inbox, model.route.value)
        assertEquals(listOf("review", "decide"), session.calls)
    }

    @Test
    fun aFailureOnAnOpenSessionKeepsTheRequestForReviewAgain() = runModelTest {
        val session = FakeSession().apply { decisionFailure = DecisionFailure.Cancelled }
        val model = model(session)
        model.paste(CapsuleText.encode(REQUEST_BYTES))
        advanceUntilIdle()
        (model.route.value as RequestRoute.Review).flow.select(Decision.Decline)
        advanceUntilIdle()
        assertTrue(model.state.value.incoming != null)
        assertTrue(model.state.value.hasContact)
    }

    @Test
    fun aContactCheckIsNotMadeWhileARequestOfThePeerIsOpen() = runModelTest {
        val session = FakeSession()
        val model = model(session)
        model.paste(CapsuleText.encode(REQUEST_BYTES))
        advanceUntilIdle()
        model.back()
        model.sendContactCheck()
        advanceUntilIdle()
        assertEquals(listOf("review"), session.calls)
        assertFalse(model.state.value.outgoing)
        assertEquals(RequestRoute.Inbox, model.route.value)
    }

    @Test
    fun eachUserActionRemovesTheMessage() = runModelTest {
        val model = model(FakeSession())
        model.refresh()
        advanceUntilIdle()
        val actions =
            listOf<() -> Unit>(
                { model.sendContactCheck() },
                { model.paste(CapsuleText.encode(REQUEST_BYTES)) },
                { model.openIncoming() },
                { model.send(SendKind.Request) },
                { model.reviewAgain() },
            )
        actions.forEach { action ->
            model.paste("hello")
            assertEquals(InboxMessage.NothingUsable, model.state.value.message)
            action()
            assertNull(model.state.value.message)
            advanceUntilIdle()
        }
    }
}
