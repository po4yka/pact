// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactAccess

/** The search and the access filter in one card. [empty] is true when no contact matches. */
@Composable
internal fun SearchDevices(filter: DirectoryFilter, empty: Boolean) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        OutlinedCard(Modifier.fillMaxWidth()) {
            SearchField(filter)
            HorizontalDivider()
            AccessFilter(filter)
        }
        if (empty) Text(stringResource(R.string.directory_empty), Modifier.padding(top = 16.dp))
        if (filter.active) {
            TextButton(filter::reset) { Text(stringResource(R.string.directory_reset)) }
        }
    }
}

@Composable
private fun SearchField(filter: DirectoryFilter) {
    TextField(
        value = filter.query,
        onValueChange = { filter.query = it },
        modifier = Modifier.fillMaxWidth().sensitiveData(),
        label = { Text(stringResource(R.string.directory_query)) },
        leadingIcon = {
            Icon(painterResource(R.drawable.request_search), contentDescription = null)
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
    )
}

@Composable
private fun AccessFilter(filter: DirectoryFilter) {
    var open by remember { mutableStateOf(false) }
    Box {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable(role = Role.DropdownList) { open = true },
            leadingContent = {
                Icon(painterResource(R.drawable.request_filter), contentDescription = null)
            },
            supportingContent = { Text(stringResource(filter.access.label)) },
            trailingContent = {
                Icon(painterResource(R.drawable.request_expand), contentDescription = null)
            },
        ) {
            Text(stringResource(R.string.directory_access))
        }
        DropdownMenu(open, { open = false }) {
            (listOf(null) + ContactAccess.entries).forEach { access ->
                DropdownMenuItem(
                    text = { Text(stringResource(access.label)) },
                    onClick = {
                        filter.access = access
                        open = false
                    },
                    modifier = Modifier.semantics { selected = filter.access == access },
                    trailingIcon = {
                        if (filter.access == access) {
                            Icon(
                                painterResource(DesignR.drawable.symbol_check),
                                contentDescription = null,
                            )
                        }
                    },
                )
            }
        }
    }
}

private val ContactAccess?.label: Int
    get() = this?.filterLabel() ?: R.string.directory_all
