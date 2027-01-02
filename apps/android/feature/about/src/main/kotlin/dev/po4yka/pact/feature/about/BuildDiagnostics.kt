// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.ProtectDialogWindow
import dev.po4yka.pact.core.ffi.CoreInfo
import dev.po4yka.pact.core.ffi.ProfileStatus

private val knownProfiles = setOf("Pact-Sign-1", "Pact-Seal-2", "Pact-Vault-1")
private const val MAX_VERSION_LENGTH = 32

private fun String.number(): String =
    takeIf { length in 1..MAX_VERSION_LENGTH && all { char -> char in '0'..'9' || char == '.' } }
        ?: "?"

/**
 * Export only public build metadata. This function has no access to the session or device checks.
 */
internal fun buildReport(info: CoreInfo, trial: Boolean, version: String, build: Long): String =
    buildList {
        add("Pact Android ${version.number()} ($build)")
        add("Core ${info.coreVersion.number()}")
        add(if (trial) "Mode: trial" else "Mode: local")
        add("Public exchange: off")
        add("Supported vault formats: 2, 3")
        info.profiles.forEach { profile ->
            val name = profile.id.value
            if (name in knownProfiles) {
                val status =
                    when (profile.status) {
                        ProfileStatus.CANDIDATE -> "candidate"
                        ProfileStatus.IMPLEMENTED_CANDIDATE -> "implemented candidate"
                    }
                add("$name: $status")
            }
        }
    }
    .joinToString("\n")

private fun share(context: Context, report: String): Boolean =
    try {
        val intent =
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
        context.startActivity(Intent.createChooser(intent, null))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

@Composable
fun BuildDiagnostics(
    trial: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = modifier) {
        Text(stringResource(R.string.diagnostics))
    }
    if (open) DiagnosticsDialog(trial, { open = false }, content = content)
}

@Composable
private fun DiagnosticsDialog(
    trial: Boolean,
    close: () -> Unit,
    model: AboutViewModel = hiltViewModel(),
    content: @Composable () -> Unit,
) {
    val state by model.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val info = (state as? AboutUiState.Loaded)?.info
    val report =
        remember(info, trial, context) {
            info?.let {
                val app =
                    context.packageManager.getPackageInfo(
                        context.packageName,
                        PackageManager.PackageInfoFlags.of(0),
                    )
                buildReport(it, trial, app.versionName.orEmpty(), app.longVersionCode)
            }
        }
    var failed by remember(report) { mutableStateOf(false) }
    PaneAlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.diagnostics)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.diagnostics_policy))
                Text(stringResource(R.string.diagnostics_format))
                content()
                ReportPreview(report, state is AboutUiState.Failed, model::retry)
                if (failed) Text(stringResource(R.string.diagnostics_share_failed))
            }
        },
        confirmButton = {
            if (report != null)
                TextButton(onClick = { failed = !share(context, report) }) {
                    Text(stringResource(R.string.diagnostics_share))
                }
        },
        dismissButton = {
            ProtectDialogWindow()
            TextButton(onClick = close) {
                Text(stringResource(R.string.diagnostics_close))
            }
        },
    )
}

@Composable
private fun ReportPreview(report: String?, unavailable: Boolean, retry: () -> Unit) {
    Text(
        stringResource(R.string.diagnostics_report),
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    when {
        report != null -> {
            Text(report)
            Text(stringResource(R.string.diagnostics_privacy))
        }
        unavailable -> {
            Text(stringResource(R.string.diagnostics_unavailable))
            TextButton(onClick = retry) {
                Text(stringResource(R.string.about_retry))
            }
        }
        else -> Text(stringResource(R.string.about_loading))
    }
}
