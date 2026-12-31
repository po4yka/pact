// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.HistoryRef
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * How a pairing ended. [locked] is true after a failure, which locks the session. [added] is the
 * device ID of the contact that the pairing added.
 */
internal class PairingEnd(val locked: Boolean, val added: String?)

/** Owns the child jobs of the pairing and review screens for one inbox. */
internal class InboxFlows(private val session: RequestSession, private val scope: CoroutineScope) {
    private var reviewScope: CoroutineScope? = null
    private var pairingScope: CoroutineScope? = null
    private var pairing: PairingModel? = null

    /** The request for which the biometric key gave no signature (ADR-054). */
    private var biometricFailed: HistoryRef? = null

    /** True when a lock pauses the pairing. */
    val pausesPairing: Boolean
        get() = pairing?.pauses == true

    private fun childScope(): CoroutineScope =
        CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    fun pair(
        exit: () -> Unit,
        restart: () -> Unit,
        uncertain: () -> Unit,
        lockSession: () -> Unit,
        contacts: List<SavedContact> = emptyList(),
        deviceName: DeviceNameDraft? = null,
    ): RequestRoute.Pairing {
        val flowScope = childScope()
        val flow =
            PairingModel(
                session,
                flowScope,
                exit,
                contacts,
                restart = restart,
                uncertain = uncertain,
                lockSession = lockSession,
                deviceName = deviceName,
            )
        pairingScope = flowScope
        pairing = flow
        flow.resume()
        return RequestRoute.Pairing(flow)
    }

    /** The next review of a request whose biometric approval failed offers the ordinary key. */
    fun review(request: PreparedRequest, onDecision: (DecisionState) -> Unit): RequestRoute.Review {
        stopReview()
        val flowScope = childScope()
        val failed = request.historyRef != null && request.historyRef == biometricFailed
        val flow = DecisionFlow(request, session, flowScope, failed)
        reviewScope = flowScope
        flowScope.launch {
            flow.state.collect {
                if (flow.keyGaveNoSignature) biometricFailed = request.historyRef
                onDecision(it)
            }
        }
        return RequestRoute.Review(request, flow)
    }

    fun stopPairing(): PairingEnd {
        val flow = pairing
        flow?.close()
        pairing = null
        pairingScope?.cancel()
        pairingScope = null
        return PairingEnd(
            locked = flow?.state?.value?.step == PairingStep.Stopped,
            added = flow?.added,
        )
    }

    fun stopReview() {
        reviewScope?.cancel()
        reviewScope = null
    }
}
