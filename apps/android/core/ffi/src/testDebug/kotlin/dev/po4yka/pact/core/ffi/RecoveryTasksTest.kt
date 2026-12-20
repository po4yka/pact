// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialRecoveryKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialRecoveryTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class RecoveryTasksTest {
    private val first = SavedContact(byteArrayOf(1), "Phone", "A")
    private val second = SavedContact(byteArrayOf(2), "Phone", "B")

    @Test
    fun mapsOperationsByRelationshipEvenWithIdenticalNames() {
        val item = TrialRecoveryTask(byteArrayOf(2), TrialRecoveryKind.RESEND_REPLY)
        val task = item.resolve(listOf(first, second))
        assertSame(second, task.contact)
        assertEquals(RecoveryAction.ResendReply, task.action)
        assertThrows(RequestException::class.java) { item.resolve(listOf(first)) }
        assertThrows(RequestException::class.java) { item.resolve(listOf(second, second)) }
    }

    @Test
    fun onlyDirectoryWideOperationsCanOmitTheRelationship() {
        val item = TrialRecoveryTask(byteArrayOf(), TrialRecoveryKind.REMOTE_PAIRING)
        assertNull(item.resolve(listOf(first)).contact)
        assertThrows(RequestException::class.java) {
            item.copy(relationshipId = byteArrayOf(1)).resolve(listOf(first))
        }
        assertThrows(RequestException::class.java) {
            item.copy(kind = TrialRecoveryKind.REVIEW).resolve(emptyList())
        }
    }
}
