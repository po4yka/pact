// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TrialDevicesTest {
    @Test
    fun pendingOffersAndChallengesPauseRequestsEvenWithoutASavedPacket() {
        for (packet in listOf(byteArrayOf(), byteArrayOf(1))) {
            val paused = RotationPhase.entries.filter { DeviceRotation(it, packet).pausesRequests }
            assertEquals(listOf(RotationPhase.Offer, RotationPhase.Challenge), paused)
        }
    }

    @Test
    fun possessionPromptsIdentifyBothKeyPurposes() {
        assertEquals(SigningAction.DeviceProof, SigningAction.DeviceProof.forKey(false))
        assertEquals(SigningAction.ManagementProof, SigningAction.DeviceProof.forKey(true))
        assertEquals(SigningAction.Admission, SigningAction.Admission.forKey(true))
    }

    @Test
    fun neverUseAnApprovalKeyToManageDevicesOrAManagementKeyForRequests() {
        for (action in SigningAction.entries.filterNot { it == SigningAction.DeviceProof }) {
            assertThrows(DecisionException::class.java) { action.forKey(!action.management) }
        }
    }
}
