// SPDX-License-Identifier: MPL-2.0

/**
 * The C functions that the Kotlin code finds by name in `libpact_ffi.so` when it runs
 * (`SlotTransfer.kt`). A missing symbol is an `UnsatisfiedLinkError` only at the first transfer, so
 * the build checks the exports instead.
 */
val REQUIRED_EXPORTS: List<String> = listOf("pact_slot_read_v1", "pact_slot_write_v1")

/**
 * The prefix of each exported symbol of the trial path (ADR-038). A release library MUST NOT export
 * a symbol with this prefix.
 */
const val TRIAL_EXPORT_PREFIX: String = "uniffi_pact_trial_"

object ExportedSymbols {
    /**
     * The symbols of [required] that [nmOutput] does not list.
     *
     * [nmOutput] is the output of `llvm-nm` with the options `--dynamic`, `--defined-only`, and
     * `--format=just-symbols`: one symbol on each line.
     */
    fun missing(nmOutput: String, required: List<String>): List<String> {
        val defined = nmOutput.lineSequence().map(String::trim).toSet()
        return required.filterNot(defined::contains)
    }

    /** The symbols in [nmOutput] that start with one of [prefixes], in the order of the output. */
    fun forbidden(nmOutput: String, prefixes: List<String>): List<String> =
        nmOutput
            .lineSequence()
            .map(String::trim)
            .filter { symbol -> prefixes.any(symbol::startsWith) }
            .toList()
}
