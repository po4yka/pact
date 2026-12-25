// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.Immutable

/**
 * The actions of the pairing screens. [openSettings] is null when the app cannot open them. [close]
 * is the action of the close button, the same action as the back gesture. When it is null, the
 * screen has no close button.
 */
@Immutable
data class PairingActions(
    val start: () -> Unit,
    val join: () -> Unit,
    val scan: () -> Unit,
    val scanned: (String) -> Unit,
    val showCode: () -> Unit,
    val cameraDenied: () -> Unit,
    val cameraAllowed: () -> Unit,
    val confirm: () -> Unit,
    val done: () -> Unit,
    val startAgain: () -> Unit,
    val openSettings: (() -> Unit)? = null,
    val close: (() -> Unit)? = null,
    val keepPairing: () -> Unit = {},
) {
    companion object {
        /** The actions of [model]. */
        fun of(model: PairingModel, openSettings: (() -> Unit)? = null): PairingActions =
            PairingActions(
                start = model::start,
                join = model::join,
                scan = model::scan,
                scanned = model::onScanned,
                showCode = model::showCode,
                cameraDenied = model::cameraDenied,
                cameraAllowed = model::cameraAllowed,
                confirm = model::confirm,
                done = model::done,
                startAgain = model::startAgain,
                openSettings = openSettings,
                close = model::back,
                keepPairing = model::keepPairing,
            )
    }
}
