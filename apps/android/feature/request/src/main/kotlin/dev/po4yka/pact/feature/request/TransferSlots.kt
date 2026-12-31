// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.po4yka.pact.core.ffi.SavedContact

/** A transient reference. No carrier bytes go to the navigation state. */
class IncomingTransfer(val uri: Uri?, val text: String?, val invitation: Boolean = false)

/**
 * Where the transfer tools show. The requests of a contact have a received item at [Input] above
 * the contact, the ways to receive one at [Receive] and the notifications at [Notifications]. The
 * directory puts its tools in three places of its list. A received invitation continues at
 * [Arrival], and the row at [Remote] is absent until then.
 */
internal enum class TransferPlace {
    Input,
    Receive,
    Notifications,
    Arrival,
    Remote,
    Management,
    RevocationFile,
    RevocationCopy,
}

class TransferSlots
internal constructor(
    internal val tools: @Composable (ContactBook, TransferPlace) -> Unit,
    internal val manage: @Composable (ContactBook, Modifier) -> Unit,
    internal val recoveryKey: @Composable (String, Modifier) -> Unit,
    internal val resume: @Composable (ContactBook, (() -> Unit)?) -> Unit,
    internal val trust: @Composable (ContactBook, SavedContact) -> Unit,
    internal val send: @Composable (RequestRoute.Send) -> Unit,
    internal val revoke: @Composable (String, Modifier) -> Unit,
)
