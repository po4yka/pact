// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.JournalAccess
import dev.po4yka.pact.core.ffi.generated.JournalContact
import dev.po4yka.pact.core.ffi.generated.JournalNextAction
import dev.po4yka.pact.core.ffi.generated.JournalOperation
import dev.po4yka.pact.core.ffi.generated.JournalPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultJournalTest {
    @Test
    fun committedStatesStayDistinct() {
        val operations =
            JournalPhase.entries.map {
                JournalOperation(
                    incoming = false,
                    deadline = 123uL,
                    phase = it,
                    nextAction = JournalNextAction.INSPECT,
                    bodiesRemoved = true,
                )
            }
        for ((source, access) in JournalAccess.entries.zip(VaultContact.Access.entries)) {
            val model =
                JournalContact(
                        label = "Local",
                        access = source,
                        operations = operations,
                        trustHistory = listOf(source),
                    )
                    .toVaultContact()
            assertEquals("Local", model.label)
            assertEquals(access, model.access)
            assertEquals(listOf(access), model.trustHistory)
            assertTrue(
                model.operations.all {
                    it.bodiesRemoved && it.nextAction == VaultRecord.NextAction.Inspect
                },
            )
            assertTrue(model.operations.all { !it.incoming && it.deadline == 123uL })
            assertEquals(VaultRecord.Phase.entries, model.operations.map { it.phase })
        }
    }
}
