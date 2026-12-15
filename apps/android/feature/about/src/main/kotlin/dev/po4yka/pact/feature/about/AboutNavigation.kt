// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import dev.po4yka.pact.core.ffi.ProfileId
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.PolymorphicModuleBuilder
import kotlinx.serialization.modules.subclass

/** The key of the screen that shows the version of the core and its profiles. */
@Serializable data object AboutKey : NavKey

/**
 * The key of the screen that shows one cryptographic profile.
 *
 * The key contains the opaque identifier of the profile and no other data. The screen gets the data
 * of the profile from the Rust core (docs/PLATFORM-STACK.md §3.5).
 */
@Serializable data class ProfileKey(val profileId: String) : NavKey

/** Registers the serializers of the navigation keys of this feature. */
fun PolymorphicModuleBuilder<NavKey>.aboutNavKeys() {
    subclass(AboutKey::class)
    subclass(ProfileKey::class)
}

/** Adds the entries of this feature to the navigation display of the application. */
fun EntryProviderScope<NavKey>.aboutEntries(
    onOpenProfile: (ProfileKey) -> Unit,
    onBack: () -> Unit,
) {
    entry<AboutKey> {
        AboutScreen(onOpenProfile = { id: ProfileId -> onOpenProfile(ProfileKey(id.value)) })
    }
    entry<ProfileKey> { key -> ProfileScreen(key, onBack) }
}
