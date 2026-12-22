// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import dev.po4yka.pact.feature.about.AboutKey
import dev.po4yka.pact.feature.about.BuildDiagnostics
import dev.po4yka.pact.feature.about.CodesKey
import dev.po4yka.pact.feature.about.ContactsKey
import dev.po4yka.pact.feature.about.ReplyPracticeKey
import dev.po4yka.pact.feature.about.RequestsKey
import dev.po4yka.pact.feature.request.PhoneLossGuide
import dev.po4yka.pact.feature.vault.DeviceDiagnostics
import dev.po4yka.pact.feature.vault.R as VaultResources
import dev.po4yka.pact.feature.vault.WelcomePractice
import dev.po4yka.pact.feature.vault.WelcomeReplay

@Composable
internal fun PactSettings(
    mode: String,
    enabled: Boolean,
    haptics: (Boolean) -> Unit,
    system: () -> Unit,
    select: (NavKey) -> Unit,
) {
    var replay by remember { mutableStateOf(false) }
    if (replay) {
        WelcomeReplay(close = { replay = false }) {
            select(if (it == WelcomePractice.Codes) CodesKey else ReplyPracticeKey)
        }
    }
    Column(
        Modifier.safeDrawingPadding()
            .widthIn(max = 640.dp)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.tab_settings),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
        )
        Text(mode)
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(enabled, role = Role.Switch, onValueChange = haptics),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(VaultResources.string.vault_haptics))
                Text(
                    stringResource(VaultResources.string.vault_haptics_help),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(enabled, onCheckedChange = null)
        }
        if (TRIAL_AVAILABLE) {
            TextButton(onClick = system) { Text(stringResource(R.string.system_settings)) }
        }
        SettingsHeading(stringResource(R.string.settings_practice))
        TextButton(onClick = { replay = true }) {
            Text(stringResource(VaultResources.string.welcome_help))
        }
        TextButton(onClick = { select(CodesKey) }) { Text(stringResource(R.string.practice_codes)) }
        TextButton(onClick = { select(ReplyPracticeKey) }) {
            Text(stringResource(R.string.practice_replies))
        }
        SettingsHeading(stringResource(R.string.settings_help))
        PhoneLossGuide(TRIAL_AVAILABLE) { select(ContactsKey) }
        BuildDiagnostics(TRIAL_AVAILABLE) { DeviceDiagnostics() }
        TextButton(onClick = { select(AboutKey) }) { Text(stringResource(R.string.about_pact)) }
    }
}

@Composable
private fun SettingsHeading(title: String) {
    Text(
        title,
        Modifier.padding(top = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
internal fun FinishPractice(finish: () -> Unit) {
    TextButton(onClick = finish) { Text(stringResource(R.string.practice_finish)) }
}

@Composable
internal fun NextPracticeStep(exercise: WelcomePractice, trial: Boolean, select: (NavKey) -> Unit) {
    val (target, label) =
        when (exercise) {
            WelcomePractice.Codes ->
                if (trial) ContactsKey to R.string.practice_contacts
                else ReplyPracticeKey to R.string.practice_replies
            WelcomePractice.Replies ->
                if (trial) RequestsKey to R.string.practice_requests
                else CodesKey to R.string.practice_codes
        }
    TextButton(onClick = { select(target) }) { Text(stringResource(label)) }
}
