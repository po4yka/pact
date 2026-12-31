// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.hardware.biometrics.BiometricPrompt
import dev.po4yka.pact.core.ffi.AuthorizationStep
import dev.po4yka.pact.core.ffi.BiometricKeyProblem
import dev.po4yka.pact.core.ffi.BiometricUse
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.OperationId
import dev.po4yka.pact.core.ffi.RequestDecider
import dev.po4yka.pact.core.ffi.SignedAnswer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DecisionFlowTest {
    private class FakeDecider : RequestDecider {
        val calls = mutableListOf<Pair<OperationId, Decision>>()
        val steps = CompletableDeferred<Unit>()
        var failure: DecisionFailure? = null

        override suspend fun decide(
            operationId: OperationId,
            decision: Decision,
            onStep: (AuthorizationStep) -> Unit,
        ): SignedAnswer {
            calls += operationId to decision
            onStep(AuthorizationStep(1, 2))
            steps.await()
            onStep(AuthorizationStep(2, 2))
            failure?.let { throw DecisionException(it) }
            return SignedAnswer(byteArrayOf(1, 2, 3), decision)
        }

        var withoutBiometricKey = 0

        override suspend fun approveWithoutBiometricKey(
            operationId: OperationId,
            onStep: (AuthorizationStep) -> Unit,
        ): SignedAnswer {
            withoutBiometricKey++
            return SignedAnswer(byteArrayOf(4), Decision.Approve)
        }
    }

    private fun TestScope.flow(decider: RequestDecider, prompts: Int = 2) =
        DecisionFlow(request(prompts = prompts), decider, this)

    @Test
    fun anApprovalOpensOneConfirmationStepBeforeTheSystemPrompts() =
        runTest(StandardTestDispatcher()) {
            val decider = FakeDecider()
            val flow = flow(decider)
            flow.select(Decision.Approve)
            assertEquals(DecisionState.Confirming, flow.state.value)
            assertTrue(decider.calls.isEmpty())
            flow.confirm()
            advanceUntilIdle()
            assertEquals(
                DecisionState.Authorizing(Decision.Approve, AuthorizationStep(1, 2)),
                flow.state.value,
            )
            decider.steps.complete(Unit)
            advanceUntilIdle()
            val signed = flow.state.value as DecisionState.Signed
            assertEquals(Decision.Approve, signed.answer.decision)
            assertEquals(listOf(OPERATION to Decision.Approve), decider.calls)
        }

    @Test
    fun theOrdinaryKeyIsOfferedOnlyWhenTheBiometricKeyCannotSign() = runTest {
        val decider = FakeDecider()
        fun flow(use: BiometricUse, failed: Boolean = false) =
            DecisionFlow(request(prompts = 2).copy(biometricKey = use), decider, this, failed)
        assertFalse(flow(BiometricUse.Ready).offersOrdinaryKey)
        assertFalse(flow(BiometricUse.NotUsed, failed = true).offersOrdinaryKey)
        assertTrue(flow(BiometricUse.Ready, failed = true).offersOrdinaryKey)

        val unusable = flow(BiometricUse.Unusable(BiometricKeyProblem.Off))
        unusable.select(Decision.Approve)
        assertEquals(DecisionState.Reviewing, unusable.state.value)
        unusable.selectOrdinary()
        assertEquals(DecisionState.ConfirmingWithoutBiometricKey, unusable.state.value)
        unusable.confirm()
        advanceUntilIdle()
        assertTrue(unusable.state.value is DecisionState.Signed)
        assertEquals(1, decider.withoutBiometricKey)
        assertTrue(decider.calls.isEmpty())
    }

    @Test
    fun onlyAFailedBiometricApprovalCountsAgainstTheKey() = runTest {
        val decider = FakeDecider().apply { failure = DecisionFailure.Cancelled }
        decider.steps.complete(Unit)
        val request = request(prompts = 2).copy(biometricKey = BiometricUse.Ready)
        val declined = DecisionFlow(request, decider, this)
        declined.select(Decision.Decline)
        advanceUntilIdle()
        assertFalse(declined.keyGaveNoSignature)
        val approved = DecisionFlow(request, decider, this)
        approved.select(Decision.Approve)
        approved.confirm()
        advanceUntilIdle()
        assertTrue(approved.keyGaveNoSignature)
    }

    @Test
    fun expiryStopsAnIdleDecisionAndCannotInterruptAPrompt() = runTest {
        val decider = FakeDecider()
        val confirming = flow(decider)
        confirming.select(Decision.Approve)
        confirming.expire()
        confirming.confirm()
        assertEquals(DecisionState.Expired, confirming.state.value)
        val signing = flow(decider)
        signing.select(Decision.Decline)
        signing.expire()
        decider.steps.complete(Unit)
        advanceUntilIdle()
        assertTrue(signing.state.value is DecisionState.Signed)
        assertEquals(listOf(OPERATION to Decision.Decline), decider.calls)
    }

    @Test
    fun aDeclineGoesToTheSystemPromptDirectly() =
        runTest(StandardTestDispatcher()) {
            val decider = FakeDecider()
            val flow = flow(decider)
            flow.select(Decision.Decline)
            assertEquals(DecisionState.Authorizing(Decision.Decline, null), flow.state.value)
            decider.steps.complete(Unit)
            advanceUntilIdle()
            assertEquals(listOf(OPERATION to Decision.Decline), decider.calls)
            assertTrue(flow.state.value is DecisionState.Signed)
        }

    @Test
    fun cancelOfTheConfirmationStepReturnsToTheReviewWithoutADecision() =
        runTest(StandardTestDispatcher()) {
            val decider = FakeDecider()
            val flow = flow(decider)
            flow.select(Decision.Approve)
            flow.cancelConfirmation()
            advanceUntilIdle()
            assertEquals(DecisionState.Reviewing, flow.state.value)
            assertTrue(decider.calls.isEmpty())
        }

    @Test
    fun aFailedPromptGivesItsOwnFailureAndTheReviewCanOpenAgain() =
        runTest(StandardTestDispatcher()) {
            val decider = FakeDecider().apply { failure = DecisionFailure.Lockout }
            val flow = flow(decider)
            flow.select(Decision.Decline)
            decider.steps.complete(Unit)
            advanceUntilIdle()
            assertEquals(DecisionState.Failed(DecisionFailure.Lockout), flow.state.value)
        }

    @Test
    fun anUnexpectedErrorEndsAsAnInternalFailureAndNotOnTheWait() =
        runTest(StandardTestDispatcher()) {
            val flow =
                flow(RequestDecider { _, _, _ -> throw IllegalStateException("native signer") })
            flow.select(Decision.Decline)
            advanceUntilIdle()
            assertEquals(DecisionState.Failed(DecisionFailure.Internal), flow.state.value)
        }

    @Test
    fun aLateStepDoesNotHideTheSignedAnswer() =
        runTest(StandardTestDispatcher()) {
            var late: ((AuthorizationStep) -> Unit)? = null
            val flow =
                flow(
                    RequestDecider { _, decision, onStep ->
                        late = onStep
                        SignedAnswer(byteArrayOf(1), decision)
                    },
                )
            flow.select(Decision.Decline)
            advanceUntilIdle()
            val thread = Thread { late?.invoke(AuthorizationStep(2, 2)) }
            thread.start()
            thread.join()
            assertTrue(flow.state.value is DecisionState.Signed)
        }

    @Test
    fun aDecisionThatIsNotPermittedOrASecondPressDoesNothing() =
        runTest(StandardTestDispatcher()) {
            val decider = FakeDecider()
            val flow = DecisionFlow(request(decisions = listOf(Decision.Decline)), decider, this)
            flow.select(Decision.Approve)
            assertEquals(DecisionState.Reviewing, flow.state.value)
            flow.confirm()
            assertEquals(DecisionState.Reviewing, flow.state.value)
            flow.select(Decision.Decline)
            flow.select(Decision.Decline)
            decider.steps.complete(Unit)
            advanceUntilIdle()
            assertEquals(1, decider.calls.size)
        }

    @Test
    fun eachPromptErrorHasItsOwnFailure() {
        assertEquals(
            DecisionFailure.Cancelled,
            authorizationFailure(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED),
        )
        assertEquals(
            DecisionFailure.Cancelled,
            authorizationFailure(BiometricPrompt.BIOMETRIC_ERROR_CANCELED),
        )
        assertEquals(
            DecisionFailure.Timeout,
            authorizationFailure(BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT),
        )
        assertEquals(
            DecisionFailure.Lockout,
            authorizationFailure(BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT),
        )
        assertEquals(
            DecisionFailure.Unavailable,
            authorizationFailure(BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL),
        )
        assertEquals(
            DecisionFailure.Failed,
            authorizationFailure(BiometricPrompt.BIOMETRIC_ERROR_UNABLE_TO_PROCESS),
        )
    }
}
