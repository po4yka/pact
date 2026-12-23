// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.ffi.VaultSession
import dev.po4yka.pact.core.ffi.VaultStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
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
    fun journalPreparationIsExplicitAndBoundToOneSnapshot() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val session = RecordingVault()
            val model = VaultViewModel(dispatcher)
            val snapshot = VaultStatus(1uL, "Home", 1uL, null)
            session.answer.complete(snapshot)
            model.enterForeground { session }
            model.unlock()
            testScheduler.runCurrent()
            model.actionsFor(VaultStatus(1uL, "Home", 1uL, null)).prepare()
            testScheduler.runCurrent()
            assertEquals(0, session.migrations)
            val actions = model.actionsFor(snapshot)
            actions.prepare()
            actions.prepare()
            testScheduler.runCurrent()
            model.lock()
            actions.prepare()
            testScheduler.runCurrent()
            assertEquals(1, session.migrations)
            assertNull(model.uiState.value.status)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun reopenedLessonSurvivesActivityReplacementUntilClosed() = runTest {
        val model = VaultViewModel(StandardTestDispatcher(testScheduler))
        val setup = VaultUiState(entry = VaultEntry.RESUME)
        model.welcome.select(null)
        model.welcome.openHelp()
        assertEquals(WelcomeStep.Ready, model.welcome.current.value?.step)
        model.welcome.select(WelcomeStep.Pair)
        model.leaveForeground()
        model.enterForeground { RecordingVault() }
        val restored = model.welcome.current.value
        assertEquals(WelcomeStep.Pair, restored?.visibleIn(setup))
        model.welcome.select(null)
        assertNull(model.welcome.current.value)
    }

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
            fresh.answer.complete(VaultStatus(2uL, "Current session", 1uL, null))
            testScheduler.runCurrent()
            blocked.answer.complete(VaultStatus(1uL, "Stale session", 1uL, null))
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
    fun anOldConfirmationCannotRotateTheNewRecipientKey() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val model = VaultViewModel(dispatcher)
            val vault = RecordingVault()
            model.enterForeground { vault }
            val first = VaultStatus(1uL, "Private name", 1uL, null)
            vault.answer.complete(first)
            model.unlock()
            testScheduler.runCurrent()
            val actions = model.actionsFor(first)
            actions.rotateRecipient()
            actions.rotateRecipient()
            testScheduler.runCurrent()
            assertEquals(2uL, model.uiState.value.status?.recipientGeneration)
            assertEquals(1uL, model.uiState.value.status?.retiringGeneration)
            actions.rotateRecipient()
            testScheduler.runCurrent()
            assertEquals(1, vault.rotations)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun aPromptFreeCheckNeverOpensTheVaultAndRetiresWithTheSession() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val model = VaultViewModel(dispatcher)
            val vault = RecordingVault()
            model.enterForeground { vault }
            model.checkEntry()
            assertTrue(model.uiState.value.checking)
            testScheduler.runCurrent()
            assertEquals(VaultEntry.UNLOCK, model.uiState.value.entry)
            assertFalse(vault.called)
            assertNull(model.uiState.value.status)
            model.leaveForeground()
            assertTrue(vault.locked)
            assertEquals(VaultUiState(), model.uiState.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun onlyTheCurrentOperationGivesFeedbackAndTheNextLockClearsItsResult() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val model = VaultViewModel(dispatcher)
            val signals = mutableListOf<VaultFeedback>()
            backgroundScope.launch { model.feedbackEvents.collect { signals += it } }
            val vault = RecordingVault()
            model.enterForeground { vault }
            model.unlock()
            assertEquals(VaultOperation.UNLOCK, model.uiState.value.operation)
            vault.answer.complete(VaultStatus(1uL, "Personal", 1uL, null))
            testScheduler.runCurrent()
            assertTrue(signals.isEmpty())
            model.verifySeed()
            assertEquals(VaultOperation.VERIFY, model.uiState.value.operation)
            testScheduler.runCurrent()
            assertEquals(VaultOperation.VERIFY, model.uiState.value.completed)
            assertEquals(listOf(VaultFeedback.CONFIRM), signals)
            model.rotate()
            assertNull(model.uiState.value.completed)
            testScheduler.runCurrent()
            assertEquals(listOf(VaultFeedback.CONFIRM, VaultFeedback.REJECT), signals)
            assertNull(model.uiState.value.status)
            assertTrue(model.feedbackEvents.replayCache.isEmpty())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun disablingFeedbackAffectsSuccessAndFailureAndDoesNotSurviveANewModel() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val model = VaultViewModel(dispatcher)
            val signals = mutableListOf<VaultFeedback>()
            backgroundScope.launch { model.feedbackEvents.collect { signals += it } }
            model.setHapticsEnabled(false)
            val vault = RecordingVault()
            model.enterForeground { vault }
            model.unlock()
            vault.answer.complete(VaultStatus(1uL, "Personal", 1uL, null))
            testScheduler.runCurrent()
            model.verifySeed()
            testScheduler.runCurrent()
            model.rotate()
            testScheduler.runCurrent()
            assertTrue(signals.isEmpty())
            model.leaveForeground()
            assertFalse(model.hapticsEnabled.value)
            assertTrue(VaultViewModel(dispatcher).hapticsEnabled.value)
        } finally {
            Dispatchers.resetMain()
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class VaultRecoveryTest {
    @Test
    fun aFailedRotationClearsThePrivateModelAndReportsTheRustError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val model = VaultViewModel(dispatcher)
            val vault = RecordingVault()
            model.enterForeground { vault }
            model.unlock()
            vault.answer.complete(VaultStatus(1uL, "Private name", 1uL, null))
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

    @Test
    fun aRestartKeepsOnlyTheFailureCategoryUntilTheNextAttempt() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val vault = RecordingVault()
            val model = VaultViewModel(dispatcher)
            model.enterForeground { vault }
            model.create()
            vault.answer.completeExceptionally(
                PactCoreException(PactErrorCategory.UNSUPPORTED_CAPABILITY),
            )
            testScheduler.runCurrent()
            model.leaveForeground()
            model.leaveForeground()
            val next = RecordingVault()
            model.enterForeground { next }
            assertTrue(vault.locked)
            assertEquals(
                VaultUiState(error = PactErrorCategory.UNSUPPORTED_CAPABILITY),
                model.uiState.value,
            )
            model.unlock()
            assertNull(model.uiState.value.error)
            next.answer.complete(VaultStatus(1uL, "Fresh", 1uL, null))
            testScheduler.runCurrent()
            assertEquals("Fresh", model.uiState.value.status?.label)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun aCommitWarningSurvivesRepeatedLocksAndAFailedUnlockUntilTheNextSnapshot() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val blocked = RecordingVault()
            val model = VaultViewModel(dispatcher)
            model.enterForeground { blocked }
            model.create()
            testScheduler.runCurrent()
            model.leaveForeground()
            blocked.answer.completeExceptionally(
                PactCoreException(PactErrorCategory.OUTCOME_UNKNOWN),
            )
            testScheduler.runCurrent()
            model.leaveForeground()
            assertEquals(VaultUiState(needsReconciliation = true), model.uiState.value)

            val rejected = RecordingVault()
            model.enterForeground { rejected }
            model.create()
            testScheduler.runCurrent()
            assertEquals(VaultUiState(needsReconciliation = true), model.uiState.value)
            model.unlock()
            rejected.answer.completeExceptionally(PactCoreException(PactErrorCategory.CANCELLED))
            testScheduler.runCurrent()
            assertTrue(model.uiState.value.needsReconciliation)
            assertEquals(PactErrorCategory.CANCELLED, model.uiState.value.error)
            assertEquals(VaultEntry.UNLOCK, model.uiState.value.entry)

            val next = RecordingVault()
            model.enterForeground { next }
            model.unlock()
            assertTrue(model.uiState.value.needsReconciliation)
            next.answer.complete(VaultStatus(2uL, "Current", 1uL, null))
            testScheduler.runCurrent()
            assertFalse(model.uiState.value.needsReconciliation)
            assertNull(model.uiState.value.error)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun aLateCommitWarningCannotReplaceANewerVerifiedSnapshot() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val blocked = RecordingVault()
            val model = VaultViewModel(dispatcher)
            model.enterForeground { blocked }
            model.create()
            testScheduler.runCurrent()
            model.lock()
            val next = RecordingVault()
            model.enterForeground { next }
            model.unlock()
            val current = VaultStatus(2uL, "Current", 1uL, null)
            next.answer.complete(current)
            testScheduler.runCurrent()
            blocked.answer.completeExceptionally(
                PactCoreException(PactErrorCategory.OUTCOME_UNKNOWN),
            )
            testScheduler.runCurrent()
            assertEquals(VaultUiState(status = current), model.uiState.value)
            assertFalse(next.locked)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun anUnknownOutcomeAllowsOnlyAReadAndAnUnlock() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val failed = RecordingVault()
            val model = VaultViewModel(dispatcher)
            model.enterForeground { failed }
            model.create()
            failed.answer.completeExceptionally(
                PactCoreException(PactErrorCategory.OUTCOME_UNKNOWN),
            )
            testScheduler.runCurrent()
            val next = RecordingVault()
            model.enterForeground { next }
            model.create()
            model.save("Work")
            model.rotate()
            model.verifySeed()
            testScheduler.runCurrent()
            assertFalse(next.called)
            assertNull(model.uiState.value.operation)
            next.entryResult = VaultEntry.RESUME
            model.checkEntry()
            testScheduler.runCurrent()
            assertNull(model.uiState.value.entry)
            assertTrue(model.uiState.value.needsReconciliation)
            val valid = RecordingVault()
            model.enterForeground { valid }
            model.checkEntry()
            testScheduler.runCurrent()
            assertEquals(VaultEntry.UNLOCK, model.uiState.value.entry)
            assertTrue(model.uiState.value.needsReconciliation)
            assertFalse(valid.called)
            model.unlock()
            valid.answer.complete(VaultStatus(5uL, "Work", 2uL, null))
            testScheduler.runCurrent()
            assertTrue(model.uiState.value.reconciled)
            assertFalse(model.uiState.value.needsReconciliation)
            assertNull(model.uiState.value.completed)
            assertEquals("Work", model.uiState.value.status?.label)
        } finally {
            Dispatchers.resetMain()
        }
    }
}

private class RecordingVault : VaultSession {
    val answer = CompletableDeferred<VaultStatus>()

    var entryResult = VaultEntry.UNLOCK

    override suspend fun entry() = entryResult

    var called = false
    var locked = false
    var rotations = 0

    override suspend fun unlockVault(): VaultStatus {
        called = true
        return answer.await()
    }

    override suspend fun createVault() = unlockVault()

    var migrations = 0

    override suspend fun prepareJournal(): VaultStatus {
        migrations++
        return answer.await()
    }

    override suspend fun cleanJournal() = answer.await()

    override suspend fun verifyRecipientSeed() = unlockVault()

    override suspend fun rotateRecipientSeed(): VaultStatus {
        rotations++
        return VaultStatus(1uL, "Private name", 2uL, 1uL)
    }

    override suspend fun setVaultLabel(label: String) = unlockVault()

    override suspend fun rotateDek(): VaultStatus =
        throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)

    override fun lockVault() {
        locked = true
    }
}
