// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import androidx.savedstate.serialization.SavedStateConfiguration
import dev.po4yka.pact.core.designsystem.PaneBackHandler
import dev.po4yka.pact.core.designsystem.backPreview
import dev.po4yka.pact.core.designsystem.rememberBackProgress
import dev.po4yka.pact.feature.about.AboutKey
import dev.po4yka.pact.feature.about.ContactsKey
import dev.po4yka.pact.feature.about.ProfileKey
import dev.po4yka.pact.feature.about.ReplyPracticeKey
import dev.po4yka.pact.feature.about.RequestsKey
import dev.po4yka.pact.feature.about.aboutEntries
import dev.po4yka.pact.feature.about.aboutNavKeys
import dev.po4yka.pact.feature.about.profilePaneWidth
import dev.po4yka.pact.feature.vault.VaultKey
import dev.po4yka.pact.feature.vault.WelcomeActions
import dev.po4yka.pact.feature.vault.WelcomePractice
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass

/**
 * The serializers of each navigation key of the application.
 *
 * The saved back stack can go to disk, so a key contains only opaque identifiers
 * (docs/PLATFORM-STACK.md §3.5). The list is explicit: the build does not find a serializer by
 * reflection, which R8 can break.
 */
private val navigationStateConfiguration = SavedStateConfiguration {
    serializersModule = SerializersModule {
        polymorphic(NavKey::class) {
            aboutNavKeys()
            subclass(VaultKey::class)
        }
    }
}

/** Keep Vault at the bottom of the stack. A profile replaces its sibling on wide screens. */
internal fun openDestination(stack: MutableList<NavKey>, key: NavKey, onLeaveVault: () -> Unit) {
    if (stack.last() == key) return
    when (key) {
        VaultKey -> stack.subList(1, stack.size).clear()
        AboutKey,
        ContactsKey,
        ReplyPracticeKey,
        RequestsKey -> {
            if (stack.last() == VaultKey) onLeaveVault()
            stack.subList(1, stack.size).clear()
            stack.add(key)
        }
        is ProfileKey ->
            when (stack.last()) {
                is ProfileKey -> stack[stack.lastIndex] = key
                AboutKey -> stack.add(key)
            }
    }
}

private fun MutableList<NavKey>.closeProfile() {
    if (lastOrNull() is ProfileKey) removeLastOrNull()
}

private fun MutableList<NavKey>.popDestination() {
    if (size > 1) removeLastOrNull()
}

@Suppress("LongMethod")
@Composable
fun PactNavDisplay(
    onLeaveVault: () -> Unit,
    modifier: Modifier = Modifier,
    vaultRequests: Int = 0,
    requests: (@Composable (onTask: (Boolean) -> Unit) -> Unit)? = null,
    content: @Composable (welcome: WelcomeActions) -> Unit,
) {
    var taskScreen by remember { mutableStateOf(false) }
    var welcomeVisible by remember { mutableStateOf(false) }
    val requestsHost by rememberUpdatedState(requests)
    val backStack = rememberNavBackStack(navigationStateConfiguration, VaultKey)
    val select: (NavKey) -> Unit = { openDestination(backStack, it, onLeaveVault) }
    VaultRequestEffect(vaultRequests) { openDestination(backStack, VaultKey, onLeaveVault) }
    val current =
        when (val top = backStack.last()) {
            is ProfileKey -> AboutKey
            ReplyPracticeKey -> RequestsKey
            else -> top
        }
    PactDestinations(
        current,
        select,
        modifier,
        showNavigation = !taskScreen && !(current == VaultKey && welcomeVisible),
    ) { split ->
        val pane = (backStack.last() as? ProfileKey)?.takeIf { split }
        val backProgress = rememberBackProgress()
        val transitions = rememberNavTransitions()
        val decorators =
            listOf(
                rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                rememberViewModelStoreNavEntryDecorator<NavKey>(),
            )
        key(current) {
            SharedTransitionLayout {
                val bounds: @Composable (String) -> Modifier = { id ->
                    if (split) Modifier
                    else
                        Modifier.sharedBounds(
                            sharedContentState = rememberSharedContentState(id),
                            animatedVisibilityScope = LocalNavAnimatedContentScope.current,
                        )
                }
                NavDisplay(
                    backStack = if (pane == null) backStack else backStack.dropLast(1),
                    modifier = Modifier.fillMaxSize(),
                    onBack = backStack::popDestination,
                    transitionSpec = { transitions.push },
                    popTransitionSpec = { transitions.pop },
                    predictivePopTransitionSpec = { transitions.pop },
                    entryDecorators = decorators,
                    entryProvider =
                        entryProvider {
                            entry<VaultKey> {
                                content(
                                    WelcomeActions(
                                        practice = {
                                            select(
                                                if (it == WelcomePractice.Codes) ContactsKey
                                                else ReplyPracticeKey,
                                            )
                                        },
                                        visible = { welcomeVisible = it },
                                    ),
                                )
                            }
                            aboutEntries(
                                paneSelection = pane,
                                bounds = bounds,
                                paneModifier = Modifier.backPreview(backProgress),
                                onOpenProfile = select,
                                onBack = backStack::closeProfile,
                                requests = {
                                    requestsHost?.let { host -> { host { taskScreen = it } } }
                                },
                            )
                        },
                )
            }
        }
        PaneBackHandler(enabled = pane != null, backProgress, backStack::closeProfile)
    }
}

