// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure

/** Keep the confirmation tied to the displayed directory and to the lifetime of the session. */
@Stable
internal class DirectoryOperation(private val model: InboxModel, private val book: ContactBook) {
    var notice by mutableStateOf<Int?>(null)
    private var busy by mutableStateOf(false)

    /** Reopen the same pairing after a rejection. A failure to resume must lock the inbox. */
    fun run(failure: Int, block: suspend () -> Unit) {
        model.withSelection(book) {
            model.launchExclusive {
                busy = true
                try {
                    block()
                } catch (error: RequestException) {
                    if (error.failure == RequestFailure.OutcomeUnknown) throw error
                    val session = checkNotNull(model.persistent)
                    val selected = book.selected
                    if (selected == null) session.hasIdentity() else session.select(selected)
                    if (error.failure != RequestFailure.Cancelled) notice = failure
                } finally {
                    busy = false
                }
            }
        }
    }

    @Composable
    fun Status() {
        if (busy)
            AlertDialog(
                onDismissRequest = {},
                text = { CircularProgressIndicator() },
                confirmButton = { ProtectWindow() },
            )
        TransferNotice(notice) { notice = null }
    }
}
