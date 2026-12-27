// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.R as DesignR

/** Opens no journal until the user chooses Contacts and unlocks it. */
@Composable
fun PhoneLossGuide(
    trial: Boolean,
    modifier: Modifier = Modifier,
    openContacts: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            { expanded = !expanded },
            Modifier.semantics {
                if (expanded) collapse { true.also { expanded = false } }
                else expand { true.also { expanded = true } }
            },
        ) {
            Text(stringResource(R.string.loss_title))
        }
        if (expanded) {
            if (trial) {
                LossSteps()
                if (openContacts != null) {
                    Text(stringResource(R.string.loss_locked))
                    TextButton(openContacts) { Text(stringResource(R.string.loss_open)) }
                }
            } else Text(stringResource(R.string.loss_local))
        }
    }
}

/** The same steps as a row of the contacts. The user is there already. */
@Composable
internal fun PhoneLossRow() {
    var expanded by remember { mutableStateOf(false) }
    DirectoryRow(R.string.loss_title, DesignR.drawable.symbol_help, expanded = expanded) {
        expanded = !expanded
    }
    if (expanded) LossSteps(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
}

@Composable
private fun LossSteps(modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LossStep(R.string.loss_prepare, R.string.loss_prepare_hint)
        LossStep(R.string.loss_replace, R.string.loss_replace_hint)
        LossStep(R.string.loss_lost, R.string.loss_lost_hint)
    }
}

@Composable
private fun LossStep(title: Int, hint: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(title),
            Modifier.padding(top = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        Text(stringResource(hint))
    }
}
