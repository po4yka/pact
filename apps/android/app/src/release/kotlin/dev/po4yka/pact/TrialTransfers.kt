// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.Context
import android.content.Intent
import dev.po4yka.pact.feature.request.InboxModel
import dev.po4yka.pact.feature.request.IncomingTransfer
import dev.po4yka.pact.feature.request.TransferSlots

@Suppress("UNUSED_PARAMETER") internal fun trialNotification(context: Context) = Unit

// Keep the debug signature. A release build ignores incoming trial packets.
@Suppress("UNUSED_PARAMETER", "detekt:FunctionOnlyReturningConstant")
internal fun trialInput(intent: Intent?): IncomingTransfer? = null

// Keep the debug signature. A release build offers no trial transfer actions.
@Suppress("UNUSED_PARAMETER", "detekt:FunctionOnlyReturningConstant")
internal fun trialTransfers(
    model: InboxModel,
    input: IncomingTransfer?,
    consumed: () -> Unit,
    haptics: Boolean,
    applyHaptics: (Boolean) -> Unit,
): TransferSlots? = null
