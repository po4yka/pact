// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialIntentKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialPairing
import dev.po4yka.pact.core.ffi.generated.trial.TrialPairingChoice
import dev.po4yka.pact.core.ffi.generated.trial.TrialPairingStage
import dev.po4yka.pact.core.ffi.generated.trial.TrialPermission
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val PACKET = byteArrayOf(1, 2, 3)
private const val PROMPTS = 6
private const val THIRD_CODE = 3
private const val FOURTH_CODE = 4
private val RELATIONSHIP = byteArrayOf(9)

class TrialPairingTest {
    private fun step(initiator: Boolean, stage: TrialPairingStage) =
        TrialPairing(
            initiator = initiator,
            stage = stage,
            packet = PACKET.copyOf(),
            peerName = "Anna's Pixel",
            peerVerified = true,
            replacedName = "Anna",
            blocksReplaced = true,
            permissions =
                listOf(
                    TrialPermission(TrialIntentKind.CONTACT_CHECK, true),
                    TrialPermission(TrialIntentKind.DEVICE_REVOCATION, false),
                ),
            prompts = PROMPTS.toUByte(),
            contact = null,
            biometricNote = null,
        )

    @Test
    fun aStepOfTheCoreKeepsEachValue() {
        val model = step(initiator = false, TrialPairingStage.REVIEW).toModel()

        assertFalse(model.initiator)
        assertEquals(PairingStage.Review, model.stage)
        assertArrayEquals(PACKET, model.packet)
        assertEquals("Anna's Pixel", model.peerName)
        assertTrue(model.peerVerified)
        assertEquals("Anna", model.replacedName)
        assertTrue(model.blocksReplaced)
        assertEquals(
            listOf(
                PairingPermission(RequestKind.ContactCheck, true),
                PairingPermission(RequestKind.DeviceRevocation, false),
            ),
            model.permissions,
        )
        assertEquals(PROMPTS, model.prompts)
    }

    @Test
    fun eachPhoneShowsItsCodesInTurn() {
        val codes = { initiator: Boolean ->
            TrialPairingStage.entries.map { step(initiator, it).toModel().shownCode }
        }

        assertEquals(listOf(1, null, THIRD_CODE, null, PAIRING_CODES), codes(true))
        assertEquals(listOf(2, null, FOURTH_CODE, null, null), codes(false))
        assertEquals(PairingStage.entries.size, TrialPairingStage.entries.size)
    }

    @Test
    fun theFirstTwoCodesAreOffersAndTheOthersAreConfirmations() {
        val kinds = (1..PAIRING_CODES).map(::pairingQrKind)

        assertEquals(
            List(2) { QrKind.Offer } + List(PAIRING_CODES - 2) { QrKind.Confirmation },
            kinds,
        )
    }

    @Test
    fun theAnswerAboutThePersonNamesTheExactRelationship() {
        val contact = SavedContact(RELATIONSHIP, "Phone", "id")
        val replaced = PairingChoice.ReplaceContact(contact).toTrial()
        val changed = PairingChoice.ChangeRelationship(contact).toTrial()

        assertEquals(TrialPairingChoice.NewContact, PairingChoice.NewContact.toTrial())
        assertArrayEquals(
            RELATIONSHIP,
            (replaced as TrialPairingChoice.ReplaceContact).relationshipId,
        )
        assertArrayEquals(
            RELATIONSHIP,
            (changed as TrialPairingChoice.ChangeRelationship).relationshipId,
        )
    }
}
