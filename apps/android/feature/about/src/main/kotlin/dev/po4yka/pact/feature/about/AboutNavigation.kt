// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.SinglePane
import dev.po4yka.pact.core.designsystem.paneWidths
import dev.po4yka.pact.core.ffi.ProfileId
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.PolymorphicModuleBuilder
import kotlinx.serialization.modules.subclass

/** The key of the screen that shows the version of the core and its profiles. */
@Serializable data object AboutKey : NavKey

@Serializable data object SettingsKey : NavKey

/**
 * The key of the screen that shows one cryptographic profile.
 *
 * The key contains the opaque identifier of the profile and no other data. The screen gets the data
 * of the profile from the Rust core (docs/PLATFORM-STACK.md §3.5).
 */
@Serializable data class ProfileKey(val profileId: String) : NavKey

/** A sample answer never opens an inbox, even in a build with a trial session. */
@Serializable data object ReplyPracticeKey : NavKey

/** Registers the serializers of the navigation keys of this feature. */
fun PolymorphicModuleBuilder<NavKey>.aboutNavKeys() {
    subclass(ContactsKey::class)
    subclass(CodesKey::class)
    subclass(RequestsKey::class)
    subclass(ReplyPracticeKey::class)
    subclass(AboutKey::class)
    subclass(SettingsKey::class)
    subclass(ProfileKey::class)
}

/**
 * Adds the entries of this feature to the navigation display of the application.
 *
 * [paneModifier] applies to the detail pane of the wide layout only. The predictive back gesture
 * uses it for the preview. [requests] gives the screen that replaces the practice screen of the
 * Requests destination when the build has the request flow. The entry reads it each time it
 * composes, because the display keeps the content of an entry that it made before.
 */
fun EntryProviderScope<NavKey>.aboutEntries(
    paneSelection: ProfileKey? = null,
    bounds: @Composable (String) -> Modifier = { Modifier },
    paneModifier: Modifier = Modifier,
    onOpenProfile: (ProfileKey) -> Unit,
    onBack: () -> Unit,
    afterCodes: (@Composable () -> Unit)? = null,
    afterReplies: (@Composable () -> Unit)? = null,
    finishCodes: (@Composable () -> Unit)? = null,
    finishReplies: (@Composable () -> Unit)? = null,
    contacts: () -> (@Composable () -> Unit)? = { null },
    requests: () -> (@Composable () -> Unit)? = { null },
    onUp: (() -> Unit)? = null,
) {
    val open: (ProfileId) -> Unit = { onOpenProfile(ProfileKey(it.value)) }
    entry<ContactsKey> { contacts()?.invoke() ?: ContactPractice(afterAnswer = afterCodes) }
    entry<CodesKey> { ContactPractice(afterAnswer = afterCodes, content = finishCodes) }
    entry<ReplyPracticeKey> { RequestPractice(afterAnswer = afterReplies, content = finishReplies) }
    entry<RequestsKey> { requests()?.invoke() ?: RequestPractice() }
    entry<AboutKey> {
        AboutLayout(
            selection = paneSelection,
            paneModifier = paneModifier,
            list = {
                AboutScreen(
                    onOpenProfile = open,
                    onUp = onUp,
                    bounds = bounds,
                    selection = paneSelection?.let { profile -> ProfileId(profile.profileId) },
                )
            },
            detail = { profile ->
                ProfileScreen(profile, onBack, modifier = bounds(profile.profileId))
            },
        )
    }
    entry<ProfileKey> { key ->
        AboutLayout(
            selection = key,
            paneModifier = paneModifier,
            list = { AboutScreen(onOpenProfile = open, selection = ProfileId(key.profileId)) },
            detail = { profile ->
                ProfileScreen(profile, onBack, modifier = bounds(profile.profileId))
            },
        )
    }
}

/** A resize keeps the navigation key. The available width already excludes the navigation rail. */
@Composable
internal fun AboutLayout(
    selection: ProfileKey?,
    list: @Composable () -> Unit,
    detail: @Composable (ProfileKey) -> Unit,
    modifier: Modifier = Modifier,
    paneModifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val panes = paneWidths(maxWidth, PactTheme.contentFold)
        if (panes != null) {
            val listWidth = panes.list
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(listWidth)) { list() }
                VerticalDivider(Modifier.width(panes.gap), thickness = 1.dp)
                Surface(Modifier.weight(1f).fillMaxSize().then(paneModifier)) {
                    ProfilePane(selection, detail)
                }
            }
        } else {
            SinglePane { if (selection == null) list() else detail(selection) }
        }
    }
}

@Composable
private fun ProfilePane(selection: ProfileKey?, detail: @Composable (ProfileKey) -> Unit) {
    val pane: @Composable (ProfileKey?) -> Unit = { profile ->
        if (profile == null) {
            Box(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Vertical + WindowInsetsSides.End,
                        ),
                    )
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.profile_select),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        } else {
            detail(profile)
        }
    }
    if (PactTheme.motionEnabled) {
        Crossfade(
            targetState = selection,
            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "Profile details",
            content = { pane(it) },
        )
    } else pane(selection)
}
