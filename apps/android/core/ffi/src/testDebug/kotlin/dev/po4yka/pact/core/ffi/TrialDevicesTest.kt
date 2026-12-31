// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialContact
import dev.po4yka.pact.core.ffi.generated.trial.TrialPeerKey
import dev.po4yka.pact.core.ffi.generated.trial.TrialRecoveryKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialRecoveryTask
import dev.po4yka.pact.core.ffi.generated.trial.TrialRemoteVerification
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

private const val VERIFIED_AT_MILLIS = 124_000L

class TrialDevicesTest {
    @Test
    fun pendingOffersAndChallengesPauseRequestsEvenWithoutASavedPacket() {
        for (packet in listOf(byteArrayOf(), byteArrayOf(1))) {
            val paused = RotationPhase.entries.filter { DeviceRotation(it, packet).pausesRequests }
            assertEquals(listOf(RotationPhase.Offer, RotationPhase.Challenge), paused)
        }
    }

    @Test
    fun keepTheChannelAndVerificationTimeOnlyForRemoteContacts() {
        val checked = TrialRemoteVerification("Telegram", VERIFIED_AT_MILLIS.toULong())
        val contact =
            TrialContact(
                checked,
                "id",
                "Phone",
                ByteArray(32),
                1uL,
                ByteArray(64),
                null,
                TrialPeerKey.NONE,
            )
        val remote = contact.toModel()
        assertEquals("Desk", contact.copy(localAlias = "Desk").toModel().localAlias)
        assertEquals("Telegram", remote.remote)
        assertEquals(Instant.ofEpochMilli(VERIFIED_AT_MILLIS), remote.verifiedAt)
        val inPerson = contact.copy(remote = null).toModel()
        assertEquals(null, inPerson.remote)
        assertEquals(null, inPerson.verifiedAt)
    }

    @Test
    fun rotationPausesOnlyTheMatchingContactWithoutChangingTrust() {
        val contact =
            TrialContact(
                null,
                "id",
                "Phone",
                byteArrayOf(1),
                1uL,
                ByteArray(64),
                null,
                TrialPeerKey.NONE,
            )
        val task = TrialRecoveryTask(byteArrayOf(1), TrialRecoveryKind.ROTATION)
        val pending = contact.toModel(tasks = listOf(task))
        assertEquals(true, pending.rotationPending)
        assertEquals(ContactAccess.Ordinary, pending.access)
        val other = task.copy(relationshipId = byteArrayOf(2))
        val review = task.copy(kind = TrialRecoveryKind.REVIEW)
        assertEquals(false, contact.toModel(tasks = listOf(other, review)).rotationPending)
    }

    @Test
    fun possessionPromptsIdentifyBothKeyPurposes() {
        assertEquals(SigningAction.DeviceProof, SigningAction.DeviceProof.forKey(false))
        assertEquals(SigningAction.ManagementProof, SigningAction.DeviceProof.forKey(true))
        assertEquals(SigningAction.RemoteProof, SigningAction.RemoteProof.forKey(false))
        assertEquals(SigningAction.RemoteManagement, SigningAction.RemoteProof.forKey(true))
        assertEquals(SigningAction.Pairing, SigningAction.Pairing.forKey(false))
        assertEquals(SigningAction.PairingManagement, SigningAction.Pairing.forKey(true))
        assertEquals(SigningAction.Witness, SigningAction.Witness.forKey(true))
        for (command in RemoteCommand.entries) assertEquals(command.name, command.trial().name)
        assertEquals(SigningAction.Admission, SigningAction.Admission.forKey(true))
    }

    @Test
    fun neverUseAnApprovalKeyToManageDevicesOrAManagementKeyForRequests() {
        for (action in
            SigningAction.entries.filterNot {
                it == SigningAction.DeviceProof ||
                    it == SigningAction.RemoteProof ||
                    it == SigningAction.Pairing
            }) {
            assertThrows(DecisionException::class.java) { action.forKey(!action.management) }
        }
    }
}
