// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.QrKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PacketQrTest {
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
