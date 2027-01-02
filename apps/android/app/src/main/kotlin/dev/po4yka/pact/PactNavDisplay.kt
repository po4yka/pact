// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.WindowAdaptiveInfo
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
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
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import androidx.savedstate.serialization.SavedStateConfiguration
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.PaneBackHandler
import dev.po4yka.pact.core.designsystem.backPreview
import dev.po4yka.pact.core.designsystem.rememberBackProgress
import dev.po4yka.pact.feature.about.AboutKey
import dev.po4yka.pact.feature.about.CodesKey
import dev.po4yka.pact.feature.about.ContactsKey
import dev.po4yka.pact.feature.about.ProfileKey
import dev.po4yka.pact.feature.about.ReplyPracticeKey
import dev.po4yka.pact.feature.about.RequestsKey
import dev.po4yka.pact.feature.about.SettingsKey
import dev.po4yka.pact.feature.about.aboutEntries
import dev.po4yka.pact.feature.about.aboutNavKeys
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
        AboutKey -> {
            if (stack.last() == VaultKey) onLeaveVault()
            if (stack.last() != SettingsKey) stack.subList(1, stack.size).clear()
            stack.add(key)
        }
        CodesKey,
        ReplyPracticeKey -> {
            if (stack.last() == VaultKey) onLeaveVault()
            if (stack.last() == CodesKey || stack.last() == ReplyPracticeKey)
                stack.removeAt(stack.lastIndex)
            if (stack.last() != SettingsKey) stack.subList(1, stack.size).clear()
            stack.add(key)
        }
        SettingsKey,
        ContactsKey,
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

private val WelcomePractice.destination: NavKey
    get() =
        when (this) {
            WelcomePractice.Codes -> CodesKey
            WelcomePractice.Replies -> ReplyPracticeKey
        }

private val NavKey.destination: NavKey
    get() =
        when (this) {
            AboutKey,
            is ProfileKey -> SettingsKey
            CodesKey -> ContactsKey
            ReplyPracticeKey -> RequestsKey
            else -> this
        }

/**
 * Shows the destinations of the app in a navigation suite. [adaptiveInfo] selects the type of the
 * suite ([navigationSuiteType]). A test sets it to give a posture, for example the tabletop
 * posture.
 */
