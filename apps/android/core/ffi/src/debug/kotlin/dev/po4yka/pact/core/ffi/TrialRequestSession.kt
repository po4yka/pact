// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import android.os.SystemClock
import dev.po4yka.pact.core.ffi.generated.trial.TrialClock
import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import dev.po4yka.pact.core.ffi.generated.trial.TrialExchange
import dev.po4yka.pact.core.ffi.generated.trial.TrialIntent
import dev.po4yka.pact.core.ffi.generated.trial.TrialManagement
import dev.po4yka.pact.core.ffi.generated.trial.TrialNative
import dev.po4yka.pact.core.ffi.generated.trial.TrialPublicKeys
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrDecoder
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrEncoder
import dev.po4yka.pact.core.ffi.generated.trial.TrialStep
import dev.po4yka.pact.core.ffi.generated.trial.trialActionPreview
import dev.po4yka.pact.core.ffi.generated.trial.trialCheckArchive
import dev.po4yka.pact.core.ffi.generated.trial.trialDeviceName
import dev.po4yka.pact.core.ffi.generated.trial.trialPaymentPreview
import java.util.concurrent.atomic.AtomicReference
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Only the typed failure can cross the adapter. Do not retain a native exception as a cause. */
internal inline fun <T> trialCall(block: () -> T): T {
    val failure =
        try {
            return block()
        } catch (error: TrialException) {
            error.toRequestFailure()
        }
    throw RequestException(failure)
}

/** The number of system prompts of a decision: one for each Keystore key. */
private const val AUTHORIZATION_PROMPTS: UByte = 2u

/**
 * Makes the request session of the trial path (ADR-038). The session loads the native library at
 * its first call, not here. [signer] makes the native signer. The session calls it once, at its
 * first use, so a build without a session never makes a signer. [deviceNames] gives the names of
 * this device in the order of preference. The offer carries the first name that the core accepts,
 * or [FALLBACK_DEVICE_NAME].
 */
public fun requestSession(
    signer: () -> ApprovalSigner,
    dispatcher: CoroutineDispatcher,
    deviceNames: () -> List<String>,
    store: RequestStore,
): RequestSession? =
    TrialRequestSession(signer, dispatcher, deviceNames, store) { native ->
        TrialExchange.persistent(native, AUTHORIZATION_PROMPTS, StoreAdapter(store))
    }

/** The device name of the offer when the system gives no name that the core accepts. */
internal const val FALLBACK_DEVICE_NAME: String = "Android"

/**
 * Returns the normal form of the first name of [names] that [normalize] accepts, or
 * [FALLBACK_DEVICE_NAME]. [normalize] is the rule of the core by default. The core cuts a long name
 * and rejects a name with a control or an invisible character (ADR-038).
 */
internal fun offerDeviceName(
    names: List<String>,
    normalize: (String) -> String? = ::trialDeviceName,
): String = names.firstNotNullOfOrNull(normalize) ?: FALLBACK_DEVICE_NAME

/**
 * The request session on the trial exchange of `pact-trial`. Each call runs on [dispatcher], and
 * the calls run one after the other, because the exchange holds one operation. An error closes the
 * exchange (ADR-038): the session drops it and makes a new one at the next call. The only error
 * that keeps the exchange is the one that [keepsExchange] names.
 */
