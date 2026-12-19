// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.Intent
import androidx.compose.runtime.Composable
import dev.po4yka.pact.feature.request.InboxModel
import dev.po4yka.pact.feature.request.IncomingTransfer

@Suppress("UNUSED_PARAMETER") internal fun trialInput(intent: Intent?): IncomingTransfer? = null

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun TrialTransfers(
    model: InboxModel,
    input: IncomingTransfer?,
    consumed: () -> Unit,
    content: @Composable () -> Unit,
) {
    content()
}
