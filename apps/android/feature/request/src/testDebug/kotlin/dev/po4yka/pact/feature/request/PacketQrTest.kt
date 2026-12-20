// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.provider.Settings
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.junit.Rule
import org.junit.runner.RunWith
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.QrKind
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PacketQrTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aRetiredRequestCanReceiveAReplyButCannotBeSentAgain() = runTest {
        val directory = Directory()
        val session = FakeSession()
        val engine =
            object : PersistentRequests by directory {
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
