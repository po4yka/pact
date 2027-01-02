// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure

/**
 * Keep the confirmation tied to the displayed directory and to the lifetime of the session.
 * [screen] is the screen with the task. An action does nothing after the user leaves it.
 */
@Stable
internal class DirectoryOperation(
    private val model: InboxModel,
    private val book: ContactBook,
    private val screen: RequestRoute = RequestRoute.Inbox,
) {
    var notice by mutableStateOf<Int?>(null)
    private var busy by mutableStateOf(false)

    fun refreshOnClose() = model.refreshAfterTask(book)

    /** Reopen the same pairing after a rejection. A failure to resume must lock the inbox. */
    fun run(failure: Int, block: suspend () -> Unit) {
        model.withSelection(book, screen) {
            model.launchExclusive {
                busy = true
                try {
                    block()
                } catch (error: RequestException) {
                    if (error.failure == RequestFailure.OutcomeUnknown) throw error
                    model.resumeDirectory(book.selected)
                    if (error.failure != RequestFailure.Cancelled) {
                        notice = keyNotice(error.failure) ?: failure
                    }
                } finally {
                    busy = false
                }
            }
        }
    }

    @Composable
    fun Status() {
        if (busy)
            PaneAlertDialog(
                onDismissRequest = {},
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        CircularProgressIndicator()
                        Text(
                            stringResource(R.string.pact_working),
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                },
                confirmButton = { ProtectWindow() },
            )
        TransferNotice(notice) { notice = null }
    }
}

/** The message of a biometric key that stops the action (ADR-054). */
private fun keyNotice(failure: RequestFailure): Int? =
    when (failure) {
        RequestFailure.BiometricKeyEnded -> R.string.biometric_key_stopped
        RequestFailure.BiometricKeyUnreadable -> R.string.biometric_key_unreadable
        else -> null
    }
