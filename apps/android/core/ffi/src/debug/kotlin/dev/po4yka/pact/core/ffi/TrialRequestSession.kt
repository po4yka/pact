// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import dev.po4yka.pact.core.ffi.generated.trial.TrialExchange
import dev.po4yka.pact.core.ffi.generated.trial.TrialIntent
import dev.po4yka.pact.core.ffi.generated.trial.TrialNative
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrDecoder
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrEncoder
import dev.po4yka.pact.core.ffi.generated.trial.TrialRevocationTarget
import dev.po4yka.pact.core.ffi.generated.trial.trialActionPreview
import dev.po4yka.pact.core.ffi.generated.trial.trialCheckArchive
import dev.po4yka.pact.core.ffi.generated.trial.trialDeviceName
import dev.po4yka.pact.core.ffi.generated.trial.trialPaymentPreview
import dev.po4yka.pact.core.ffi.generated.trial.trialTermsPreview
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
            error.toRequestFailure() to error.opensAt()
        }
    throw RequestException(failure.first, failure.second)
}

/** The number of system prompts of a decision: one for each Keystore key. */
private const val AUTHORIZATION_PROMPTS: UByte = 2u

/**
 * Makes the request session of the trial path (ADR-038). The session loads the native library at
 * its first call, not here. [signer] makes the native signer. The session calls it once, at its
 * first use, so a build without a session never makes a signer. [deviceNames] gives the names of
 * this device in the order of preference. The first one is the proposal that the user can change
 * before the first card of this device exists.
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
    deviceNames: () -> List<String>,
    private val store: RequestStore,
    exchangeFactory: (TrialNative) -> TrialExchange,
) :
    PersistentRequests,
    DeviceEnrollment,
    ArchiveOperations,
    RemotePairing,
    EmergencyExport,
    RecoveryJournal {
    @Volatile override var deviceName: String = deviceNames().firstOrNull().orEmpty()

    override fun normalizedDeviceName(name: String): String? = trialDeviceName(name)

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
    private val native = SignerNative(signer, signerFailure, activeAction, stepListener)

    /** The open request for a payment opinion. Its answer has its own prompt text. */
    @Volatile private var opinionOperation: OperationId? = null

    private fun PreparedRequest.noteOpinion(): PreparedRequest = also {
        opinionOperation = operationId.takeIf { _ -> terms is RequestTerms.PaymentOpinion }
    }

    private val createExchange = { exchangeFactory(native) }

    override suspend fun contact(): String? = call { it.contact()?.deviceId }

    override suspend fun request(): ByteArray =
        call(TrialIntent.CONTACT_CHECK) {
            signing(SigningAction.Request) { it.request(TrialIntent.CONTACT_CHECK) }
        }

    override suspend fun hasIdentity(): Boolean = call { it.hasIdentity() }

    override suspend fun remoteStage(): String = call { it.remoteStage() }

    override suspend fun contacts(): ImmutableList<SavedContact> = call { it.savedContacts() }

    override suspend fun select(contact: SavedContact): ResumedContact? = call {
        it.resumeContact(contact)?.also { resumed -> resumed.review?.noteOpinion() }
    }

    override suspend fun sender(capsule: ByteArray): SavedContact? = call { it.sender(capsule) }

    override suspend fun recoveryTasks(
        contacts: ImmutableList<SavedContact>,
    ): ImmutableList<RecoveryTask> = call { exchange ->
        exchange.recoveryTasks().map { it.resolve(contacts) }.toImmutableList()
    }

    override suspend fun setAlias(contact: SavedContact, alias: String?) = call {
        it.setContactAlias(contact.id(), alias)
    }

    override suspend fun beginPairing() = call { it.beginPairing() }

    override suspend fun revoke(contact: SavedContact) = call { it.revoke(contact.id()) }

    override suspend fun savedDevices(): ImmutableList<SavedDevice> = call { exchange ->
        exchange.savedDevices().map { it.toModel() }.toImmutableList()
    }

    override suspend fun remove(device: SavedDevice) = call { it.removeDevice(device.id()) }

    override suspend fun cancelPending() = call { it.cancelPending() }

    override suspend fun history(): ImmutableList<RequestRecord> = call {
        it.history().map { item -> item.toModel() }.toImmutableList()
    }

    override suspend fun clearHistory() = call { it.clearHistory() }

    override suspend fun diagnosePayment(payment: PaymentInput): PaymentField? =
        invalidPaymentField(dispatcher, payment)

    override suspend fun preview(payment: PaymentInput): RequestTerms.ClaimConfirmation =
        withContext(dispatcher) {
            trialCall { trialPaymentPreview(payment.toTrial()).toModel() }
        }

    override suspend fun preview(action: Consent.Family): Consent.Family =
        withContext(dispatcher) {
            trialCall { trialActionPreview(action.action()).toModel() }
        }

    override suspend fun preview(draft: RequestDraft): RequestTerms =
        withContext(dispatcher) { trialCall { trialTermsPreview(draft.toTrial()).toModel() } }

    override suspend fun requestTerms(draft: RequestDraft, deferred: Boolean): ByteArray = call {
        signing(SigningAction.Request) { it.requestTerms(draft.toTrial(), deferred) }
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

    override suspend fun previewRevocation(event: ByteArray): RevocationPreview = call {
        val signed = event.copyOf()
        val target = it.previewRevocation(signed)
        RevocationPreview(
            signed,
            SavedContact(target.relationshipId, target.deviceName, target.deviceId),
        )
    }

    override suspend fun applyRevocation(preview: RevocationPreview) = call {
        val target = TrialRevocationTarget(preview.id(), preview.name, preview.deviceId)
        it.applyRevocation(preview.event(), target)
    }

    override suspend fun exportArchive(haptics: Boolean): PortableArchive =
        ArchiveExport().use { export ->
            val file = call { export.read(it.exportArchive(haptics)) }
            export.deliver(file)
        }

    override suspend fun checkArchive(file: ByteArray): Unit =
        withContext(dispatcher) {
            trialCall { trialCheckArchive(file) }
        }

    override suspend fun restoreArchive(file: ByteArray, recoveryKey: String): RecoveredData =
        call {
            it.restoreArchive(file, recoveryKey, offerDeviceName(listOf(deviceName))).historical()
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

    override suspend fun trustHistory(): List<TrustHistory> = call {
        it.trustHistory().map { link -> link.display() }
    }

    override suspend fun inspectTrust(packet: ByteArray): TrustHistory = call {
        it.inspectTrust(packet).display()
    }

    override suspend fun applyTrust(packet: ByteArray): TrustHistory = call {
        it.applyTrust(packet).display()
    }

    override suspend fun deviceLinks(): List<DeviceAssociation> = call {
        it.deviceLinks().map { link -> link.display() }
    }

    override suspend fun inspectDevice(event: ByteArray): DeviceAssociation = call {
        it.inspectDevice(event).display()
    }

    override suspend fun changeTrust(link: TrustHistory, permission: TrustPermission): ByteArray =
        call {
            signing(SigningAction.TrustPolicy) {
                it.changeTrust(link.primaryId, link.secondaryId, permission.wire, native)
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

    override suspend fun deviceRotation(): DeviceGeneration = call {
        val keys = it.deviceRotation()
        DeviceGeneration(keys.generation, keys.pending, keys.overlap)
    }

    override suspend fun startDeviceRotation(emergency: Boolean): DeviceGeneration = call {
        val keys = it.startDeviceRotation(emergency)
        DeviceGeneration(keys.generation, keys.pending, keys.overlap)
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
                offerDeviceName(listOf(deviceName))
            else text
        val run = { exchange.remoteProgress(command, bytes, name, witness, native) }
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
        it.review(capsule).toModel().noteOpinion()
    }

    override suspend fun accept(reply: ByteArray): ResponseResult = call {
        it.accept(reply).toModel()
    }

    override suspend fun currentPairing(): PairingProgress? = call {
        it.currentPairing()?.toModel()
    }

    override suspend fun startPairing(choice: PairingChoice): PairingProgress = call {
        it.startPairing(offerDeviceName(listOf(deviceName)), choice.toTrial()).toModel()
    }

    override suspend fun joinPairing(choice: PairingChoice, packet: ByteArray): PairingProgress =
        call {
            it.joinPairing(offerDeviceName(listOf(deviceName)), choice.toTrial(), packet).toModel()
        }

    override suspend fun receivePairing(packet: ByteArray): PairingProgress = call {
        it.receivePairing(packet).toModel()
    }

    override suspend fun confirmPairing(): PairingProgress = call {
        signing(SigningAction.Pairing) { it.confirmPairing(native).toModel() }
    }

    override suspend fun closePairing() = call { it.closePairing() }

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
                val opinion = operationId == opinionOperation
                activeAction.set(
                    when (decision) {
                        Decision.Approve ->
                            if (opinion) SigningAction.NoObjection else SigningAction.Approve
                        Decision.Decline ->
                            if (opinion) SigningAction.AdvisedAgainst else SigningAction.Decline
                    },
                )
                stepListener.set(onStep)
                try {
                    val bytes =
                        current.guard(ticket, null, createExchange) {
                            it.decide(operationId.bytes, decision.toTrial())
                        }
                    SignedAnswer(bytes, decision)
                } catch (error: TrialException) {
                    throw DecisionException(
                        error.toDecisionFailure(signerFailure.get()),
                        error.opensAt(),
                    )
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
                trialCall { current.guard(ticket, intent, createExchange, block) }
            }
        }
    }
}

private fun <T> ExchangeWindow<TrialExchange>.guard(
    ticket: AtomicReference<TrialExchange?>,
    intent: TrialIntent?,
    create: () -> TrialExchange,
    block: (TrialExchange) -> T,
): T {
    val exchange = exchange(ticket, create)
    return try {
        block(exchange).also { requireCurrent(ticket) }
    } catch (error: TrialException) {
        val keep = intent != null && keepsExchange(intent, error)
        if (!keep && ticket.compareAndSet(exchange, null)) exchange.close()
        throw error
    } catch (error: IllegalStateException) {
        requireCurrent(ticket)
        throw error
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
