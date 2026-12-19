// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/** A transient reference. No carrier bytes go to the navigation state. */
class IncomingTransfer(val uri: Uri?, val text: String?)

internal class TransferSlots(
    val receive: @Composable (ContactBook, Boolean) -> Unit,
    val send: @Composable (RequestRoute.Send) -> Unit,
    val revoke: @Composable (String) -> Unit,
)

internal val LocalTransfers = staticCompositionLocalOf<TransferSlots?> { null }
