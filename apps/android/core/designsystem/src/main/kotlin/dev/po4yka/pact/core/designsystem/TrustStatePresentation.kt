// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource

/**
 * The presentation of each trust state of docs/ARCHITECTURE.md §5.5: the status role, the symbol,
 * and the label of the table in docs/DESIGN.md §3.2.
 *
 * The Rust core decides the trust state of a contact. This type only gives the presentation of a
 * state that Rust reports: it takes no trust decision (INVARIANTS.md, invariant 1). No Rust model
 * of the trust states exists yet, so the caller selects the entry. The labels are string resources
 * (docs/DESIGN.md §6.1).
 */
public enum class TrustStatePresentation(
    /** The color role. Only [Verified] uses [StatusRole.Verified]. */
    public val role: StatusRole,
    /** The Material Symbol. */
    public val symbol: StatusSymbol,
    /** The string resource of the label. */
    @param:StringRes @get:StringRes public val label: Int,
) {
    /** `Verified`: the selected pairing procedure is complete. */
    Verified(StatusRole.Verified, StatusSymbol.Verified, R.string.trust_state_verified),

    /** `Unverified`: the binding of the contact to a person is not verified. */
    Unverified(StatusRole.Neutral, StatusSymbol.Help, R.string.trust_state_unverified),

    /** `ChangePending`: new keys or permissions are proposed. */
    ChangePending(StatusRole.Attention, StatusSymbol.Sync, R.string.trust_state_change_pending),

    /** `Stale`: it is not confirmed that the available state is current. */
    Stale(StatusRole.Attention, StatusSymbol.History, R.string.trust_state_stale),

    /** `Suspended`: the local policy temporarily prohibits use. */
    Suspended(StatusRole.Neutral, StatusSymbol.PauseCircle, R.string.trust_state_suspended),

    /** `Revoked`: a valid revocation event is known. */
    Revoked(StatusRole.Rejected, StatusSymbol.Block, R.string.trust_state_revoked),

    /** `RecoveryPending`: new keys are in verification after loss of access. */
    RecoveryPending(
        StatusRole.Attention,
        StatusSymbol.Sync,
        R.string.trust_state_recovery_pending,
    ),
}

/** The content of the status view of this state, with the label in the current language. */
@Composable
@ReadOnlyComposable
public fun TrustStatePresentation.content(): StatusContent =
    StatusContent(role = role, symbol = symbol, label = stringResource(label))
