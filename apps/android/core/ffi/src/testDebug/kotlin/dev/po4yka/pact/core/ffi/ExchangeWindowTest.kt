// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ExchangeWindowTest {
    @Test
    fun aLockDuringStorageLoadRetiresTheLateExchangeAndRejectsQueuedWork() {
        val retired = mutableListOf<String>()
        val window = ExchangeWindow<String> { retired.add(it) }
        val ticket = window.ticket()
        assertThrows(TrialException.Cancelled::class.java) {
            window.exchange(ticket) {
                window.lock()
                "old"
            }
        }
        assertThrows(TrialException.Cancelled::class.java) {
            window.exchange(ticket) { error("Stale operation") }
        }
        assertEquals("new", window.exchange(window.ticket()) { "new" })
        window.lock()
        window.lock()
        assertEquals(listOf("old", "new"), retired)
    }
}
