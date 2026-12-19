// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.Intent
import androidx.compose.runtime.Composable
import dev.po4yka.pact.feature.request.InboxModel
import dev.po4yka.pact.feature.request.IncomingTransfer
import dev.po4yka.pact.feature.request.TransferHost
import dev.po4yka.pact.feature.request.readSharedTransfer

internal fun trialInput(intent: Intent?) = readSharedTransfer(intent)

@Composable
internal fun TrialTransfers(
    model: InboxModel,
    input: IncomingTransfer?,
    consumed: () -> Unit,
    content: @Composable () -> Unit,
) {
    TransferHost(model, input, consumed, ::qrMatrix, checkNotNull(trialScanner), content)
}
