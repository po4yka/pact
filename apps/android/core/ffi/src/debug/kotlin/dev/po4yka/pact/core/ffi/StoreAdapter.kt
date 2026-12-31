// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialContact
import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import dev.po4yka.pact.core.ffi.generated.trial.TrialHistory
import dev.po4yka.pact.core.ffi.generated.trial.TrialPayment
import dev.po4yka.pact.core.ffi.generated.trial.TrialPeerKey
import dev.po4yka.pact.core.ffi.generated.trial.TrialRecoveryKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialRecoveryTask
import dev.po4yka.pact.core.ffi.generated.trial.TrialRequestAccess
import dev.po4yka.pact.core.ffi.generated.trial.TrialStatus
import dev.po4yka.pact.core.ffi.generated.trial.TrialStore
import java.time.Instant

internal class StoreAdapter(private val store: RequestStore) : TrialStore {
    override fun load(): ByteArray = guarded { store.load() }

    override fun bootId(): String = guarded { store.bootId() }

    override fun commit(expected: ByteArray, next: ByteArray) {
        try {
            guarded(writing = true) { store.commit(expected, next) }
        } finally {
            next.fill(0)
            expected.fill(0)
        }
    }

    private fun <T> guarded(writing: Boolean = false, block: () -> T): T =
        try {
            block()
        } catch (_: Exception) {
            if (writing) throw TrialException.OutcomeUnknown()
            throw TrialException.Unavailable()
        }
}

internal fun TrialContact.toModel(
    introduced: Boolean? = null,
    access: ContactAccess = ContactAccess.Ordinary,
    tasks: List<TrialRecoveryTask> = emptyList(),
    requests: TrialRequestAccess? = null,
): SavedContact =
    SavedContact(
        relationshipId,
        deviceName,
        deviceId,
        remote?.method,
        remote?.let { Instant.ofEpochMilli(it.verifiedMillis.toLong()) },
        introduced,
        access,
        localAlias,
        rotationPending =
            tasks.any {
                it.kind == TrialRecoveryKind.ROTATION &&
                    it.relationshipId.contentEquals(relationshipId)
            },
        requestKinds = requests?.kinds?.map { it.toModel() }?.toSet().orEmpty(),
        opensAt = requests?.opensMillis?.let { Instant.ofEpochMilli(it.toLong()) },
        biometricKey =
            when (biometricKey) {
                TrialPeerKey.NONE -> ContactBiometricKey.None
                TrialPeerKey.REPORTED -> ContactBiometricKey.Reported
                TrialPeerKey.NOT_EXPECTED -> ContactBiometricKey.NotExpected
            },
    )

internal fun TrialHistory.toModel(): RequestRecord =
    RequestRecord(
        deviceName,
        incoming,
        Instant.ofEpochMilli(createdMillis.toLong()),
        when (status) {
            TrialStatus.PENDING -> RecordStatus.Pending
            TrialStatus.REVIEWING -> RecordStatus.Reviewing
            TrialStatus.APPROVED -> RecordStatus.Approved
            TrialStatus.DECLINED -> RecordStatus.Declined
            TrialStatus.CANCELLED -> RecordStatus.Cancelled
            TrialStatus.EXPIRED -> RecordStatus.Expired
            TrialStatus.REVOKED -> RecordStatus.Revoked
            TrialStatus.INVALID -> RecordStatus.Invalid
        },
        RecordedIntent(kind.toModel(), extra?.toModel() ?: payment?.toModel()),
        deviceId,
        remote?.method,
        historyRef?.let(::HistoryRef),
    )

internal fun PaymentInput.toTrial(): TrialPayment =
    TrialPayment(amount, currency, beneficiary, account, purpose)

internal fun TrialPayment.toModel(): RequestTerms.ClaimConfirmation =
    RequestTerms.ClaimConfirmation(amount, currency, beneficiary, account, purpose)
