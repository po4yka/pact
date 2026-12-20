// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.Context
import android.content.Intent
import dev.po4yka.pact.feature.request.InboxModel
import dev.po4yka.pact.feature.request.IncomingTransfer
import dev.po4yka.pact.feature.request.TransferHaptics
import dev.po4yka.pact.feature.request.TransferPlatform
import dev.po4yka.pact.feature.request.notifyNewRequest
import dev.po4yka.pact.feature.request.readSharedTransfer
import dev.po4yka.pact.feature.request.transferSlots

internal fun trialNotification(context: Context) =
    notifyNewRequest(context, MainActivity::class.java)

internal fun trialInput(intent: Intent?) = readSharedTransfer(intent)

internal fun trialTransfers(
    model: InboxModel,
    input: IncomingTransfer?,
    consumed: () -> Unit,
    haptics: Boolean,
    applyHaptics: (Boolean) -> Unit,
) =
    transferSlots(
        model,
        input,
        consumed,
        TransferPlatform(::qrMatrix, checkNotNull(trialScanner), MainActivity::class.java),
        TransferHaptics(haptics, applyHaptics),
    )
