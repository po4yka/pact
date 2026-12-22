// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Owns the child jobs of the pairing and review screens for one inbox. */
internal class InboxFlows(private val session: RequestSession, private val scope: CoroutineScope) {
    private var reviewScope: CoroutineScope? = null
    private var pairingScope: CoroutineScope? = null
    private var pairing: PairingModel? = null

    val pairingSaved: Boolean
        get() = pairing?.state?.value?.step == PairingStep.Waiting

    /** True while a lock of the session loses the work of both people. */
    val pairingInProgress: Boolean
        get() = pairing?.state?.value?.step?.inProgress == true

    private fun childScope(): CoroutineScope =
        CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    fun pair(
        exit: () -> Unit,
        restart: () -> Unit,
        uncertain: () -> Unit,
        lockSession: () -> Unit,
        deviceName: DeviceNameDraft? = null,
    ): RequestRoute.Pairing {
        val flowScope = childScope()
        val flow =
            PairingModel(
                session,
                flowScope,
                exit,
                restart = restart,
                uncertain = uncertain,
                lockSession = lockSession,
                deviceName = deviceName,
            )
        pairingScope = flowScope
        pairing = flow
        return RequestRoute.Pairing(flow)
    }

    fun review(request: PreparedRequest, onDecision: (DecisionState) -> Unit): RequestRoute.Review {
        stopReview()
        val flowScope = childScope()
        val flow = DecisionFlow(request, session, flowScope)
        reviewScope = flowScope
        flowScope.launch { flow.state.collect { onDecision(it) } }
        return RequestRoute.Review(request, flow)
    }

    fun stopPairing() {
        pairing?.close()
        pairing = null
        pairingScope?.cancel()
        pairingScope = null
    }

    fun stopReview() {
        reviewScope?.cancel()
        reviewScope = null
    }
}
