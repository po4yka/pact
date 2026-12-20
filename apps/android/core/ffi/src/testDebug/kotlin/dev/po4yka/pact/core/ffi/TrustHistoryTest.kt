// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialTrustEvent
import dev.po4yka.pact.core.ffi.generated.trial.TrialTrustHistory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustHistoryTest {
    private val laterVersion = 4uL
    private val laterPacket = byteArrayOf(4)
    private val link =
        TrialTrustHistory(
            "A",
            "Phone",
            "B",
            "Tablet",
            false,
            false,
            true,
            "missing",
            2u,
            listOf(
                TrialTrustEvent(2u, "linked", byteArrayOf(1)),
                TrialTrustEvent(laterVersion, "checks", laterPacket.copyOf()),
            ),
        )

    @Test
    fun laterEvidenceDoesNotHideTheGap() {
        val view = link.display()
        assertFalse(view.canManage)
        assertTrue(view.localSecondary)
        assertEquals("missing", view.status)
        assertEquals(2uL, view.version)
        assertEquals(laterVersion, view.events.last().version)
        assertEquals(TrustPermission.Checks, view.events.last().permission)
        assertArrayEquals(laterPacket, view.events.last().packet)
    }

    @Test
    fun savedSuccessorsRemainVisibleWhenAPreviewClosesTheGap() {
        val saved = link.display()
        val projected = link.copy(version = laterVersion, status = "current").display()
        assertTrue(saved.sameLinkAs(projected))
        assertFalse(saved.sameLinkAs(link.copy(primaryId = "C").display()))
        assertEquals(listOf(laterVersion), saved.waiting.map { it.version })
        assertTrue(projected.waiting.isEmpty())
    }

    @Test
    fun theLastManagementSlotOnlyAllowsRevocation() {
        val restricted = link.copy(canManage = true, revocationOnly = true).display()
        assertTrue(restricted.revocationOnly)
        assertFalse(link.display().revocationOnly)
    }

    @Test
    fun aLocalRestrictionAppliesToAllContactsAndAContactRestrictionOnlyToItsDevice() {
        assertEquals(ContactAccess.Paused, listOf(link.display()).accessFor("C"))
        val contact =
            link.copy(localSecondary = false, status = "current", version = laterVersion).display()
        assertEquals(ContactAccess.Checks, listOf(contact).accessFor("B"))
        assertEquals(ContactAccess.Ordinary, listOf(contact).accessFor("C"))
        assertEquals(ContactAccess.Paused, listOf(contact, link.display()).accessFor("B"))
    }

    @Test
    fun localBlockOfPrimaryDoesNotRevokeSecondary() {
        val blocked = link.copy(status = "blocked", localSecondary = false)
        assertEquals(ContactAccess.Ordinary, listOf(blocked.display()).accessFor("B"))
        val checks = blocked.copy(version = laterVersion)
        assertEquals(ContactAccess.Checks, listOf(checks.display()).accessFor("B"))
        val revoked =
            blocked.copy(
                version = 5u,
                events = blocked.events + TrialTrustEvent(5u, "revoked", byteArrayOf(5)),
            )
        assertEquals(ContactAccess.Paused, listOf(revoked.display()).accessFor("B"))
    }

    @Test
    fun unknownPermissionCannotBeDisplayedAsFullAccess() {
        val event = TrialTrustEvent(3u, "unknown", byteArrayOf(3))
        assertThrows(RequestException::class.java) { link.copy(events = listOf(event)).display() }
    }
}
