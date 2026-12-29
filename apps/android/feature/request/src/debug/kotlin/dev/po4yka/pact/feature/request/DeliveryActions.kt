// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

/** The actions for one file. [explain] shows the carrier explanation before the first transfer. */
internal class DeliveryActions(
    val save: () -> Unit,
    val share: () -> Unit,
    val explain: (() -> Unit) -> Unit,
)

@Composable
internal fun FileDelivery(
    model: InboxModel,
    deliver: suspend () -> ByteArray,
    content: @Composable (DeliveryActions) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var notice by remember { mutableStateOf<Int?>(null) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val failed = { notice = R.string.transfer_error }
    fun explain(action: () -> Unit) {
        if (model.carrierExplanationPending) pending = action else action()
    }
    val save =
        savePicker(Document.Packet) { uri ->
            scope.launch {
                attemptTransfer(failed) {
                    context.writeDocument(uri, Document.Packet, source = deliver)
                    notice = R.string.transfer_saved
                }
            }
        }
    fun share() {
        scope.launch {
            attemptTransfer(failed) {
                val file = deliver()
                context.shareDocument(Document.Packet, file) {
                    check(file.contentEquals(deliver()))
                }
            }
        }
    }
    content(DeliveryActions({ explain(save) }, { explain(::share) }, ::explain))
    pending?.let { action ->
        CarrierExplanation(
            onContinue = {
                pending = null
                model.markCarrierExplained()
                action()
            },
            onCancel = { pending = null },
        )
    }
    TransferNotice(notice) { notice = null }
}
