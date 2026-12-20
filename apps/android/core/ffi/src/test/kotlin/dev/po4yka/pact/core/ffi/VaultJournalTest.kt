// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.JournalAccess
import dev.po4yka.pact.core.ffi.generated.JournalContact
import dev.po4yka.pact.core.ffi.generated.JournalOperation
import dev.po4yka.pact.core.ffi.generated.JournalPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultJournalTest {
    @Test
    fun committedStatesStayDistinct() {
        val operations = JournalPhase.entries.map { JournalOperation(false, 123uL, it) }
        for ((source, access) in JournalAccess.entries.zip(VaultContact.Access.entries)) {
            val model = JournalContact("Local", source, operations).toVaultContact()
            assertEquals("Local", model.label)
            assertEquals(access, model.access)
            assertTrue(model.operations.all { !it.incoming && it.deadline == 123uL })
            assertEquals(VaultRecord.Phase.entries, model.operations.map { it.phase })
        }
    }
}
