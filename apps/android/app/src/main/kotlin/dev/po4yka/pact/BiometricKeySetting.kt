// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.platform.AuthenticationSupport
import dev.po4yka.pact.core.platform.BiometricKeyState
import dev.po4yka.pact.core.platform.BiometricKeyStore
import dev.po4yka.pact.core.platform.readDeviceSupport
import dev.po4yka.pact.feature.request.R as RequestResources
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The entries of the trial path in the settings. */
@Composable
internal fun TrialSettings(system: () -> Unit) {
    TextButton(onClick = system) { Text(stringResource(R.string.system_settings)) }
    BiometricKeySetting()
}

/**
 * What the setting shows. [state] is null when the phone cannot read the key now, and then the
 * switch stays, so that the user can turn the key off.
 */
private data class KeySetting(val offered: Boolean, val state: BiometricKeyState?) {
    val on: Boolean
        get() = state != BiometricKeyState.Absent
}

/**
 * The setting of the optional biometric approval key of ADR-054. It is off by default. The switch
 * makes the key, and turning it off deletes it. A phone without a usable strong biometric says why
 * the key is not offered. The Keystore works on [io]. The biometric set can change in the settings
 * of the system, so each return reads the key again.
 */
@Composable
private fun BiometricKeySetting(io: CoroutineDispatcher = Dispatchers.IO) {
    val context = LocalContext.current
    val store = remember { BiometricKeyStore() }
    var shown by remember { mutableStateOf<KeySetting?>(null) }
    var failed by remember { mutableStateOf(false) }
    var turningOff by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun run(change: (() -> Unit)?) {
        scope.launch {
            if (change != null) failed = !withContext(io) { succeeds(change) }
            shown = withContext(io) { read(context, store) }
        }
    }

    LifecycleResumeEffect(Unit) {
        run(null)
        onPauseOrDispose {}
    }

    shown?.let { setting ->
        KeyControls(
            setting,
            failed,
            toggle = { on -> if (on) run { store.create() } else turningOff = true },
            make = { run { store.create() } },
        )
    }
    if (turningOff) {
        TurnOffDialog(dismiss = { turningOff = false }) {
            turningOff = false
            run { store.delete() }
        }
    }
}

/**
 * Says what turning the key off does, because the contacts see it and a new key needs a meeting.
 */
@Composable
private fun TurnOffDialog(dismiss: () -> Unit, turnOff: () -> Unit) {
    PaneAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.biometric_key_turn_off_title)) },
        text = {
            Text(
                stringResource(R.string.biometric_key_turn_off_message),
                Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = turnOff) {
                Text(stringResource(R.string.biometric_key_turn_off))
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss) {
                Text(stringResource(RequestResources.string.confirm_cancel))
            }
        },
    )
}

@Composable
private fun KeyControls(
    setting: KeySetting,
    failed: Boolean,
    toggle: (Boolean) -> Unit,
    make: () -> Unit,
) {
    Column {
        val usable = setting.offered || setting.on
        if (usable) {
            KeySwitch(setting.on, toggle)
        }
        KeyState(setting, make)
        if (failed) Text(stringResource(R.string.biometric_key_change_failed))
        if (usable) {
            Text(
                stringResource(R.string.biometric_key_after_change),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Why the key is not there or cannot sign. */
@Composable
private fun KeyState(setting: KeySetting, make: () -> Unit) {
    val usable = setting.offered || setting.on
    if (!usable) Text(stringResource(R.string.biometric_key_setting))
    if (setting.state == null && setting.offered) {
        Text(
            stringResource(RequestResources.string.biometric_key_unreadable),
            style = MaterialTheme.typography.bodySmall,
        )
    } else if (
        setting.state == null || !setting.offered && setting.state != BiometricKeyState.Ready
    ) {
        Text(
            stringResource(R.string.biometric_key_unavailable),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (setting.state == BiometricKeyState.Ended) {
        Text(stringResource(RequestResources.string.biometric_key_stopped))
        if (setting.offered) {
            TextButton(onClick = make) { Text(stringResource(R.string.biometric_key_make_new)) }
        }
    }
}

@Composable
private fun KeySwitch(on: Boolean, toggle: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(on, role = Role.Switch, onValueChange = toggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.biometric_key_setting))
            Text(
                stringResource(R.string.biometric_key_explain),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(on, onCheckedChange = null)
    }
}

private fun read(context: Context, store: BiometricKeyStore): KeySetting =
    KeySetting(
        offered =
            readDeviceSupport(context)?.authentication == AuthenticationSupport.STRONG_BIOMETRIC,
        state =
            try {
                store.state()
            } catch (_: DecisionException) {
                null
            },
    )

private fun succeeds(change: () -> Unit): Boolean =
    try {
        change()
        true
    } catch (_: DecisionException) {
        false
    }