@Suppress("LongMethod")
@Composable
fun PactNavDisplay(
    onLeaveVault: () -> Unit,
    modifier: Modifier = Modifier,
    haptics: Boolean = true,
    setHaptics: (Boolean) -> Unit = {},
    openSystem: () -> Unit = {},
    awaitVaultEntry: Boolean = false,
    vaultRequests: Int = 0,
    transferRequests: Int = 0,
    contactRequests: Int = 0,
    adaptiveInfo: WindowAdaptiveInfo = currentWindowAdaptiveInfoV2(),
    contacts: (@Composable (onTask: (Boolean) -> Unit) -> Unit)? = null,
    requests: (@Composable (onTask: (Boolean) -> Unit) -> Unit)? = null,
    content: @Composable (welcome: WelcomeActions) -> Unit,
) {
    var taskScreen by remember { mutableStateOf(false) }
    var welcomeVisible by remember { mutableStateOf(awaitVaultEntry) }
    val contactsHost by rememberUpdatedState(contacts)
    val requestsHost by rememberUpdatedState(requests)
    val backStack = rememberNavBackStack(navigationStateConfiguration, VaultKey)
    val select: (NavKey) -> Unit = { openDestination(backStack, it, onLeaveVault) }
    val mode = stringResource(if (TRIAL_AVAILABLE) R.string.mode_trial else R.string.mode_local)
    val currentHaptics by rememberUpdatedState(haptics)
    val welcome =
        WelcomeActions(
            practice = { exercise -> select(exercise.destination) },
            visible = { visible -> welcomeVisible = visible },
            mode = mode,
        )
    VaultRequestEffect(vaultRequests) { openDestination(backStack, VaultKey, onLeaveVault) }
    VaultRequestEffect(transferRequests) { openDestination(backStack, RequestsKey, onLeaveVault) }
    VaultRequestEffect(contactRequests) { openDestination(backStack, ContactsKey, onLeaveVault) }
    val current = if (SettingsKey in backStack) SettingsKey else backStack.last().destination
    PactDestinations(
        current,
        select,
        adaptiveInfo,
        modifier = modifier,
        span =
            when (backStack.last()) {
                VaultKey -> !welcomeVisible
                AboutKey,
                is ProfileKey -> true
                ContactsKey -> contacts != null
                RequestsKey -> TRIAL_AVAILABLE && requests != null
                else -> false
            },
        showNavigation = !taskScreen && !(current == VaultKey && welcomeVisible),
    ) { split ->
        val pane = (backStack.last() as? ProfileKey)?.takeIf { split }
        val displayStack = if (pane == null) backStack else backStack.dropLast(1)
        val backProgress = rememberBackProgress()
        val transitions = rememberNavTransitions()
        val shareProfile = !split && PactTheme.motionEnabled
        val decorators =
            listOf(
                rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                rememberViewModelStoreNavEntryDecorator<NavKey>(),
            )
        key(current) {
            SharedTransitionLayout {
                val bounds = profileBounds(shareProfile)
                NavDisplay(
                    backStack = displayStack,
                    modifier = Modifier.fillMaxSize(),
                    onBack = backStack::popDestination,
                    transitionSpec = { transitions.push },
                    popTransitionSpec = { transitions.pop },
                    predictivePopTransitionSpec = { transitions.pop },
                    entryDecorators = decorators,
                    entryProvider =
                        entryProvider {
                            entry<VaultKey> { content(welcome) }
                            entry<SettingsKey> {
                                PactSettings(mode, currentHaptics, setHaptics, openSystem, select)
                            }
                            aboutEntries(
                                afterCodes = {
                                    NextPracticeStep(
                                        WelcomePractice.Codes,
                                        TRIAL_AVAILABLE && contactsHost != null,
                                        select,
                                    )
                                },
                                afterReplies = {
                                    NextPracticeStep(
                                        WelcomePractice.Replies,
                                        TRIAL_AVAILABLE && requestsHost != null,
                                        select,
                                    )
                                },
                                finishCodes = { FinishPractice(backStack::popDestination) },
                                finishReplies = { FinishPractice(backStack::popDestination) },
                                paneSelection = pane,
                                bounds = bounds,
                                paneModifier = Modifier.backPreview(backProgress),
                                onOpenProfile = select,
                                onBack = backStack::closeProfile,
                                onUp = backStack::popDestination,
                                contacts = {
                                    contactsHost?.let { host -> { host { taskScreen = it } } }
                                },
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

private fun SharedTransitionScope.profileBounds(
    shareProfile: Boolean,
): @Composable (String) -> Modifier = { id ->
    if (!shareProfile) Modifier
    else
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState(id),
            animatedVisibilityScope = LocalNavAnimatedContentScope.current,
        )
}

/** Opens the Vault destination each time the "Lock vault" shortcut increments [requests]. */
@Composable
private fun VaultRequestEffect(requests: Int, open: () -> Unit) {
    val latestOpen by rememberUpdatedState(open)
    LaunchedEffect(requests) { if (requests > 0) latestOpen() }
}

/**
 * The type of the navigation suite for [adaptiveInfo] (docs/DESIGN.md §9.3). It is a navigation bar
 * when the width is compact, when the height is compact, or when the device is in the tabletop
 * posture. Otherwise it is a navigation rail.
 */
internal fun navigationSuiteType(adaptiveInfo: WindowAdaptiveInfo): NavigationSuiteType =
    NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(adaptiveInfo)

/**
 * Shows the destinations in a navigation suite around [content]. When [showNavigation] is false,
 * the suite type is None: the suite is not in the composition, the scaffold does not consume its
 * insets, and the content pads for the system bars itself.
 */
@Composable
private fun PactDestinations(
    current: NavKey,
    select: (NavKey) -> Unit,
    adaptiveInfo: WindowAdaptiveInfo,
    span: Boolean,
    modifier: Modifier = Modifier,
    showNavigation: Boolean = true,
    content: @Composable (Boolean) -> Unit,
) {
    val fold = adaptiveInfo.windowFold()
    val suiteType =
        if (fold?.vertical == false) NavigationSuiteType.NavigationBar
        else navigationSuiteType(adaptiveInfo)
    NavigationSuiteScaffold(
        navigationSuiteItems = {
            destinations.forEach { item ->
                item(
                    selected = current == item.key,
                    onClick = { select(item.key) },
                    icon = { DestinationIcon(item) },
                    label = { Text(stringResource(item.label)) },
                )
            }
        },
        modifier = modifier.fillMaxSize(),
        layoutType = if (showNavigation) suiteType else NavigationSuiteType.None,
    ) {
        DestinationPanes(fold, span, content)
    }
}

private data class Destination(val key: NavKey, val label: Int, val icon: Int)

private val destinations =
    listOf(
        Destination(VaultKey, R.string.tab_vault, R.drawable.tab_vault),
        Destination(
            RequestsKey,
            if (TRIAL_AVAILABLE) R.string.tab_requests else R.string.tab_examples,
            R.drawable.tab_requests,
        ),
        Destination(
            ContactsKey,
            if (TRIAL_AVAILABLE) R.string.tab_contacts else R.string.tab_codes,
            R.drawable.tab_contacts,
        ),
        Destination(SettingsKey, R.string.tab_settings, R.drawable.tab_settings),
    )

@Composable
private fun DestinationIcon(item: Destination) {
    Icon(painterResource(item.icon), contentDescription = null)
}
