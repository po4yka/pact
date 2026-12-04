// SPDX-License-Identifier: MPL-2.0

import org.junit.Assert.assertEquals
import org.junit.Test

class ExportedSymbolsTest {
    @Test
    fun eachRequiredSymbolInTheOutputPasses() {
        val output = "JNI_OnLoad\npact_slot_read_v1\npact_slot_write_v1\n"

        assertEquals(emptyList<String>(), ExportedSymbols.missing(output, REQUIRED_EXPORTS))
    }

    @Test
    fun aMissingOrRenamedSymbolIsReported() {
        val output = "pact_slot_read_v1\npact_slot_write_v2\n_pact_slot_write_v1\n"

        assertEquals(
            listOf("pact_slot_write_v1"),
            ExportedSymbols.missing(output, REQUIRED_EXPORTS),
        )
    }
}
