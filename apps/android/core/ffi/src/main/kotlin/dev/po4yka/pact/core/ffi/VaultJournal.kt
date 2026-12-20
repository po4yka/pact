// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.JournalAccess
import dev.po4yka.pact.core.ffi.generated.JournalContact
import dev.po4yka.pact.core.ffi.generated.JournalNextAction
import dev.po4yka.pact.core.ffi.generated.JournalPhase
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/** Local display state. A label never selects a peer. */
public class VaultContact
internal constructor(
    public val label: String,
    public val access: Access,
    public val operations: ImmutableList<VaultRecord>,
    public val trustHistory: ImmutableList<Access>,
) {
    public enum class Access {
        Active,
        Suspended,
        Revoked,
    }
}

/** A saved phase cannot authorize a transfer. */
public class VaultRecord
internal constructor(
    public val incoming: Boolean,
    public val deadline: ULong,
    public val phase: Phase,
    public val nextAction: NextAction,
    public val bodiesRemoved: Boolean,
) {
    public enum class NextAction {
        Review,
        WaitForReply,
        RetryDelivery,
        Inspect,
        None,
        ReopenVault,
        ResolveTrust,
    }

    public enum class Phase {
        AwaitingReview,
        AwaitingReply,
        Approved,
        Declined,
        Cancelled,
        Expired,
        Invalidated,
    }
}

internal fun JournalContact.toVaultContact(): VaultContact =
    VaultContact(
        label,
        access.toAccess(),
        operations
            .map {
                VaultRecord(
                    it.incoming,
                    it.deadline,
                    it.phase.toPhase(),
                    it.nextAction.toAction(),
                    it.bodiesRemoved,
                )
            }
            .toImmutableList(),
        trustHistory.map { it.toAccess() }.toImmutableList(),
    )

private fun JournalPhase.toPhase(): VaultRecord.Phase =
    when (this) {
        JournalPhase.AWAITING_REVIEW -> VaultRecord.Phase.AwaitingReview
        JournalPhase.AWAITING_REPLY -> VaultRecord.Phase.AwaitingReply
        JournalPhase.APPROVED -> VaultRecord.Phase.Approved
        JournalPhase.DECLINED -> VaultRecord.Phase.Declined
        JournalPhase.CANCELLED -> VaultRecord.Phase.Cancelled
        JournalPhase.EXPIRED -> VaultRecord.Phase.Expired
        JournalPhase.INVALIDATED -> VaultRecord.Phase.Invalidated
    }

private fun JournalAccess.toAccess(): VaultContact.Access =
    when (this) {
        JournalAccess.ACTIVE -> VaultContact.Access.Active
        JournalAccess.SUSPENDED -> VaultContact.Access.Suspended
        JournalAccess.REVOKED -> VaultContact.Access.Revoked
    }

internal fun JournalNextAction.toAction(): VaultRecord.NextAction =
    when (this) {
        JournalNextAction.REVIEW -> VaultRecord.NextAction.Review
        JournalNextAction.WAIT_FOR_REPLY -> VaultRecord.NextAction.WaitForReply
        JournalNextAction.RETRY_DELIVERY -> VaultRecord.NextAction.RetryDelivery
        JournalNextAction.INSPECT -> VaultRecord.NextAction.Inspect
        JournalNextAction.NONE -> VaultRecord.NextAction.None
        JournalNextAction.REOPEN_VAULT -> VaultRecord.NextAction.ReopenVault
        JournalNextAction.RESOLVE_TRUST -> VaultRecord.NextAction.ResolveTrust
    }
