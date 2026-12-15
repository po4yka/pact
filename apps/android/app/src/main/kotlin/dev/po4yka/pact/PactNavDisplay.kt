// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.savedstate.serialization.SavedStateConfiguration
import dev.po4yka.pact.feature.about.AboutKey
import dev.po4yka.pact.feature.about.aboutEntries
import dev.po4yka.pact.feature.about.aboutNavKeys
import dev.po4yka.pact.feature.vault.VaultKey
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

/** The top-level navigation display. The application owns the back stack as state. */
@Composable
fun PactNavDisplay(modifier: Modifier = Modifier, vaultContent: @Composable (() -> Unit) -> Unit) {
    val backStack = rememberNavBackStack(navigationStateConfiguration, VaultKey)
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators =
            listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
        entryProvider =
            entryProvider {
                entry<VaultKey> { vaultContent { backStack.add(AboutKey) } }
                aboutEntries(
                    onOpenProfile = { key -> backStack.add(key) },
                    onBack = { backStack.removeLastOrNull() },
                )
            },
    )
}
