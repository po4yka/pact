// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.provider.Settings
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.QrKind
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

class PacketQrTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aRetiredRequestCanReceiveAReplyButCannotBeSentAgain() = runTest {
        val directory = Directory()
        val session = FakeSession()
        val engine =
            object : PersistentRequests by directory {
                override suspend fun snapshot(requested: SavedContact?) = composed(requested)

                override suspend fun select(contact: SavedContact) =
                    ResumedContact(contact, null, null, null, pending = true)

                override suspend fun accept(reply: ByteArray) = session.accept(reply)
            }
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        assertEquals(QrKind.Reply, model.state.value.receiveKind)
        assertNull(model.textToSend(SendKind.Request))
        model.send(SendKind.Request)
        model.sendContactCheck()
        runCurrent()
        assertEquals(RequestRoute.Inbox, model.route.value)
        model.receivePacket(byteArrayOf(1))
        runCurrent()
        assertEquals(listOf("accept"), session.calls)
        assertEquals(QrKind.Capsule, model.state.value.receiveKind)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun theInboxIsReadBetweenCodePartsOnlyAfterTheLivePacketChanged() = runTest {
        val directory = Directory()
        var live: ByteArray? = byteArrayOf(1)
        var reads = 0
        val engine =
            object : PersistentRequests by directory {
                override suspend fun snapshot(requested: SavedContact?) =
                    directory.snapshot(requested).also { reads++ }

                override suspend fun handoff() = live
            }
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        model.send(SendKind.Request)
        runCurrent()
        val screen = model.route.value as RequestRoute.Send
        val packet = byteArrayOf(1)
        reads = 0
        repeat(3) { assertTrue(model.stillDelivers(screen, packet)) }
        assertEquals(0, reads)
        live = null
        directory.cancelPending()
        assertFalse(model.stillDelivers(screen, packet))
        assertEquals(1, reads)
        assertEquals(RequestRoute.Inbox, model.route.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aFailedCheckBetweenCodePartsClosesTheDirectory() = runTest {
        val directory = Directory()
        val gate = CompletableDeferred<Unit>()
        val engine =
            object : PersistentRequests by directory {
                override suspend fun handoff(): ByteArray? {
                    gate.await()
                    throw RequestException(RequestFailure.OutcomeUnknown)
                }
            }
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        model.send(SendKind.Request)
        runCurrent()
        val screen = model.route.value as RequestRoute.Send
        val check = async { model.stillDelivers(screen, byteArrayOf(1)) }
        runCurrent()
        assertFalse(model.launchExclusive { error("The check is exclusive") })
        gate.complete(Unit)
        assertFalse(check.await())
        assertNull(model.book.value)
        assertEquals(InboxMessage.StorageFailed, model.state.value.message)
    }

    @Test
    fun onlyAnOutgoingRequestExpectsAReply() {
        assertNull(InboxState().receiveKind)
        val paired = InboxState(hasContact = true)
        assertEquals(QrKind.Capsule, paired.receiveKind)
        assertEquals(SendKind.Request.qrKind, paired.copy(answer = true).receiveKind)
        assertEquals(QrKind.Reply, SendKind.Answer.qrKind)
        assertEquals(SendKind.Answer.qrKind, paired.copy(outgoing = true).receiveKind)
    }
}

@RunWith(AndroidJUnit4::class)
class PacketCameraTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    @Test
    fun cameraDenialCanOpenTheAppSettings() {
        val app = RuntimeEnvironment.getApplication()
        compose.setContent { Themed { CameraSettingsDialog({}) { error("Settings unavailable") } } }
        compose.onNodeWithText("Open settings").performClick()
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:" + app.packageName, intent.dataString)
    }
}
