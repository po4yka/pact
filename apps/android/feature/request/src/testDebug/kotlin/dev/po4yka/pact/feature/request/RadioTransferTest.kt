// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioTransferTest {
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
        assertArrayEquals(byteArrayOf(0, 1, 0, 40), cursor(65576))
        assertArrayEquals(byteArrayOf(-1, -1, -1, -1), FINISH)
    }
}
