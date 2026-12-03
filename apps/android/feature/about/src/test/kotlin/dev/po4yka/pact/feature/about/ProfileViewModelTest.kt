// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import app.cash.turbine.test
import dev.po4yka.pact.core.ffi.PactErrorCategory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ProfileViewModelTest {
    @get:Rule internal val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun theModelShowsTheProfileOfTheKey() = runTest {
        val viewModel =
            ProfileViewModel(ProfileKey("Pact-Seal-2"), FakePactCore(Answer.Info(sampleCoreInfo)))

        viewModel.uiState.test {
            assertEquals(ProfileUiState.Loading, awaitItem())
            assertEquals(ProfileUiState.Loaded(sampleCoreInfo.profiles[1]), awaitItem())
        }
    }

    @Test
    fun aKeyThatTheCoreDoesNotKnowShowsNoProfile() = runTest {
        for (unknown in listOf("Pact-Sign-2", "pact-sign-1", "")) {
            val viewModel =
                ProfileViewModel(ProfileKey(unknown), FakePactCore(Answer.Info(sampleCoreInfo)))

            viewModel.uiState.test {
                assertEquals(ProfileUiState.Loading, awaitItem())
                assertEquals(ProfileUiState.UnknownProfile, awaitItem())
            }
        }
    }

    @Test
    fun aRejectionOfTheCoreShowsNoProfile() = runTest {
        val core = FakePactCore(Answer.Rejection(PactErrorCategory.LOCKED))
        val viewModel = ProfileViewModel(ProfileKey("Pact-Sign-1"), core)

        viewModel.uiState.test {
            assertEquals(ProfileUiState.Loading, awaitItem())
            assertEquals(ProfileUiState.Failed(PactErrorCategory.LOCKED), awaitItem())
        }
    }
}
