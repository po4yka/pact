// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.DeviceRotation
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RotationPhase
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class RotationActionsTest {
    @get:Rule val overlays = GrantHideOverlayWindowsRule()
    @get:Rule val compose = createComposeRule()

    @Test
    fun anOfferNeedsExplicitConfirmationForTheDisplayedPeer() {
        val peer = Directory().first
        val step = DeviceRotation(RotationPhase.Idle, byteArrayOf())
        var started = false
        compose.setContent {
            Themed { Column { RotationStep(peer, step, { error("No file") }) { started = true } } }
        }
        compose.onNodeWithText("Phone · A").assertIsDisplayed()
        compose.onNodeWithText("Create a key offer").performClick()
        assertFalse(started)
        compose
            .onNode(
                hasText("Create a key offer") and hasClickAction() and hasAnyAncestor(isDialog()),
            )
            .performClick()
        assertTrue(started)
    }

    @Test
    fun aFailedStepKeepsTheSavedStepOnTheScreen() = runTest {
        val peer = Directory().first
        val saved = DeviceRotation(RotationPhase.Challenge, byteArrayOf(1))
        val devices =
            object : DeviceEnrollment by unexpected<DeviceEnrollment>() {
                override suspend fun currentRotation(contact: SavedContact) = saved

                override suspend fun startRotation(contact: SavedContact) =
                    throw RequestException(RequestFailure.Rejected)

                override suspend fun advanceRotation(contact: SavedContact, packet: ByteArray) =
                    throw RequestException(RequestFailure.Rejected)
            }
        val selection = RotationSelection(devices)
        selection.select(peer)
        assertTrue(runCatching { selection.start(peer) }.isFailure)
        assertSame(saved, selection.step)
        assertTrue(runCatching { selection.advance(peer, byteArrayOf(2)) }.isFailure)
        assertSame(saved, selection.step)
    }

    @Test
    fun emergencyReplacementRequiresItsOwnConfirmation() {
        var emergency: Boolean? = null
        compose.setContent {
            Themed { Column { GenerationControls(2u, 1, true) { emergency = it } } }
        }
        compose.onNodeWithText("Emergency key change").performClick()
        assertEquals(null, emergency)
        compose
            .onNode(hasText("Replace key now") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        assertEquals(true, emergency)
    }

    @Test
    fun aSavedChallengeIsSharedWithoutStartingANewChange() {
        val peer = Directory().first
        val step = DeviceRotation(RotationPhase.Challenge, byteArrayOf(1, 2))
        var sent: DeviceDocument? = null
        compose.setContent {
            Themed {
                Column {
                    RotationStep(peer, step, { sent = it }) { error("Unexpected new offer") }
                }
            }
        }
        compose.onNodeWithText("Create a key offer").assertDoesNotExist()
        compose.onNodeWithText("Save or share key change file").performClick()
        assertArrayEquals(step.packet, sent?.bytes)
        assertEquals(peer.label, sent?.recipient)
    }
}
