// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialKeyNote
import dev.po4yka.pact.core.ffi.generated.trial.TrialPairing
import dev.po4yka.pact.core.ffi.generated.trial.TrialPairingChoice
import dev.po4yka.pact.core.ffi.generated.trial.TrialPairingStage
import kotlinx.collections.immutable.toImmutableList

internal fun PairingChoice.toTrial(): TrialPairingChoice =
    when (this) {
        PairingChoice.NewContact -> TrialPairingChoice.NewContact
        is PairingChoice.ReplaceContact -> TrialPairingChoice.ReplaceContact(contact.id())
        is PairingChoice.ChangeRelationship -> TrialPairingChoice.ChangeRelationship(contact.id())
    }

/** Copies the saved step of the core. The copy changes no value and takes no decision. */
internal fun TrialPairing.toModel(): PairingProgress =
    PairingProgress(
        initiator = initiator,
        stage = stage.toModel(),
        packet = packet,
        peerName = peerName,
        peerVerified = peerVerified,
        replacedName = replacedName,
        blocksReplaced = blocksReplaced,
        permissions =
            permissions.map { PairingPermission(it.kind.toModel(), it.deferred) }.toImmutableList(),
        prompts = prompts.toInt(),
        contact = contact?.toModel(),
        keyNote = biometricNote?.toModel(),
    )

private fun TrialKeyNote.toModel(): PairingKeyNote =
    when (this) {
        TrialKeyNote.REPORTED -> PairingKeyNote.Reported
        TrialKeyNote.NEW -> PairingKeyNote.New
        TrialKeyNote.REMOVED -> PairingKeyNote.Removed
    }

private fun TrialPairingStage.toModel(): PairingStage =
    when (this) {
        TrialPairingStage.OFFER -> PairingStage.Offer
        TrialPairingStage.REVIEW -> PairingStage.Review
        TrialPairingStage.CONFIRMATION -> PairingStage.Confirmation
        TrialPairingStage.FINISH -> PairingStage.Finish
        TrialPairingStage.COMPLETE -> PairingStage.Complete
    }
