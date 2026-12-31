// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import android.os.SystemClock
import dev.po4yka.pact.core.ffi.generated.trial.TrialClock
import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import dev.po4yka.pact.core.ffi.generated.trial.TrialManagement
import dev.po4yka.pact.core.ffi.generated.trial.TrialNative
import dev.po4yka.pact.core.ffi.generated.trial.TrialPublicKeys
import dev.po4yka.pact.core.ffi.generated.trial.TrialStep
import java.util.concurrent.atomic.AtomicReference

internal class SignerNative(
    private val signer: Lazy<ApprovalSigner>,
    private val signerFailure: AtomicReference<DecisionFailure?>,
    private val activeAction: AtomicReference<SigningAction?>,
    private val stepListener: AtomicReference<((AuthorizationStep) -> Unit)?>,
) : TrialNative, TrialManagement {
    override fun signManagementClassic(message: ByteArray, step: TrialStep): ByteArray =
        sign(ApprovalKeyKind.Classic, message, step, management = true)

    override fun signManagementQuantum(message: ByteArray, step: TrialStep): ByteArray =
        sign(ApprovalKeyKind.Quantum, message, step, management = true)

    override fun keys(): TrialPublicKeys = signerFailure.fromSigner {
        signer.value.approvalKeys().toTrial()
    }

    override fun managementKeys(): TrialPublicKeys = signerFailure.fromSigner {
        signer.value.managementKeys().toTrial()
    }

    override fun signClassic(message: ByteArray, step: TrialStep): ByteArray =
        sign(ApprovalKeyKind.Classic, message, step)

    override fun signQuantum(message: ByteArray, step: TrialStep): ByteArray =
        sign(ApprovalKeyKind.Quantum, message, step)

    override fun biometricKeys(): TrialPublicKeys? = signerFailure.fromSigner {
        signer.value.biometricKeys()?.toTrial()
    }

    override fun signBiometricClassic(message: ByteArray, step: TrialStep): ByteArray =
        sign(ApprovalKeyKind.Classic, message, step, biometric = true)

    override fun signBiometricQuantum(message: ByteArray, step: TrialStep): ByteArray =
        sign(ApprovalKeyKind.Quantum, message, step, biometric = true)

    override fun clock(): TrialClock =
        TrialClock(
            SystemClock.elapsedRealtime().toULong(),
            System.currentTimeMillis().toULong(),
        )

    private fun sign(
        kind: ApprovalKeyKind,
        message: ByteArray,
        step: TrialStep,
        management: Boolean = false,
        biometric: Boolean = false,
    ): ByteArray = signerFailure.fromSigner {
        val action = activeAction.get() ?: throw DecisionException(DecisionFailure.Unavailable)
        val purpose = action.forKey(management)
        val prompt = AuthorizationStep(step.position.toInt(), step.total.toInt())
        stepListener.get()?.invoke(prompt)
        if (biometric) {
            signer.value.signBiometric(kind, message, purpose, prompt)
        } else {
            signer.value.sign(kind, message, purpose, prompt)
        }
    }
}

@Suppress("TooGenericExceptionCaught", "SwallowedException")
private fun <T> AtomicReference<DecisionFailure?>.fromSigner(block: () -> T): T =
    try {
        block()
    } catch (error: DecisionException) {
        set(error.failure)
        throw if (error.failure == DecisionFailure.Cancelled) {
            TrialException.Cancelled()
        } else {
            TrialException.Unavailable()
        }
    } catch (error: TrialException) {
        throw error
    } catch (_: Exception) {
        compareAndSet(null, DecisionFailure.Unavailable)
        throw TrialException.Unavailable()
    }
