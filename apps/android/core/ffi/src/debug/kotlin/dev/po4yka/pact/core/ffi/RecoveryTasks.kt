// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialRecoveryKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialRecoveryTask
import kotlinx.collections.immutable.ImmutableList

public enum class RecoveryAction {
    Review,
    AwaitReply,
    ResendRequest,
    ResendReply,
    RemotePairing,
    Rotation,
    Introduction,
}

/** A hint for navigation only. Resume the relationship to check the operation again. */
public class RecoveryTask
internal constructor(public val action: RecoveryAction, public val contact: SavedContact?)

public interface RecoveryJournal {
    public suspend fun recoveryTasks(
        contacts: ImmutableList<SavedContact>,
    ): ImmutableList<RecoveryTask>
}

internal fun TrialRecoveryTask.resolve(contacts: List<SavedContact>): RecoveryTask {
    val action =
        when (kind) {
            TrialRecoveryKind.REVIEW -> RecoveryAction.Review
            TrialRecoveryKind.AWAIT_REPLY -> RecoveryAction.AwaitReply
            TrialRecoveryKind.RESEND_REQUEST -> RecoveryAction.ResendRequest
            TrialRecoveryKind.RESEND_REPLY -> RecoveryAction.ResendReply
            TrialRecoveryKind.REMOTE_PAIRING -> RecoveryAction.RemotePairing
            TrialRecoveryKind.ROTATION -> RecoveryAction.Rotation
            TrialRecoveryKind.INTRODUCTION -> RecoveryAction.Introduction
        }
    val global = action == RecoveryAction.Introduction || action == RecoveryAction.RemotePairing
    if (global != relationshipId.isEmpty()) throw RequestException(RequestFailure.Rejected)
    if (global) return RecoveryTask(action, null)
    val peer =
        contacts.singleOrNull { it.id().contentEquals(relationshipId) }
            ?: throw RequestException(RequestFailure.Rejected)
    return RecoveryTask(action, peer)
}
