// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.po4yka.pact.core.ffi.RequestSession

/** The core cuts a longer name. The draft reports it, so that the user sees the change. */
private const val MAX_NAME_BYTES = 64

/** The name of this device until its first card exists. The core keeps that name for good. */
class DeviceNameDraft(private val session: RequestSession) {
    internal var text by mutableStateOf(session.deviceName)
        private set

    internal var error by mutableStateOf<Int?>(null)
        private set

    internal fun edit(value: String) {
        text = value
        error = null
    }

    internal fun reset() = edit(session.deviceName)

    /** Gives the name to the session. Returns false and shows the reason when it is not usable. */
    internal fun accept(): Boolean {
        error =
            when {
                text.isBlank() -> R.string.device_name_blank
                text.trim().toByteArray().size > MAX_NAME_BYTES -> R.string.device_name_long
                session.normalizedDeviceName(text) == null -> R.string.device_name_character
                else -> null
            }
        if (error == null) session.deviceName = text
        return error == null
    }
}

@Composable
internal fun DeviceNameField(draft: DeviceNameDraft) {
    Field(
        R.string.device_name,
        draft.text,
        enabled = true,
        hint = R.string.device_name_hint,
        error = draft.error,
        change = draft::edit,
    )
}
