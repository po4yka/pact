// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.ApprovalKeyKind
import dev.po4yka.pact.core.ffi.AuthorizationStep
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.SigningAction
import dev.po4yka.pact.core.platform.ApprovalKeyStore
import dev.po4yka.pact.core.platform.PromptHost
import java.security.Signature
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

@RunWith(AndroidJUnit4::class)
class PromptApprovalSignerTest {
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).get()
    private val unusedSignature: Signature = Signature.getInstance("SHA256withECDSA")

    private fun signer(authorizer: PromptAuthorizer = PromptAuthorizer { _, _, _, _, _ -> }) =
        PromptApprovalSigner(ApprovalKeyStore(), PromptHost { activity }, authorizer)

    private fun cancelledAt(signer: PromptApprovalSigner, position: Int): Boolean =
        try {
            signer.sign(
                ApprovalKeyKind.Classic,
                byteArrayOf(1),
                SigningAction.Approve,
                AuthorizationStep(position, 2),
            )
            false
        } catch (failure: DecisionException) {
            failure.failure == DecisionFailure.Cancelled
        }

    @Test
    fun aRetiredSignerCancelsALaterStepAtOnce() {
        val signer = signer()
        signer.retire()
        assertTrue(cancelledAt(signer, position = 2))
    }

    @Test
    fun aFirstStepEndsTheRetirement() {
        val signer = signer()
        signer.retire()
        assertFalse(cancelledAt(signer, position = 1))
        assertFalse(cancelledAt(signer, position = 2))
    }

    @Test
    fun retiringTellsTheAuthorizerToCancel() {
        var cancels = 0
        val signer =
            signer(
                object : PromptAuthorizer {
                    override fun authorize(
                        activity: Activity,
                        signature: Signature,
                        action: SigningAction,
                        step: AuthorizationStep,
                        biometricOnly: Boolean,
                    ) = Unit

                    override fun cancel() {
                        cancels++
                    }
                },
            )
        signer.retire()
        assertEquals(1, cancels)
    }

    @Test
    fun cancellingEndsAPromptThatBlocksTheThread() {
        val started = CountDownLatch(1)
        val authorizer =
            BlockingAuthorizer(isRetired = { false }) { _, _, _, _, _ ->
                started.countDown()
                awaitCancellation()
            }
        var cancelled = false
        val thread = thread {
            cancelled =
                try {
                    authorizer.authorize(
                        activity,
                        unusedSignature,
                        SigningAction.Approve,
                        STEP,
                        false,
                    )
                    false
                } catch (_: CancellationException) {
                    true
                }
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        authorizer.cancel()
        thread.join(5_000)
        assertFalse(thread.isAlive)
        assertTrue(cancelled)
    }

    @Test
    fun aPromptThatStartsAfterTheRetirementIsCancelledWhenItStarts() {
        val authorizer =
            BlockingAuthorizer(isRetired = { true }) { _, _, _, _, _ -> awaitCancellation() }
        assertTrue(
            try {
                authorizer.authorize(activity, unusedSignature, SigningAction.Approve, STEP, false)
                false
            } catch (_: CancellationException) {
                true
            },
        )
    }

    @Test
    fun withoutAnActivityTheSignatureIsCancelledBeforeAnyKeyIsTouched() {
        val signer = PromptApprovalSigner(ApprovalKeyStore(), PromptHost { null })
        try {
            signer.sign(
                ApprovalKeyKind.Classic,
                byteArrayOf(1),
                SigningAction.Approve,
                AuthorizationStep(1, 2),
            )
            fail("The call must not sign.")
        } catch (failure: DecisionException) {
            assertEquals(DecisionFailure.Cancelled, failure.failure)
        }
    }
}

private val STEP = AuthorizationStep(1, 2)