@Suppress("TooManyFunctions") // One function for each call of the RequestSession API.
internal class TrialRequestSession(
    signerFactory: () -> ApprovalSigner,
    private val dispatcher: CoroutineDispatcher,
    private val deviceNames: () -> List<String>,
    private val store: RequestStore,
    private val exchangeFactory: (TrialNative) -> TrialExchange,
) : PersistentRequests, DeviceEnrollment, ArchiveOperations, RemotePairing, EmergencyExport {
    private val signer = lazy(signerFactory)
    private val mutex = Mutex()
    private val current =
        ExchangeWindow<TrialExchange> {
            it.lock()
            it.close()
        }
    private val signerFailure = AtomicReference<DecisionFailure?>(null)
    private val activeAction = AtomicReference<SigningAction?>(null)
    private val stepListener = AtomicReference<((AuthorizationStep) -> Unit)?>(null)
    private val native = SignerNative()

    override suspend fun contact(): String? = call { it.contact()?.deviceId }

    override suspend fun request(): ByteArray =
        call(TrialIntent.CONTACT_CHECK) {
            signing(SigningAction.Request) { it.request(TrialIntent.CONTACT_CHECK) }
        }

    override suspend fun hasIdentity(): Boolean = call { it.hasIdentity() }

    override suspend fun contacts(): ImmutableList<SavedContact> = call {
        it.contacts().map { device -> device.toModel() }.toImmutableList()
    }

    override suspend fun select(contact: SavedContact): ResumedContact? = call {
        val id = contact.id()
        if (it.currentRotation(id).display().pausesRequests) {
            it.beginPairing()
            return@call null
        }
        val restored = it.select(id)
        ResumedContact(
            restored.contact.toModel(),
            restored.outgoing,
            restored.review?.toModel(),
            restored.reply,
        )
    }

    override suspend fun beginPairing() = call { it.beginPairing() }

    override suspend fun revoke(contact: SavedContact) = call { it.revoke(contact.id()) }

    override suspend fun cancelPending() = call { it.cancelPending() }

    override suspend fun history(): ImmutableList<RequestRecord> = call {
        it.history().map { item -> item.toModel() }.toImmutableList()
    }

    override suspend fun clearHistory() = call { it.clearHistory() }

    override suspend fun preview(payment: PaymentInput): RequestTerms.ClaimConfirmation =
        withContext(dispatcher) {
            trialCall { trialPaymentPreview(payment.toTrial()).toModel() }
        }

    override suspend fun preview(action: Consent.Family): Consent.Family =
        withContext(dispatcher) {
            trialCall { trialActionPreview(action.action()).toModel() }
        }

    override suspend fun target(contact: SavedContact, change: DeviceChange): Consent.Device =
        call {
            it.deviceTarget(contact.id()).toModel(change)
        }

    override suspend fun requestConsent(terms: Consent): ByteArray = call {
        signing(SigningAction.Request) { it.requestAction(terms.toTrial()) }
    }

    override suspend fun requestDeferred(payment: PaymentInput?): ByteArray = call {
        signing(SigningAction.Request) {
            if (payment == null) it.requestDeferred()
            else it.requestPaymentDeferred(payment.toTrial())
        }
    }

    override suspend fun requestPayment(payment: PaymentInput): ByteArray = call {
        signing(SigningAction.Request) { it.requestPayment(payment.toTrial()) }
    }

    override suspend fun selfRevocation(): ByteArray = call {
        signing(SigningAction.Revocation) { it.selfRevocation(native) }
    }

    override suspend fun emergencyCopy(event: ByteArray): ByteArray = call {
        it.emergencyCopy(event)
    }

    override suspend fun applyRevocation(event: ByteArray) = call { it.applyRevocation(event) }

    override suspend fun exportArchive(haptics: Boolean): PortableArchive = call {
        val archive = it.exportArchive(haptics)
        try {
            PortableArchive(archive.file(), archive)
        } catch (error: TrialException) {
            archive.close()
            throw error
        }
    }

    override suspend fun checkArchive(file: ByteArray): Unit =
        withContext(dispatcher) {
            trialCall { trialCheckArchive(file) }
        }

    override suspend fun restoreArchive(file: ByteArray, recoveryKey: String): RecoveredData =
        call {
            it.restoreArchive(file, recoveryKey, offerDeviceName(deviceNames())).historical()
        }

    override suspend fun recoveredData(): RecoveredData = call { it.recoveredData().historical() }

    override suspend fun clearRecoveredData() = call { it.clearRecoveredData() }

    override suspend fun deviceProof(primary: SavedContact): ByteArray = call {
        signing(SigningAction.DeviceProof) { it.deviceProof(primary.id(), native) }
    }

    override suspend fun admitDevice(secondary: SavedContact, proof: ByteArray): ByteArray = call {
        signing(SigningAction.Admission) { it.admitDevice(secondary.id(), proof, native) }
    }

    override suspend fun acceptDevice(event: ByteArray) = call { it.acceptDevice(event) }

    override suspend fun deviceLinks(): List<DeviceAssociation> = call {
        it.deviceLinks().map { link ->
            DeviceAssociation(
                link.primaryName,
                link.primaryId,
                link.secondaryName,
                link.secondaryId,
                link.event,
            )
        }
    }

    override suspend fun replacementPlan(): ReplacementPlan? = call {
        it.replacementPlan()?.let { plan ->
            ReplacementPlan(plan.sourceId, plan.sourceName, plan.replacementId, plan.remainingIds)
        }
    }

    override suspend fun checkLostDevice(event: ByteArray): Boolean = call {
        it.checkLostDevice(event)
    }

    override suspend fun currentRotation(contact: SavedContact): DeviceRotation = call {
        it.currentRotation(contact.id()).display()
    }

    override suspend fun startRotation(contact: SavedContact): DeviceRotation = call {
        signing(SigningAction.Rotation) { it.startRotation(contact.id(), native).display() }
    }

    override suspend fun advanceRotation(contact: SavedContact, packet: ByteArray): DeviceRotation =
        call {
            signing(SigningAction.Rotation) {
                it.advanceRotation(contact.id(), packet, native).display()
            }
        }

    override suspend fun introduceContact(
        secondary: SavedContact,
        contact: SavedContact,
    ): ContactIntroduction = call {
        signing(SigningAction.Introduction) {
            it.introduceContact(secondary.id(), contact.id(), native).display()
        }
    }

    override suspend fun previewIntroduction(
        primary: SavedContact,
        packet: ByteArray,
    ): ContactIntroduction = call {
        it.previewIntroduction(primary.id(), packet).display()
    }

    override suspend fun advanceIntroduction(
        primary: SavedContact,
        packet: ByteArray,
    ): ContactIntroduction = call {
        signing(SigningAction.Introduction) {
            it.advanceIntroduction(primary.id(), packet, native).display()
        }
    }

    override suspend fun currentIntroduction(): ContactIntroduction? = call {
        it.currentIntroduction()?.display()
    }

    override suspend fun cancelIntroduction() = call { it.cancelIntroduction() }

    override suspend fun circleMembers(): List<CircleMember> = call {
        it.circleMembers().map { member -> member.display() }
    }

    override suspend fun setCircleMember(id: ByteArray, enabled: Boolean) = call {
        it.setCircleMember(id, enabled)
    }

    override suspend fun trustUpdate(peer: ByteArray, subject: ByteArray): ByteArray = call {
        signing(SigningAction.TrustUpdate) { it.trustUpdate(peer, subject, native) }
    }

    override suspend fun inspectTrustUpdate(peer: ByteArray, packet: ByteArray): CircleReport =
        call {
            val report = it.inspectTrustUpdate(peer, packet)
            CircleReport(report.subject.display(), report.issuedMillis.toLong(), report.revocation)
        }

    override suspend fun applyTrustUpdate(peer: ByteArray, subject: ByteArray, packet: ByteArray) =
        call {
            it.applyTrustUpdate(peer, subject, packet)
        }

    override suspend fun remote(
        command: RemoteCommand,
        bytes: ByteArray,
        text: String,
        witness: SavedContact?,
    ): RemoteProgress = call { exchange ->
        val name =
            if (command == RemoteCommand.CREATE || command == RemoteCommand.OPEN)
                offerDeviceName(deviceNames())
            else text
        val run = {
            RemoteProgress(
                exchange.remotePair(
                    command.trial(),
                    bytes,
                    name,
                    witness?.id() ?: byteArrayOf(),
                    native,
                ),
            )
        }
        when (command) {
            RemoteCommand.SIGN -> signing(SigningAction.RemoteProof, run)
            RemoteCommand.ENDORSE -> signing(SigningAction.Witness, run)
            else -> run()
        }
    }

    private fun <T> signing(action: SigningAction, block: () -> T): T {
        activeAction.set(action)
        return try {
            block()
        } finally {
            activeAction.set(null)
        }
    }

    override suspend fun review(capsule: ByteArray): PreparedRequest = call {
        it.review(capsule).toModel()
    }

    override suspend fun accept(reply: ByteArray): ResponseResult = call {
        it.accept(reply).toModel()
    }

    override suspend fun offer(): ByteArray = call { it.offer(offerDeviceName(deviceNames())) }

    override suspend fun compare(peer: ByteArray): PairingCode = call { it.compare(peer).toModel() }

    override suspend fun introduce(): ByteArray = call { it.introduce() }

    override suspend fun inspect(introduction: ByteArray): PairingCode = call {
        it.inspect(introduction).toModel()
    }

    override suspend fun pair() = call { it.pair() }

    override fun qrParts(kind: QrKind, bytes: ByteArray): QrParts = trialCall {
        TrialQrParts(TrialQrEncoder(kind.toTrial(), bytes))
    }

    override fun qrReader(kind: QrKind): QrReader = trialCall {
        TrialQrReader(TrialQrDecoder(kind.toTrial()))
    }

    @Suppress("SwallowedException")
    override suspend fun decide(
        operationId: OperationId,
        decision: Decision,
        onStep: (AuthorizationStep) -> Unit,
    ): SignedAnswer {
        val ticket = current.ticket()
        return mutex.withLock {
            withContext(dispatcher) {
                signerFailure.set(null)
                activeAction.set(
                    when (decision) {
                        Decision.Approve -> SigningAction.Approve
                        Decision.Decline -> SigningAction.Decline
                    },
                )
                stepListener.set(onStep)
                try {
                    val bytes =
                        guard(ticket, null) { it.decide(operationId.bytes, decision.toTrial()) }
                    SignedAnswer(bytes, decision)
                } catch (error: TrialException) {
                    throw DecisionException(error.toDecisionFailure(signerFailure.get()))
                } finally {
                    stepListener.set(null)
                    activeAction.set(null)
                }
            }
        }
    }

    override fun lock() {
        current.lock()
        store.lock()
    }

    private suspend fun <T> call(intent: TrialIntent? = null, block: (TrialExchange) -> T): T {
        val ticket = current.ticket()
        return mutex.withLock {
            withContext(dispatcher) {
                trialCall { guard(ticket, intent, block) }
            }
        }
    }

    private fun <T> guard(
        ticket: AtomicReference<TrialExchange?>,
        intent: TrialIntent?,
        block: (TrialExchange) -> T,
    ): T {
        val exchange = current.exchange(ticket) { exchangeFactory(native) }
        return try {
            block(exchange).also { current.requireCurrent(ticket) }
        } catch (error: TrialException) {
            val keep = intent != null && keepsExchange(intent, error)
            if (!keep && ticket.compareAndSet(exchange, null)) exchange.close()
            throw error
        } catch (error: IllegalStateException) {
            current.requireCurrent(ticket)
            throw error
        }
    }

    private inner class SignerNative : TrialNative, TrialManagement {
        override fun signManagementClassic(message: ByteArray, step: TrialStep): ByteArray =
            sign(ApprovalKeyKind.Classic, message, step, management = true)

        override fun signManagementQuantum(message: ByteArray, step: TrialStep): ByteArray =
            sign(ApprovalKeyKind.Quantum, message, step, management = true)

        override fun keys(): TrialPublicKeys = fromSigner { signer.value.approvalKeys().toTrial() }

        override fun managementKeys(): TrialPublicKeys = fromSigner {
            signer.value.managementKeys().toTrial()
        }

        override fun signClassic(message: ByteArray, step: TrialStep): ByteArray =
            sign(ApprovalKeyKind.Classic, message, step)

        override fun signQuantum(message: ByteArray, step: TrialStep): ByteArray =
            sign(ApprovalKeyKind.Quantum, message, step)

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
        ): ByteArray = fromSigner {
            val action = activeAction.get() ?: throw DecisionException(DecisionFailure.Unavailable)
            val purpose = action.forKey(management)
            val prompt = AuthorizationStep(step.position.toInt(), step.total.toInt())
            stepListener.get()?.invoke(prompt)
            signer.value.sign(kind, message, purpose, prompt)
        }

        @Suppress("TooGenericExceptionCaught", "SwallowedException")
        private fun <T> fromSigner(block: () -> T): T =
            try {
                block()
            } catch (error: DecisionException) {
                signerFailure.set(error.failure)
                throw if (error.failure == DecisionFailure.Cancelled) {
                    TrialException.Cancelled()
                } else {
                    TrialException.Unavailable()
                }
            } catch (error: TrialException) {
                throw error
            } catch (_: Exception) {
                signerFailure.compareAndSet(null, DecisionFailure.Unavailable)
                throw TrialException.Unavailable()
            }
    }
}

/**
 * True when the Rust core keeps the exchange open after [error] of a `request` call of [intent]
 * (`exchange.rs`). The core runs each other operation through `run`, and `run` closes the exchange
 * on each error. Only `Unavailable` for an intent that the trial path does not run returns before
 * `run`. A `Stale` error of `request` comes from inside `run`, so it closes the exchange.
 */
internal fun keepsExchange(intent: TrialIntent, error: TrialException): Boolean =
    intent == TrialIntent.CLAIM_CONFIRMATION && error is TrialException.Unavailable
