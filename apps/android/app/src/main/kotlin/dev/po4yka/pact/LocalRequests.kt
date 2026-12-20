// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.PaneBackHandler
import dev.po4yka.pact.core.designsystem.rememberBackProgress
import dev.po4yka.pact.core.ffi.invalidPaymentField
import dev.po4yka.pact.core.ffi.localPaymentPreview
import dev.po4yka.pact.feature.about.RequestPractice
import dev.po4yka.pact.feature.request.PaymentScreen
import kotlinx.coroutines.CoroutineDispatcher

/** This destination cannot open the trial store or sign any draft. */
@Composable
internal fun LocalRequests(
    dispatcher: CoroutineDispatcher,
    epoch: Int,
    recording: Boolean,
    onTask: (Boolean) -> Unit,
) {
    if (recording) {
        RequestPractice()
        return
    }
    var editing by remember(epoch) { mutableStateOf(false) }
    val report by rememberUpdatedState(onTask)
    LaunchedEffect(editing) { report(editing) }
    DisposableEffect(Unit) { onDispose { report(false) } }
    if (editing) {
        PaymentScreen(
            preview = { localPaymentPreview(dispatcher, it) },
            diagnose = { invalidPaymentField(dispatcher, it) },
            close = { editing = false },
        )
    } else {
        RequestPractice {
            OutlinedButton(onClick = { editing = true }) {
                Text(stringResource(R.string.preview_payment))
            }
        }
    }
    PaneBackHandler(editing, rememberBackProgress()) { editing = false }
}
