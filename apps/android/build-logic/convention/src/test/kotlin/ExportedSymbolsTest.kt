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

    @Test
    fun aTrialSymbolIsForbidden() {
        val output = "pact_slot_read_v1\nuniffi_pact_ffi_fn_func_x\nuniffi_pact_trial_fn_method_y\n"

        assertEquals(
            listOf("uniffi_pact_trial_fn_method_y"),
            ExportedSymbols.forbidden(output, listOf(TRIAL_EXPORT_PREFIX)),
        )
    }

    @Test
    fun eachTrialRequiredSymbolHasTheTrialPrefix() {
        assertEquals(
            emptyList<String>(),
            TRIAL_REQUIRED_EXPORTS.filterNot { it.startsWith(TRIAL_EXPORT_PREFIX) },
        )
    }

    @Test
    fun noForbiddenPrefixAcceptsEachSymbol() {
        val output = "uniffi_pact_trial_fn_method_y\n"

        assertEquals(emptyList<String>(), ExportedSymbols.forbidden(output, emptyList()))
    }
}
