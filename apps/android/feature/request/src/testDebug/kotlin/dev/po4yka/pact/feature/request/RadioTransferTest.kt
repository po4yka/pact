// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest.permission.BLUETOOTH_ADVERTISE
import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.Manifest.permission.CAMERA
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val CURSOR_OFFSET = 0x0001_0028
private const val LOW_BYTE: Byte = 40

@OptIn(ExperimentalCoroutinesApi::class)
class RadioTransferTest {
    @Test
    fun scanningRequiresBothBluetoothPermissionsAndExplainsCameraDenial() {
        val bluetooth = mapOf(BLUETOOTH_CONNECT to true, BLUETOOTH_SCAN to true)
        val granted = bluetooth + (CAMERA to true)
        assertNull(radioPermissionError(true, granted))
        assertEquals(R.string.radio_denied, radioPermissionError(null, granted))
        assertEquals(R.string.pairing_camera_denied, radioPermissionError(true, bluetooth))
        assertEquals(
            R.string.pairing_camera_denied,
            radioPermissionError(true, bluetooth + (CAMERA to false)),
        )
        assertEquals(R.string.radio_denied, radioPermissionError(true, granted - BLUETOOTH_SCAN))
        assertEquals(R.string.radio_denied, radioPermissionError(true, granted - BLUETOOTH_CONNECT))
        assertEquals(R.string.radio_denied, radioPermissionError(true, emptyMap()))
    }

    @Test
    fun showingTheCodeRequiresConnectAndAdvertiseWithoutCameraAccess() {
        val granted = mapOf(BLUETOOTH_CONNECT to true, BLUETOOTH_ADVERTISE to true)
        assertNull(radioPermissionError(false, granted))
        assertEquals(
            R.string.radio_denied,
            radioPermissionError(false, granted - BLUETOOTH_CONNECT),
        )
        assertEquals(
            R.string.radio_denied,
            radioPermissionError(false, granted + (BLUETOOTH_ADVERTISE to false)),
        )
        assertEquals(R.string.radio_denied, radioPermissionError(false, emptyMap()))
    }

    @Test
    fun stoppingAnInvitationCancelsTheExchangeBeforeDisposalAndPreventsRestart() = runTest {
        val session = RadioSession(false, null)
        var started = false
        val active = launch {
            session.run {
                started = true
                awaitCancellation()
            }
        }
        runCurrent()
        assertTrue(started)
        session.stop()
        assertTrue(active.isCancelled)
        session.run { error("A stopped invitation started again") }
    }

    @Test
    fun expiryWhileWaitingForThePeerPreventsTheFirstFrame() = runTest {
        val engine = Directory()
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(engine.first)
        runCurrent()
        model.send(SendKind.Request)
        val screen = model.route.value as RequestRoute.Send
        val session = RadioSession(false) { checkNotNull(model.awaitPacket(screen)) }
        runCurrent()
        engine.cancelPending()
        session.run {
            val failed = runCatching { checkNotNull(session.source).invoke() }.exceptionOrNull()
            assertTrue(failed is IllegalStateException)
        }
        assertEquals(InboxMessage.NotSendable, model.state.value.message)
        session.stop()
    }

    @Test
    fun aFullSizeCapsuleFitsInTheTextLimitAndKeepsItsBytes() = runTest {
        val directory = Directory()
        val full = ByteArray(Document.Packet.limit) { it.toByte() }
        assertArrayEquals(full, CapsuleText.decode(CapsuleText.encode(full)))
        var received: ByteArray? = null
        val engine =
            object : PersistentRequests by directory {
                override suspend fun snapshot(requested: SavedContact?) = composed(requested)

                override suspend fun select(contact: SavedContact): ResumedContact {
                    directory.select(contact)
                    return ResumedContact(contact, full.copyOf(), null, null)
                }

                override suspend fun accept(reply: ByteArray) =
                    directory.accept(reply).also {
                        received = reply
                    }
            }
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        model.send(SendKind.Request)
        val sent = model.awaitPacket(model.route.value as RequestRoute.Send)
        model.back()
        model.receivePacket(sent)
        runCurrent()
        assertArrayEquals(full, sent)
        assertArrayEquals(full, received)
    }

    @Test
    fun onlyTheOppositeRoleAcceptsACanonicalInvitation() {
        val key = "0123456789abcdef".repeat(4)
        for (sending in listOf(true, false)) {
            val text = invitation(sending, key)
            assertEquals(key, invitationKey(text, !sending))
            assertNull(invitationKey(text, sending))
            assertNull(invitationKey(text.dropLast(1), !sending))
            assertNull(invitationKey(text + "a", !sending))
            assertNull(invitationKey(invitation(sending, key.uppercase()), !sending))
            assertNull(invitationKey("pact1:$key", !sending))
        }
    }

    @Test
    fun cursorIsBigEndianAndCannotBeConfusedWithFinish() {
        assertArrayEquals(byteArrayOf(0, 1, 0, LOW_BYTE), cursor(CURSOR_OFFSET))
        assertArrayEquals(byteArrayOf(-1, -1, -1, -1), FINISH)
    }
}
