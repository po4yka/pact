// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.po4yka.pact.core.platform.DeviceSupport
import dev.po4yka.pact.core.platform.readDeviceSupport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class SupportCheck(val report: DeviceSupport?)

@Composable
internal fun deviceSupport(
    attempt: Int,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
): SupportCheck? {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var report by remember(attempt) { mutableStateOf<SupportCheck?>(null) }
    LaunchedEffect(lifecycle, context, attempt, dispatcher) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            report = withContext(dispatcher) { SupportCheck(readDeviceSupport(context)) }
        }
    }
    return report
}

/** Refresh the same prompt-free capability check as the locked vault. */
@Composable
fun DeviceDiagnostics() {
    val support = deviceSupport(0) ?: return
    DeviceSupportPanel(null, support.report, hasGuidance = false)
}
