// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import dev.po4yka.pact.core.ffi.CoreInfo
import dev.po4yka.pact.core.ffi.CryptoProfile
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.ProfileId

@Composable
internal fun AboutScreen(
    onOpenProfile: (ProfileId) -> Unit,
    selection: ProfileId? = null,
    viewModel: AboutViewModel = hiltViewModel(),
    onUp: (() -> Unit)? = null,
    bounds: @Composable (String) -> Modifier = { Modifier },
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    AboutContent(
        uiState = uiState,
        onOpenProfile = onOpenProfile,
        onRetry = viewModel::retry,
        selection = selection,
        bounds = bounds,
        onUp = onUp,
    )
}

@Composable
internal fun AboutContent(
    uiState: AboutUiState,
    onOpenProfile: (ProfileId) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    selection: ProfileId? = null,
    onUp: (() -> Unit)? = null,
    bounds: @Composable (String) -> Modifier = { Modifier },
) {
    Scaffold(
        modifier = modifier,
        topBar = { if (onUp != null) UpBar(onUp) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        val contentModifier = Modifier.fillMaxSize().consumeWindowInsets(innerPadding)
        when (uiState) {
            AboutUiState.Loading ->
                MessageContent(
                    title = stringResource(R.string.about_title),
                    message = stringResource(R.string.about_loading),
                    contentPadding = innerPadding,
                    modifier = contentModifier,
                )
            is AboutUiState.Loaded ->
                CoreInfoContent(
                    info = uiState.info,
                    selection = selection,
                    bounds = bounds,
                    onOpenProfile = onOpenProfile,
                    contentPadding = innerPadding,
                    modifier = contentModifier,
                )
            is AboutUiState.Failed ->
                ErrorContent(
                    title = stringResource(R.string.about_title),
                    category = uiState.category,
                    onRetry = onRetry,
                    contentPadding = innerPadding,
                    modifier = contentModifier,
                )
        }
    }
}

@Composable
private fun CoreInfoContent(
    info: CoreInfo,
    selection: ProfileId?,
    onOpenProfile: (ProfileId) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    bounds: @Composable (String) -> Modifier,
) {
    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        item(key = "title") {
            ScreenTitle(stringResource(R.string.about_title))
            AboutToken()
        }
        item(key = "profiles") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.about_profiles_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.about_profiles_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(items = info.profiles, key = { it.id.value }) { profile ->
            ProfileRow(profile, profile.id == selection, onOpenProfile, bounds(profile.id.value))
        }
        item(key = "version") {
            Text(
                stringResource(R.string.about_technical),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, top = 20.dp).semantics { heading() },
            )
            ListItem(supportingContent = { Text(info.coreVersion) }) {
                Text(stringResource(R.string.about_core_version_label))
            }
        }
    }
}

@Composable
private fun ProfileRow(
    profile: CryptoProfile,
    isSelected: Boolean,
    onOpenProfile: (ProfileId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val background by
        animateColorAsState(
            if (isSelected) colors.secondaryContainer else colors.surfaceContainer,
            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "Profile selection",
        )
    Column(
        modifier =
            Modifier.widthIn(max = 600.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 3.dp)
                .then(modifier)
                .clip(MaterialTheme.shapes.large)
                .background(background)
                .semantics { selected = isSelected }
                .clickable(
                    role = Role.Button,
                    onClick = dropUnlessResumed { onOpenProfile(profile.id) },
                )
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(profile.purpose.labelRes()),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            Icon(
                painterResource(R.drawable.profile_disclosure),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            stringResource(profile.status.usageRes()),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            profile.id.value,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.labelLarge,
            fontFamily = FontFamily.Monospace,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
internal fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 16.dp).semantics { heading() },
    )
}

@Composable
internal fun MessageContent(
    title: String?,
    message: String,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        if (title != null) item(key = "title") { ScreenTitle(title) }
        item(key = "message") {
            Row(
                Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator()
                Text(text = message, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
internal fun ErrorContent(
    title: String?,
    category: PactErrorCategory,
    onRetry: (() -> Unit)?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        if (title != null) item(key = "title") { ScreenTitle(title) }
        item(key = "message") {
            Text(
                text = stringResource(category.messageRes()),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        if (onRetry != null) {
            item(key = "retry") {
                Button(
                    onClick = onRetry,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                ) {
                    Text(stringResource(R.string.about_retry))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpBar(onUp: () -> Unit) {
    TopAppBar(
        title = {},
        navigationIcon = {
            IconButton(onClick = dropUnlessResumed { onUp() }) {
                Icon(
                    painterResource(R.drawable.profile_back),
                    contentDescription = stringResource(R.string.profile_back),
                )
            }
        },
    )
}
