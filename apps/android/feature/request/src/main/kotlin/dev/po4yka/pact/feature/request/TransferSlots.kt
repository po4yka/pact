// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.net.Uri
import androidx.compose.runtime.Composable

/** A transient reference. No carrier bytes go to the navigation state. */
class IncomingTransfer(val uri: Uri?, val text: String?, val invitation: Boolean = false)

class TransferSlots
internal constructor(
    internal val receive: @Composable (ContactBook, Boolean) -> Unit,
    internal val send: @Composable (RequestRoute.Send) -> Unit,
    internal val revoke: @Composable (String) -> Unit,
)
