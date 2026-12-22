// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.po4yka.pact.core.ffi.RemoteCommand
import dev.po4yka.pact.core.ffi.RemotePairing
import dev.po4yka.pact.core.ffi.RemoteProgress
import dev.po4yka.pact.core.ffi.SavedContact

internal class RemoteExchange(
    private val operation: DirectoryOperation,
    private val session: RemotePairing,
    private val acceptsName: () -> Boolean,
) {
    var state by mutableStateOf<RemoteProgress?>(null)
    private var reviewed = byteArrayOf()
    var pick = RemoteCommand.OPEN
    var witness: SavedContact? = null

    fun run(
        action: RemoteCommand,
        bytes: ByteArray = byteArrayOf(),
        channel: String = "",
        completed: () -> Unit = {},
    ) {
        val first = action == RemoteCommand.CREATE || action == RemoteCommand.OPEN
        if (first && !acceptsName()) return
        val selected = witness
        val failure =
            when (action) {
                RemoteCommand.COMPARE,
                RemoteCommand.SIGN -> R.string.remote_stop
                RemoteCommand.OPEN,
                RemoteCommand.DELEGATE,
                RemoteCommand.PREVIEW -> R.string.remote_file_error
                else -> R.string.remote_failed
            }
        operation.run(failure) {
            val next = session.remote(action, bytes, channel, selected)
            reviewed = if (action == RemoteCommand.PREVIEW) bytes else byteArrayOf()
            state = next
            completed()
        }
    }

    fun endorse() = run(RemoteCommand.ENDORSE, reviewed)
}
