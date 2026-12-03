// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.VaultSession
import dev.po4yka.pact.core.ffi.VaultStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VaultViewModelTest {
    @Test
    fun aLatePromptCannotRestoreTheLabelAfterTheActivityStops() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val blocked = RecordingVault()
            val fresh = RecordingVault()
            val model = VaultViewModel(dispatcher)
            model.enterForeground { blocked }
            model.unlock()
            testScheduler.runCurrent()
            assertTrue(blocked.called)
            model.leaveForeground()
            assertTrue(blocked.locked)
            model.enterForeground { fresh }
            model.unlock()
            testScheduler.runCurrent()
            fresh.answer.complete(VaultStatus(2uL, "Current session"))
            testScheduler.runCurrent()
            blocked.answer.complete(VaultStatus(1uL, "Stale session"))
            testScheduler.runCurrent()
            assertEquals("Current session", model.uiState.value.status?.label)
            assertFalse(fresh.locked)
            model.leaveForeground()
            assertNull(model.uiState.value.status)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun workQueuedBeforeBackgroundCannotStartInTheNextSession() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val model = VaultViewModel(dispatcher)
            val blocked = RecordingVault()
            val fresh = RecordingVault()
            model.enterForeground { blocked }
            model.create()
            model.leaveForeground()
            model.enterForeground { fresh }
            testScheduler.runCurrent()
            assertFalse(blocked.called)
            assertFalse(fresh.called)
            assertFalse(fresh.locked)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun aFailedRotationClearsThePrivateModelAndReportsTheRustError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val model = VaultViewModel(dispatcher)
            val vault = RecordingVault()
            model.enterForeground { vault }
            model.unlock()
            vault.answer.complete(VaultStatus(1uL, "Private name"))
            testScheduler.runCurrent()
            assertEquals("Private name", model.uiState.value.status?.label)
            model.rotate()
            testScheduler.runCurrent()
            assertNull(model.uiState.value.status)
            assertEquals(PactErrorCategory.STORAGE_FAILURE, model.uiState.value.error)
            assertTrue(vault.locked)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class RecordingVault : VaultSession {
        val answer = CompletableDeferred<VaultStatus>()
        var called = false
        var locked = false

        override suspend fun unlockVault(): VaultStatus {
            called = true
            return answer.await()
        }

        override suspend fun createVault() = unlockVault()

        override suspend fun verifyRecipientSeed() = unlockVault()

        override suspend fun setVaultLabel(label: String) = unlockVault()

        override suspend fun rotateDek(): VaultStatus =
            throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)

        override fun lockVault() {
            locked = true
        }
    }
}
