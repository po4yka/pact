// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable

/** The color role of a status (docs/DESIGN.md §2.1). Each role has a fixed [StatusColor]. */
public enum class StatusRole {
    /** A fact that Pact verified. */
    Verified,

    /**
     * A state that is not a verified fact and is not a warning, for example a contact that is not
     * verified or that the user paused.
     */
    Neutral,

    /** A fact that needs the attention of the user, for example data that is not current. */
    Attention,

    /** A check that failed, or an object that Pact rejected. */
    Rejected,
}

/** The colors of [role] in this scheme. */
public fun StatusColors.colorOf(role: StatusRole): StatusColor =
    when (role) {
        StatusRole.Verified -> verified
        StatusRole.Neutral -> neutral
        StatusRole.Attention -> attention
        StatusRole.Rejected -> rejected
    }

/**
 * The Material Symbols that a status view can show (docs/DESIGN.md §2.3).
 *
 * Each symbol is a vector drawable of Material Symbols Outlined, but [Equal] is a drawing of Pact.
 * The names are the names of Material Symbols. A symbol is never the only signal: a status view
 * also shows its label.
 */
public enum class StatusSymbol(@param:DrawableRes internal val drawable: Int) {
    Verified(R.drawable.symbol_verified),
    Help(R.drawable.symbol_help),
    Sync(R.drawable.symbol_sync),
    History(R.drawable.symbol_history),
    PauseCircle(R.drawable.symbol_pause_circle),
    Block(R.drawable.symbol_block),
    HowToReg(R.drawable.symbol_how_to_reg),
    Smartphone(R.drawable.symbol_smartphone),
    Description(R.drawable.symbol_description),
    Schedule(R.drawable.symbol_schedule),
    Warning(R.drawable.symbol_warning),
    Equal(R.drawable.pact_equal),
}

/**
 * The content of one status view: a role, a symbol, a short label, and an optional detail line
 * (docs/DESIGN.md §3.1).
 *
 * This is a design-level value. It does not map a trust state or an operation state of the Rust
 * core: the caller selects the role, the symbol, and the text. A fact that Pact did not verify does
 * not use [StatusRole.Verified] (docs/DESIGN.md §4).
 */
@Immutable
public data class StatusContent(
    /** The color role of the status. */
    public val role: StatusRole,
    /** The symbol next to the label. */
    public val symbol: StatusSymbol,
    /** The short label, for example "Verified in person". */
    public val label: String,
    /** An optional line that gives more detail about the status. */
    public val detail: String? = null,
)
