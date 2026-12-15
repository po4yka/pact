// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.platform.AuthenticationSupport
import dev.po4yka.pact.core.platform.DeviceSupport
import dev.po4yka.pact.core.platform.readDeviceSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DeviceSupportPanel(error: PactErrorCategory?) {
    var expanded by
        remember(error) { mutableStateOf(error == PactErrorCategory.UNSUPPORTED_CAPABILITY) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(stringResource(if (expanded) R.string.support_hide else R.string.support_check))
    }
    if (expanded) {
        val context = LocalContext.current.applicationContext
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        var report by remember { mutableStateOf<DeviceSupport?>(null) }
        var loading by remember { mutableStateOf(true) }
        LaunchedEffect(lifecycle, context) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                loading = true
                report = withContext(Dispatchers.IO) { readDeviceSupport(context) }
                loading = false
            }
        }
        val result = report
        when {
            loading -> Text(stringResource(R.string.support_loading))
            result == null -> Text(stringResource(R.string.support_unknown))
            else -> DeviceSupportDetails(result)
        }
    }
}

@Composable
internal fun DeviceSupportDetails(report: DeviceSupport) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SupportLine(
            when (report.authentication) {
                AuthenticationSupport.SET_LOCK -> R.string.support_set_lock
                AuthenticationSupport.STRONG_BIOMETRIC -> R.string.support_strong
                AuthenticationSupport.DEVICE_CREDENTIAL -> R.string.support_credential
                AuthenticationSupport.UPDATE_REQUIRED -> R.string.support_update
                AuthenticationSupport.TEMPORARILY_UNAVAILABLE -> R.string.support_retry
                AuthenticationSupport.UNAVAILABLE -> R.string.support_auth_unavailable
            },
        )
        SupportLine(
            if (report.hardwareKeystore) R.string.support_hardware
            else R.string.support_no_hardware,
        )
        SupportLine(
            if (report.strongBox) R.string.support_strongbox else R.string.support_no_strongbox,
        )
        SupportLine(if (report.hardwareMlDsa) R.string.support_mldsa else R.string.support_no_mldsa)
        SupportLine(
            if (report.protectedConfirmation) R.string.support_confirmation
            else R.string.support_no_confirmation,
        )
        Text(stringResource(R.string.support_limits))
    }
}

@Composable
private fun SupportLine(message: Int) {
    Text(stringResource(message), Modifier.sensitiveData())
}
