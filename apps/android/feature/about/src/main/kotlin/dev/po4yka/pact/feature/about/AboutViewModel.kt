// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.po4yka.pact.core.ffi.CoreInfo
import dev.po4yka.pact.core.ffi.PactCore
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The state of the screen that shows the Rust core. */
sealed interface AboutUiState {
    data object Loading : AboutUiState

    data class Loaded(val info: CoreInfo) : AboutUiState

    /** The core rejected the call. The screen shows no data of the core. */
    data class Failed(val category: PactErrorCategory) : AboutUiState
}

@HiltViewModel
class AboutViewModel @Inject constructor(private val core: PactCore) : ViewModel() {
    private val mutableUiState = MutableStateFlow<AboutUiState>(AboutUiState.Loading)
    val uiState: StateFlow<AboutUiState> = mutableUiState.asStateFlow()

    init {
        load()
    }

    /** Asks the core again after a failure. */
    fun retry() {
        if (mutableUiState.value is AboutUiState.Failed) load()
    }

    private fun load() {
        mutableUiState.value = AboutUiState.Loading
        viewModelScope.launch {
            mutableUiState.value =
                try {
                    AboutUiState.Loaded(core.coreInfo())
                } catch (exception: PactCoreException) {
                    AboutUiState.Failed(exception.category)
                }
        }
    }
}
