// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.po4yka.pact.core.ffi.CryptoProfile
import dev.po4yka.pact.core.ffi.PactCore
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The state of the screen that shows one cryptographic profile. */
sealed interface ProfileUiState {
    data object Loading : ProfileUiState

    data class Loaded(val profile: CryptoProfile) : ProfileUiState

    /** The core does not know the profile of the navigation key. The screen shows no profile. */
    data object UnknownProfile : ProfileUiState

    /** The core rejected the call. The screen shows no profile. */
    data class Failed(val category: PactErrorCategory) : ProfileUiState
}

/**
 * Loads the profile of a [ProfileKey] from the Rust core.
 *
 * A key can come from the saved state of an earlier process. The model shows a profile only if the
 * current core reports a profile with the identifier of the key.
 */
@HiltViewModel(assistedFactory = ProfileViewModel.Factory::class)
class ProfileViewModel
@AssistedInject
constructor(@Assisted private val key: ProfileKey, private val core: PactCore) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(key: ProfileKey): ProfileViewModel
    }

    private val mutableUiState = MutableStateFlow<ProfileUiState>(ProfileUiState.Loading)
    val uiState: StateFlow<ProfileUiState> = mutableUiState.asStateFlow()

    init {
        load()
    }

    fun retry() {
        if (mutableUiState.value is ProfileUiState.Failed) load()
    }

    private fun load() {
        mutableUiState.value = ProfileUiState.Loading
        viewModelScope.launch {
            mutableUiState.value =
                try {
                    val profile = core.coreInfo().profiles.find { it.id.value == key.profileId }
                    if (profile == null) ProfileUiState.UnknownProfile
                    else ProfileUiState.Loaded(profile)
                } catch (exception: PactCoreException) {
                    ProfileUiState.Failed(exception.category)
                }
        }
    }
}
