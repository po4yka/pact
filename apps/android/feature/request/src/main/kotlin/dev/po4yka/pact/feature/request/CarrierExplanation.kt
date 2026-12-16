// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tells whether the user passed the full carrier explanation of the send screen. The flag lives in
 * memory only: nothing saves it, and it ends with the process. An activity that restarts for a
 * rotation uses [process] again, so the full explanation does not show twice in one app session.
 */
class CarrierExplanation {
    private val explained = AtomicBoolean(false)

    /** True until [markExplained] runs. */
    val pending: Boolean
        get() = !explained.get()

    /** Records that the user passed the full carrier explanation. */
    fun markExplained() {
        explained.set(true)
    }

    companion object {
        /** The holder of the app process. */
        val process: CarrierExplanation = CarrierExplanation()
    }
}
