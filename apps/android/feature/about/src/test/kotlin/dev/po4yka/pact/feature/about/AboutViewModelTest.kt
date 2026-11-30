// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import app.cash.turbine.test
import dev.po4yka.pact.core.ffi.PactErrorCategory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AboutViewModelTest {
    @get:Rule internal val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun theModelShowsTheDescriptionFromTheCore() = runTest {
        val core = FakePactCore(Answer.Info(sampleCoreInfo))
        val viewModel = AboutViewModel(core)

        viewModel.uiState.test {
            assertEquals(AboutUiState.Loading, awaitItem())
            assertEquals(AboutUiState.Loaded(sampleCoreInfo), awaitItem())
        }
        assertEquals(1, core.calls)
    }

    @Test
    fun eachRejectionOfTheCoreIsShownAsItsCategory() = runTest {
        for (category in PactErrorCategory.entries) {
            val viewModel = AboutViewModel(FakePactCore(Answer.Rejection(category)))

            viewModel.uiState.test {
                assertEquals(AboutUiState.Loading, awaitItem())
                assertEquals(AboutUiState.Failed(category), awaitItem())
            }
        }
    }

    @Test
    fun aRetryAfterAFailureAsksTheCoreAgain() = runTest {
        val core =
            FakePactCore(
                Answer.Rejection(PactErrorCategory.INTERNAL_FAILURE),
                Answer.Info(sampleCoreInfo),
            )
        val viewModel = AboutViewModel(core)

        viewModel.uiState.test {
            assertEquals(AboutUiState.Loading, awaitItem())
            assertEquals(AboutUiState.Failed(PactErrorCategory.INTERNAL_FAILURE), awaitItem())

            viewModel.retry()

            assertEquals(AboutUiState.Loading, awaitItem())
            assertEquals(AboutUiState.Loaded(sampleCoreInfo), awaitItem())
        }
        assertEquals(2, core.calls)
    }

    @Test
    fun aRetryWithoutAFailureDoesNotCallTheCore() = runTest {
        val core = FakePactCore(Answer.Info(sampleCoreInfo))
        val viewModel = AboutViewModel(core)

        viewModel.uiState.test {
            assertEquals(AboutUiState.Loading, awaitItem())
            assertEquals(AboutUiState.Loaded(sampleCoreInfo), awaitItem())

            viewModel.retry()

            expectNoEvents()
        }
        assertEquals(1, core.calls)
    }
}
