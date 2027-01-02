// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.NoHandle
import dev.po4yka.pact.core.ffi.generated.trial.TrialContact
import dev.po4yka.pact.core.ffi.generated.trial.TrialExchange
import dev.po4yka.pact.core.ffi.generated.trial.TrialPeerKey
import dev.po4yka.pact.core.ffi.generated.trial.TrialRequestAccess
import dev.po4yka.pact.core.ffi.generated.trial.TrialResume
import dev.po4yka.pact.core.ffi.generated.trial.TrialSavedContact
import dev.po4yka.pact.core.ffi.generated.trial.TrialSnapshot
import dev.po4yka.pact.core.ffi.generated.trial.TrialTrustHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxReadTest {
    private val core = Core()

    @Test
    fun aReadWithoutASelectionNeedsOneTransaction() {
        val inbox = core.inbox(null) { false }
        assertEquals(listOf("A", "B"), inbox.contacts.map { it.deviceId })
        assertEquals(listOf(true, false), inbox.contacts.map { it.introduced })
        assertNull(inbox.selected)
        assertEquals(listOf(null), core.reads)
    }

    @Test
    fun theRequestedContactReplacesTheCurrentContact() {
        core.current = 1
        assertEquals("A", core.inbox(null) { false }.selected?.contact?.deviceId)
        val second = core.inbox(null) { false }.contacts.last()
        core.reads.clear()
        assertEquals("B", core.inbox(second) { false }.selected?.contact?.deviceId)
        assertEquals(listOf(null, 2), core.reads)
    }

    @Test
    fun aKeyChangePausesTheRequestedContact() {
        val second = core.inbox(null) { false }.contacts.last()
        core.changing = true
        val inbox = core.inbox(second) { false }
        assertTrue(inbox.paused)
        assertNull(inbox.selected)
        assertNull(core.resumeContact(second) { false })
    }

    @Test
    fun aContactWithoutAccessIsNotSelected() {
        core.revoked = true
        val second = core.inbox(null) { false }.contacts.last()
        assertEquals(ContactAccess.Paused, second.access)
        core.reads.clear()
        val inbox = core.inbox(second) { false }
        assertFalse(inbox.paused)
        assertNull(inbox.selected)
        assertEquals(listOf(null), core.reads)
        assertNull(core.resumeContact(second) { false })
        assertEquals(1, core.closes)
        assertEquals(listOf(null), core.reads)
    }

    private class Core : TrialExchange(NoHandle) {
        val reads = mutableListOf<Int?>()
        var current: Int? = null
        var changing = false
        var revoked = false
        var closes = 0

        override fun beginPairing() {
            closes++
        }

        override fun snapshot(relationshipId: ByteArray?): TrialSnapshot {
            val id = relationshipId?.single()?.toInt()
            reads += id
            val selected = id?.takeUnless { changing }
            if (id != null) current = selected
            val link =
                TrialTrustHistory(
                    "P",
                    "P",
                    "B",
                    "B",
                    false,
                    false,
                    false,
                    "missing",
                    1uL,
                    emptyList(),
                )
            return TrialSnapshot(
                contacts = listOf(saved(1, "A"), saved(2, "B")),
                hasIdentity = true,
                history = emptyList(),
                tasks = emptyList(),
                remoteStage = "",
                devices = emptyList(),
                trust = if (revoked) listOf(link) else emptyList(),
                current = current?.let { byteArrayOf(it.toByte()) },
                selected =
                    selected?.let {
                        TrialResume(contact(it, if (it == 1) "A" else "B"), false, null, null, null)
                    },
                paused = id != null && changing,
            )
        }

        private fun saved(id: Int, device: String) =
            TrialSavedContact(contact(id, device), TrialRequestAccess(emptyList(), null), id == 1)

        private fun contact(id: Int, device: String) =
            TrialContact(
                null,
                device,
                "Phone",
                byteArrayOf(id.toByte()),
                1uL,
                byteArrayOf(),
                null,
                TrialPeerKey.NONE,
            )
    }
}
