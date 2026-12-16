// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import dev.po4yka.pact.core.ffi.CryptoProfile

@Composable
internal fun ProfileScreen(
    key: ProfileKey,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ProfileViewModel =
        hiltViewModel<ProfileViewModel, ProfileViewModel.Factory>(
            key = key.profileId,
            creationCallback = { factory -> factory.create(key) },
        ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ProfileContent(
        uiState = uiState,
        onRetry = viewModel::retry,
        onBack = onBack,
        modifier = modifier,
    )
}

/**
 * The content of the profile screen for one state. The name of the profile is on the screen only
 * when the core reported the profile.
 */
@Composable
internal fun ProfileContent(
    uiState: ProfileUiState,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { ProfileAppBar(onBack) },
    ) { innerPadding ->
        val contentModifier = Modifier.fillMaxSize().consumeWindowInsets(innerPadding)
        when (uiState) {
            ProfileUiState.Loading ->
                MessageContent(
                    title = null,
                    message = stringResource(R.string.about_loading),
                    contentPadding = innerPadding,
                    modifier = contentModifier,
                )
            is ProfileUiState.Loaded ->
                ProfileDetails(
                    profile = uiState.profile,
                    contentPadding = innerPadding,
                    modifier = contentModifier,
                )
            ProfileUiState.UnknownProfile ->
                LazyColumn(modifier = contentModifier, contentPadding = innerPadding) {
                    item {
                        Text(
                            stringResource(R.string.profile_unknown),
                            Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            is ProfileUiState.Failed ->
                ErrorContent(
                    title = null,
                    category = uiState.category,
                    onRetry = onRetry,
                    contentPadding = innerPadding,
                    modifier = contentModifier,
                )
        }
    }
}

@Composable
private fun ProfileAppBar(onBack: () -> Unit) {
    TopAppBar(
        title = { Text(stringResource(R.string.profile_title)) },
        navigationIcon = {
            IconButton(onClick = dropUnlessResumed { onBack() }) {
                Icon(
                    painterResource(R.drawable.profile_back),
                    contentDescription = stringResource(R.string.profile_back),
                )
            }
        },
    )
}

/**
 * The profile summary, then the status with its explanation (docs/DESIGN.md §1). The content and
 * the order are the same as on iOS. The purpose and the usage are two nodes, so TalkBack reads the
 * purpose as a heading.
 */
@Composable
private fun ProfileDetails(
    profile: CryptoProfile,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        item(key = "title") { ScreenTitle(profile.id.value) }
        item(key = "summary") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    stringResource(profile.purpose.labelRes()),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(profile.status.usageRes()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "status_header") {
            Text(
                stringResource(R.string.profile_status_label),
                modifier =
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp).semantics {
                        heading()
                    },
                style = MaterialTheme.typography.titleMedium,
            )
        }
        item(key = "status") {
            ListItem(
                supportingContent = { Text(stringResource(profile.status.descriptionRes())) },
            ) {
                Text(stringResource(profile.status.labelRes()))
            }
        }
    }
}
