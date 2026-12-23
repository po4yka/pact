// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.DeviceRotation
import dev.po4yka.pact.core.ffi.SavedContact

/** A failed step throws before it replaces [step], so the saved step stays on the screen. */
internal class RotationSelection(private val devices: DeviceEnrollment) {
    var contact by mutableStateOf<SavedContact?>(null)
        private set

    var step by mutableStateOf<DeviceRotation?>(null)
        private set

    fun clear() {
        contact = null
        step = null
    }

    suspend fun select(peer: SavedContact) {
        step = devices.currentRotation(peer)
        contact = peer
    }

    suspend fun start(peer: SavedContact) {
        step = devices.startRotation(peer)
    }

    suspend fun advance(peer: SavedContact, packet: ByteArray) {
        step = devices.advanceRotation(peer, packet)
    }
}
