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
    fun retryKeepsTheRouteAndCoalescesRepeatedTaps() = runTest {
        val core =
            FakePactCore(
                Answer.Rejection(PactErrorCategory.STORAGE_FAILURE),
                Answer.Info(sampleCoreInfo),
            )
        val model = ProfileViewModel(ProfileKey("Pact-Vault-1"), core)
        model.uiState.test {
            assertEquals(ProfileUiState.Loading, awaitItem())
            assertEquals(ProfileUiState.Failed(PactErrorCategory.STORAGE_FAILURE), awaitItem())
            model.retry()
            model.retry()
            assertEquals(ProfileUiState.Loading, awaitItem())
            assertEquals(ProfileUiState.Loaded(sampleCoreInfo.profiles.last()), awaitItem())
            assertEquals(2, core.calls)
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
