// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.BiometricKeyProblem
import dev.po4yka.pact.core.ffi.BiometricUse
import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.DeviceChange
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.JournalSnapshot
import dev.po4yka.pact.core.ffi.PaymentField
import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RequestDraft
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestRecord
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.RevocationPreview
import dev.po4yka.pact.core.ffi.SavedContact
import dev.po4yka.pact.core.ffi.SavedDevice
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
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

                override suspend fun applyRevocation(preview: RevocationPreview): Unit =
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
        model.previewRevocation(byteArrayOf(1))
        runCurrent()
        model.applyRevocation(checkNotNull(model.revocation.value))
        runCurrent()
        assertEquals(InboxMessage.StorageFailed, model.state.value.message)
        assertNull(model.book.value)
    }

    @Test
    fun aRevocationRequiresTheExactPreviewAndAnUnlockedDirectory() = runTest {
        val engine = Directory()
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.previewRevocation(null)
        runCurrent()
        assertEquals(InboxMessage.NotRevocation, model.state.value.message)
        assertNull(model.revocation.value)
        model.previewRevocation(byteArrayOf(1))
        runCurrent()
        val cancelled = checkNotNull(model.revocation.value)
        assertEquals("B", cancelled.deviceId)
        model.dismissRevocation(cancelled)
        model.applyRevocation(cancelled)
        runCurrent()
        assertEquals(2, engine.contacts().size)
        model.previewRevocation(byteArrayOf(2))
        runCurrent()
        val old = checkNotNull(model.revocation.value)
        model.lock()
        assertNull(model.revocation.value)
        model.unlock()
        runCurrent()
        model.previewRevocation(byteArrayOf(3))
        runCurrent()
        model.applyRevocation(old)
        runCurrent()
        assertEquals(2, engine.contacts().size)
        model.applyRevocation(checkNotNull(model.revocation.value))
        runCurrent()
        assertEquals(listOf(engine.first), engine.contacts())
        assertEquals(InboxMessage.Revoked, model.state.value.message)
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
    fun aLockBeforeTheRecoveryKeyIsStoredTellsTheUser() = runTest {
        val model = InboxModel(Directory(), backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.recoveryKey.value = "key"
        model.lock()
        assertNull(model.recoveryKey.value)
        assertEquals(InboxMessage.RecoveryKeyLost, model.state.value.message)
        model.lock()
        assertEquals(InboxMessage.RecoveryKeyLost, model.state.value.message)
    }

    @Test
    fun anArchiveSavedAfterALockReportsTheLostKey() = runTest {
        val model = InboxModel(Directory(), backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        val written = CompletableDeferred<String?>()
        model.keepRecoveryKey { written.await() }
        runCurrent()
        model.lock()
        written.complete("key")
        runCurrent()
        assertNull(model.recoveryKey.value)
        assertEquals(InboxMessage.RecoveryKeyLost, model.state.value.message)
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
        val result = model.route.value as RequestRoute.Result
        assertEquals(engine.first.deviceId, result.contact?.deviceId)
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
    fun aLateEditDiscardsThePreviewAndAnOldError() = runTest {
        val editor = PaymentEditor()
        val diagnose: suspend (PaymentInput) -> PaymentField? = {
            error("Unexpected diagnosis for a changed draft")
        }
        val initial = PaymentInput("500", "GEL", "Dana", "Ab010012", "Rent")
        editor.edit(initial)
        editor.check(diagnose) {
            editor.edit(initial.copy(amount = "501"))
            CLAIM
        }
        assertNull(editor.checked)
        editor.check(diagnose) {
            editor.edit(initial)
            throw RequestException(RequestFailure.Rejected)
        }
        assertFalse(editor.error)
        editor.check(diagnose) { CLAIM }
        assertEquals(initial, editor.checked?.draft)
        editor.edit(initial.copy(beneficiary = "Other"))
        assertNull(editor.checked)
    }

    @Test
    fun aRequesterEditedDuringTheCheckDiscardsThePreviewAndAnOldError() = runTest {
        val editor = PaymentEditor(opinion = true)
        editor.edit(PaymentInput("500", "GEL", "Dana", "Ab010012", "Rent"))
        editor.editRequester("A bank officer")
        editor.check({ null }) {
            editor.editRequester("A courier")
            CLAIM
        }
        assertNull(editor.checked)
        editor.check({ null }) {
            editor.editRequester("A bank officer")
            throw RequestException(RequestFailure.Rejected)
        }
        assertFalse(editor.requesterInvalid)
        editor.check({ null }) { throw RequestException(RequestFailure.Unavailable) }
        assertFalse(editor.requesterInvalid)
        assertTrue(editor.error)
    }

    @Test
    fun aDeferredRequestNeedsTheCurrentContactAndExactReviewedPayment() = runTest {
        val directory = Directory()
        val signed = mutableListOf<PaymentInput?>()
        val engine =
            object : PersistentRequests by directory {
                override suspend fun requestDeferred(payment: PaymentInput?): ByteArray {
                    signed.add(payment)
                    return byteArrayOf(1)
                }
            }
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        model.cancel()
        runCurrent()
        val first = checkNotNull(model.book.value)
        model.drafts.sendDeferredCheck(first)
        runCurrent()
        assertEquals(listOf<PaymentInput?>(null), signed)
        model.back()
        model.select(directory.second)
        runCurrent()
        model.cancel()
        runCurrent()
        model.drafts.sendDeferredCheck(first)
        runCurrent()
        assertEquals(1, signed.size)
        model.drafts.payment()
        val screen = model.route.value as RequestRoute.Payment
        val draft = PaymentInput("500", "GEL", "Dana", "Ab010012", "Rent")
        model.drafts.sendPayment(screen, draft, deferred = true)
        runCurrent()
        assertEquals(listOf(null, draft), signed)
    }

    @Test
    fun aRequestWithAnUnknownResultDoesNotGetTheDeadlineOfTheLastOne() = runTest {
        val directory = Directory()
        var saved = false
        val engine =
            object : PersistentRequests by directory {
                override suspend fun requestDeferred(payment: PaymentInput?) = byteArrayOf(1)

                override suspend fun request(): ByteArray {
                    saved = true
                    throw RequestException(RequestFailure.OutcomeUnknown)
                }

                override suspend fun snapshot(requested: SavedContact?) = composed(requested)

                override suspend fun select(contact: SavedContact): ResumedContact =
                    if (saved) ResumedContact(contact, byteArrayOf(2), null, null)
                    else directory.select(contact)
            }
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        model.cancel()
        runCurrent()
        model.drafts.sendDeferredCheck(checkNotNull(model.book.value))
        runCurrent()
        assertEquals(Freshness.Deferred, model.state.value.outgoingDeadline?.freshness)
        model.back()
        model.cancel()
        runCurrent()
        model.sendContactCheck()
        runCurrent()
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        assertTrue(model.state.value.outgoing)
        assertNull(model.state.value.outgoingDeadline)
    }

    @Test
    fun aPaymentAndShareStayBoundToTheSelectedDeviceAndScreen() = runTest {
        val directory = Directory()
        val signedFor = mutableListOf<String?>()
        val engine =
            object : PersistentRequests by directory {
                override suspend fun requestPayment(payment: PaymentInput): ByteArray {
                    signedFor.add(contact())
                    return byteArrayOf(1)
                }
            }
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        val draft = PaymentInput("500", "GEL", "Dana", "Ab010012", "Rent")
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        model.send(SendKind.Request)
        val oldShare = model.route.value as RequestRoute.Send
        model.back()
        model.cancel()
        runCurrent()
        val oldActions = model.inboxActions(model.book.value, false, null)
        model.drafts.payment()
        val oldScreen = model.route.value as RequestRoute.Payment
        assertEquals("Phone · A", oldScreen.contact.label)
        model.back()
        model.select(directory.second)
        runCurrent()
        model.cancel()
        runCurrent()
        oldActions.sendContactCheck()
        runCurrent()
        assertFalse(model.state.value.outgoing)
        model.drafts.payment()
        val selected = model.route.value as RequestRoute.Payment
        assertEquals("Phone · B", selected.contact.label)
        model.drafts.sendPayment(oldScreen, draft)
        runCurrent()
        assertTrue(signedFor.isEmpty())
        model.drafts.sendPayment(selected, draft)
        runCurrent()
        assertEquals(listOf("B"), signedFor)
        assertEquals("Phone · B", (model.route.value as RequestRoute.Send).contact?.label)
        model.deliver(oldShare) { error("Stale share") }
        runCurrent()
        assertTrue(model.route.value is RequestRoute.Send)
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
        model.deliver(model.route.value as RequestRoute.Send) { error("Expired") }
        runCurrent()
        assertEquals(InboxMessage.NotSendable, model.state.value.message)
        assertNull(model.textToSend(SendKind.Request))
    }

    @Test
    fun aReviewOfAStoredKeyIsReadAgainWhenTheUserOpensIt() = runTest {
        val engine = Directory()
        engine.key = BiometricUse.Unusable(BiometricKeyProblem.Off)
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(engine.second)
        runCurrent()
        model.openIncoming()
        runCurrent()
        engine.key = BiometricUse.Unusable(BiometricKeyProblem.Replaced)
        model.back()
        model.openIncoming()
        runCurrent()
        val review = model.route.value as RequestRoute.Review
        assertEquals(engine.key, review.request.biometricKey)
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

/** Reads the getters of a fake, so that the override of one getter also changes its snapshot. */
internal suspend fun PersistentRequests.composed(requested: SavedContact?): JournalSnapshot {
    val devices = contacts()
    val current = if (requested == null) contact() else requested.deviceId
    val found = devices.singleOrNull {
        it.deviceId == current && it.access != ContactAccess.Paused
    }
    val selected = found?.let { select(it) }
    return JournalSnapshot(
        contacts = devices,
        hasIdentity = devices.isNotEmpty() || hasIdentity(),
        remoteStage = "",
        devices = persistentListOf(),
        history = if (selected?.pending == true) history() else persistentListOf(),
        selected = selected,
        paused = requested != null && found != null && selected == null,
    )
}

internal class Directory(private val session: RequestSession = FakeSession()) :
    PersistentRequests, RequestSession by session {
    val first = SavedContact(byteArrayOf(1), "Phone", "A")
    val second = SavedContact(byteArrayOf(2), "Phone", "B")
    private var active: SavedContact? = null
    private var devices = persistentListOf(first, second)
    var saved = persistentListOf<SavedDevice>()
    private var pending = true
    private var reviewing = true

    /** The key of an approval in the review of [second]. */
    var key: BiometricUse = BiometricUse.NotUsed

    /** The contact that a pairing adds. */
    fun add(contact: SavedContact) {
        devices = devices.mutate { it.add(contact) }
    }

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
                if (reviewing) {
                    dev.po4yka.pact.feature.request.request(terms = CLAIM).copy(biometricKey = key)
                } else null,
                null,
            )
        }
    }

    override suspend fun stopExpectingBiometricKey(contact: SavedContact) = Unit

    override suspend fun setAlias(contact: SavedContact, alias: String?) {
        val index = devices.indexOf(contact)
        val renamed =
            SavedContact(
                byteArrayOf((index + 1).toByte()),
                contact.name,
                contact.deviceId,
                localAlias = alias,
            )
        devices = devices.mutate { it[index] = renamed }
    }

    override suspend fun revoke(contact: SavedContact) {
        devices = persistentListOf(*devices.filterNot { it == contact }.toTypedArray())
        active = null
    }

    override suspend fun snapshot(requested: SavedContact?) =
        composed(requested).copy(devices = saved)

    override suspend fun handoff() = byteArrayOf(1).takeIf { active == first && pending }

    override suspend fun remove(device: SavedDevice) {
        saved = persistentListOf(*saved.filterNot { it === device }.toTypedArray())
    }

    override suspend fun cancelPending() {
        if (active == first) pending = false else reviewing = false
    }

    override fun lock() {
        session.lock()
        active = null
    }

    override suspend fun beginPairing() {
        active = null
    }

    override suspend fun history() = persistentListOf<RequestRecord>()

    override suspend fun clearHistory() = error("Unexpected clear")

    override suspend fun diagnosePayment(payment: PaymentInput) = error("Unexpected diagnosis")

    override suspend fun preview(payment: PaymentInput) = error("Unexpected preview")

    override suspend fun preview(action: Consent.Family) = action

    override suspend fun preview(draft: RequestDraft) = error("Unexpected preview")

    override suspend fun requestTerms(draft: RequestDraft, deferred: Boolean) =
        error("Unexpected request")

    override suspend fun target(contact: SavedContact, change: DeviceChange) =
        Consent.Device(change, contact.deviceId, "ABCD")

    override suspend fun requestConsent(terms: Consent) = error("Unexpected consent")

    override suspend fun requestPayment(payment: PaymentInput) = error("Unexpected payment")

    override suspend fun requestDeferred(payment: PaymentInput?) =
        error("Unexpected deferred request")

    override suspend fun selfRevocation() = byteArrayOf(7)

    override suspend fun previewRevocation(event: ByteArray) = RevocationPreview(event, second)

    override suspend fun applyRevocation(preview: RevocationPreview) {
        check(preview.deviceId == second.deviceId)
        revoke(second)
    }
}