/**
 * Consumes [insets] when [consume] is true. The content then does not pad for the bar that covers
 * them. Without a bar the content keeps the insets and pads for the system bars itself.
 */
private fun Modifier.consumeIf(consume: Boolean, insets: WindowInsets): Modifier =
    if (consume) consumeWindowInsets(insets) else this

/** Opens the Vault destination each time the "Lock vault" shortcut increments [requests]. */
@Composable
private fun VaultRequestEffect(requests: Int, open: () -> Unit) {
    val latestOpen by rememberUpdatedState(open)
    LaunchedEffect(requests) { if (requests > 0) latestOpen() }
}

@Composable
private fun PactDestinations(
    current: NavKey,
    select: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
    showNavigation: Boolean = true,
    content: @Composable (Boolean) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val barInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val wide = maxWidth >= 600.dp
        val coveredEdge = if (wide) WindowInsetsSides.Start else WindowInsetsSides.Bottom
        Row(Modifier.fillMaxSize()) {
            if (wide && showNavigation) {
                NavigationRail(
                    windowInsets =
                        barInsets.only(
                            WindowInsetsSides.Vertical + WindowInsetsSides.Start,
                        ),
                ) {
                    destinations.forEach { item ->
                        NavigationRailItem(
                            selected = current == item.key,
                            onClick = { select(item.key) },
                            icon = { DestinationIcon(item) },
                            label = { Text(stringResource(item.label)) },
                        )
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                BoxWithConstraints(
                    Modifier.weight(1f).consumeIf(showNavigation, barInsets.only(coveredEdge)),
                ) {
                    content(maxWidth >= profilePaneWidth)
                }
                if (!wide && showNavigation) {
                    NavigationBar(
                        windowInsets =
                            barInsets.only(
                                WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                            ),
                    ) {
                        destinations.forEach { item ->
                            NavigationBarItem(
                                selected = current == item.key,
                                onClick = { select(item.key) },
                                icon = { DestinationIcon(item) },
                                label = { Text(stringResource(item.label)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class Destination(val key: NavKey, val label: Int, val icon: Int)

private val destinations =
    listOf(
        Destination(VaultKey, R.string.tab_vault, R.drawable.tab_vault),
        Destination(RequestsKey, R.string.tab_requests, R.drawable.tab_requests),
        Destination(ContactsKey, R.string.tab_contacts, R.drawable.tab_contacts),
        Destination(AboutKey, R.string.tab_about, R.drawable.tab_about),
    )

@Composable
private fun DestinationIcon(item: Destination) {
    Icon(painterResource(item.icon), contentDescription = null)
}
