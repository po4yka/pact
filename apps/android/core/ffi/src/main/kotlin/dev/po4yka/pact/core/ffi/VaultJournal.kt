// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.JournalAccess
import dev.po4yka.pact.core.ffi.generated.JournalContact
import dev.po4yka.pact.core.ffi.generated.JournalPhase
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/** Local display state. A label never selects a peer. */
public class VaultContact
internal constructor(
    public val label: String,
    public val access: Access,
    public val operations: ImmutableList<VaultRecord>,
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
) {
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
        when (access) {
            JournalAccess.ACTIVE -> VaultContact.Access.Active
            JournalAccess.SUSPENDED -> VaultContact.Access.Suspended
            JournalAccess.REVOKED -> VaultContact.Access.Revoked
        },
        operations
            .map { VaultRecord(it.incoming, it.deadline, it.phase.toPhase()) }
            .toImmutableList(),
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
