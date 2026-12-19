// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.Context
import android.content.Intent
import dev.po4yka.pact.feature.request.InboxModel
import dev.po4yka.pact.feature.request.IncomingTransfer
import dev.po4yka.pact.feature.request.TransferSlots

@Suppress("UNUSED_PARAMETER") internal fun trialNotification(context: Context) = Unit

@Suppress("UNUSED_PARAMETER") internal fun trialInput(intent: Intent?): IncomingTransfer? = null

@Suppress("UNUSED_PARAMETER")
internal fun trialTransfers(
    model: InboxModel,
    input: IncomingTransfer?,
    consumed: () -> Unit,
    haptics: Boolean,
    applyHaptics: (Boolean) -> Unit,
): TransferSlots? = null
