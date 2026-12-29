// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.ffi.ArchiveOperations

/** Restores the archive in [file]. A failure keeps the entered key, so the user can correct it. */
@Composable
internal fun RestoreArchive(
    model: InboxModel,
    book: ContactBook,
    file: ByteArray,
    close: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val archive = model.persistent as? ArchiveOperations ?: return
    val operation = remember { DirectoryOperation(model, book, RequestRoute.Manage) }
    RestoreScreen(model.deviceName, close, modifier) { key ->
        operation.run(R.string.archive_failed) {
            archive.restoreArchive(file, key)
            model.restored()
        }
    }
    operation.Status()
}

@Composable
internal fun RestoreScreen(
    name: DeviceNameDraft,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    restore: (String) -> Unit,
) {
    val draft = remember { RecoveryKeyDraft() }
    BackHandler(onBack = close)
    RequestScaffold(stringResource(R.string.archive_restore), close, modifier) { padding ->
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(
                stringResource(R.string.archive_fresh),
                style = MaterialTheme.typography.bodyLarge,
            )
            DeviceNameField(name)
            RecoveryKeyEntry(draft)
            Button(
                { if (name.accept()) restore(draft.key) },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = draft.complete,
            ) {
                Text(stringResource(R.string.key_restore))
            }
        }
    }
}
