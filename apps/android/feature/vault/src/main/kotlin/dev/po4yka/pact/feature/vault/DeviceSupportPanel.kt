// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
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

internal data class SupportCheck(val report: DeviceSupport?)

@Composable
internal fun deviceSupport(attempt: Int): SupportCheck? {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var report by remember(attempt) { mutableStateOf<SupportCheck?>(null) }
    LaunchedEffect(lifecycle, context, attempt) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            report = withContext(Dispatchers.IO) { SupportCheck(readDeviceSupport(context)) }
        }
    }
    return report
}

@Composable
internal fun DeviceSupportPanel(
    error: PactErrorCategory?,
    report: DeviceSupport?,
    hasGuidance: Boolean,
) {
    var open by
        remember(error) { mutableStateOf(error == PactErrorCategory.UNSUPPORTED_CAPABILITY) }
    val motion = MaterialTheme.motionScheme
    val rotation by
        animateFloatAsState(
            if (open) 180f else 0f,
            motion.fastSpatialSpec(),
            label = "Device details",
        )
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column {
            Surface(
                onClick = { open = !open },
                modifier =
                    Modifier.fillMaxWidth().semantics {
                        if (open)
                            collapse {
                                open = false
                                true
                            }
                        else
                            expand {
                                open = true
                                true
                            }
                    },
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    Modifier.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(if (open) R.string.support_hide else R.string.support_check),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Icon(
                        painterResource(R.drawable.vault_expand),
                        contentDescription = null,
                        modifier = Modifier.graphicsLayer { rotationZ = rotation },
                    )
                }
            }
            AnimatedVisibility(
                visible = open,
                enter = expandVertically(motion.defaultSpatialSpec(), expandFrom = Alignment.Top),
                exit = shrinkVertically(motion.defaultSpatialSpec(), shrinkTowards = Alignment.Top),
            ) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
                    if (report == null) Text(stringResource(R.string.support_unknown))
                    else DeviceSupportDetails(report, includeGuidance = !hasGuidance)
                }
            }
        }
    }
}

@Composable
internal fun AuthenticationGuidance(report: DeviceSupport) {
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
}

@Composable
internal fun DeviceSupportDetails(report: DeviceSupport, includeGuidance: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (includeGuidance) AuthenticationGuidance(report)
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
