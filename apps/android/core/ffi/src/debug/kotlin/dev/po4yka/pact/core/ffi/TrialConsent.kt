// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialAction
import dev.po4yka.pact.core.ffi.generated.trial.TrialActionKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialContactDetail
import dev.po4yka.pact.core.ffi.generated.trial.TrialDeviceTarget
import dev.po4yka.pact.core.ffi.generated.trial.TrialIntentKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialPaymentOpinion
import dev.po4yka.pact.core.ffi.generated.trial.TrialReviewTerms

internal fun TrialIntentKind.toModel(): RequestKind =
    when (this) {
        TrialIntentKind.CONTACT_CHECK -> RequestKind.ContactCheck
        TrialIntentKind.CLAIM_CONFIRMATION -> RequestKind.ClaimConfirmation
        TrialIntentKind.ACTION_APPROVAL -> RequestKind.ActionApproval
        TrialIntentKind.DEVICE_ADMISSION -> RequestKind.DeviceAdmission
        TrialIntentKind.DEVICE_REVOCATION -> RequestKind.DeviceRevocation
        TrialIntentKind.DETAILS_CONFIRMATION -> RequestKind.DetailsConfirmation
        TrialIntentKind.PAYMENT_OPINION -> RequestKind.PaymentOpinion
    }

internal fun TrialReviewTerms.toModel(): RequestTerms =
    when (this) {
        TrialReviewTerms.ContactCheck -> RequestTerms.ContactCheck
        is TrialReviewTerms.ClaimConfirmation -> payment.toModel()
        is TrialReviewTerms.ActionApproval -> action.toModel()
        is TrialReviewTerms.DeviceAdmission -> device.toModel(DeviceChange.Admission)
        is TrialReviewTerms.DeviceRevocation -> device.toModel(DeviceChange.Revocation)
        is TrialReviewTerms.DetailsConfirmation ->
            RequestTerms.DetailsConfirmation(
                when (val shown = detail) {
                    is TrialContactDetail.PhoneNumber -> ContactDetail.PhoneNumber(shown.number)
                    is TrialContactDetail.BankAccount -> ContactDetail.BankAccount(shown.account)
                },
            )
        is TrialReviewTerms.PaymentOpinion ->
            RequestTerms.PaymentOpinion(opinion.payment.toModel(), opinion.claimedRequester)
    }

internal fun TrialDeviceTarget.toModel(change: DeviceChange) =
    Consent.Device(change, deviceId, bundleHash)

internal fun TrialAction.toModel() =
    Consent.Family(
        when (kind) {
            TrialActionKind.COLLECT_CHILD -> FamilyTask.CollectChild
            TrialActionKind.HAND_OVER_KEYS -> FamilyTask.HandOverKeys
        },
        subject,
        place,
        atUtc,
    )

internal fun Consent.Family.action() =
    TrialAction(
        when (task) {
            FamilyTask.CollectChild -> TrialActionKind.COLLECT_CHILD
            FamilyTask.HandOverKeys -> TrialActionKind.HAND_OVER_KEYS
        },
        subject,
        place,
        atUtc,
    )

internal fun RequestDraft.toTrial(): TrialReviewTerms =
    when (this) {
        is RequestDraft.Details ->
            TrialReviewTerms.DetailsConfirmation(
                when (detail) {
                    is ContactDetail.PhoneNumber -> TrialContactDetail.PhoneNumber(detail.value)
                    is ContactDetail.BankAccount -> TrialContactDetail.BankAccount(detail.value)
                },
            )
        is RequestDraft.Opinion ->
            TrialReviewTerms.PaymentOpinion(
                TrialPaymentOpinion(payment.toTrial(), claimedRequester),
            )
    }

internal fun Consent.toTrial(): TrialReviewTerms =
    when (this) {
        is Consent.Family -> TrialReviewTerms.ActionApproval(action())
        is Consent.Device -> {
            val target = TrialDeviceTarget(deviceId, bundleHash)
            when (change) {
                DeviceChange.Admission -> TrialReviewTerms.DeviceAdmission(target)
                DeviceChange.Revocation -> TrialReviewTerms.DeviceRevocation(target)
            }
        }
    }
