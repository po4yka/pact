// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.PactErrorCategory

@Composable
internal fun VaultMessages(state: VaultUiState) {
    if (state.error == null && !state.needsReconciliation) return
    Column(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }.sensitiveData(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.needsReconciliation && state.error != PactErrorCategory.OUTCOME_UNKNOWN) {
            Text(stringResource(R.string.vault_outcome_unknown), Modifier.sensitiveData())
        }
        state.error?.let {
            Text(
                stringResource(it.message()),
                Modifier.sensitiveData(),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

private fun PactErrorCategory.message(): Int =
    when (this) {
        PactErrorCategory.UNSUPPORTED_CAPABILITY -> R.string.vault_unsupported
        PactErrorCategory.LOCKED -> R.string.vault_locked
        PactErrorCategory.CANCELLED -> R.string.vault_cancelled
        PactErrorCategory.INVALID_EVIDENCE -> R.string.vault_invalid
        PactErrorCategory.STALE_STATE -> R.string.vault_stale
        PactErrorCategory.STORAGE_FAILURE -> R.string.vault_storage
        PactErrorCategory.MALFORMED_INPUT -> R.string.vault_malformed
        PactErrorCategory.INTERNAL_FAILURE -> R.string.vault_internal
        PactErrorCategory.OUTCOME_UNKNOWN -> R.string.vault_outcome_unknown
    }
