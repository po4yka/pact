// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.setValue
import dev.po4yka.pact.core.ffi.VaultContact

internal class JournalPosition {
    var selected by mutableStateOf<VaultContact?>(null)
    val contacts = LazyListState()
    var records = LazyListState()
    val expanded = mutableStateSetOf<Int>()

    fun open(contact: VaultContact?) {
        selected = contact
        records = LazyListState()
        expanded.clear()
    }
}
