// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrustStatePresentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** The rows of the table in docs/DESIGN.md §3.2. */
    @Test
    fun eachStateHasTheRowOfTheTable() {
        val table =
            listOf(
                Row(
                    TrustStatePresentation.Verified,
                    StatusRole.Verified,
                    StatusSymbol.Verified,
                    "Verified in person",
                ),
                Row(
                    TrustStatePresentation.Unverified,
                    StatusRole.Neutral,
                    StatusSymbol.Help,
                    "Not verified",
                ),
                Row(
                    TrustStatePresentation.ChangePending,
                    StatusRole.Attention,
                    StatusSymbol.Sync,
                    "Change proposed",
                ),
                Row(
                    TrustStatePresentation.Stale,
                    StatusRole.Attention,
                    StatusSymbol.History,
                    "Key data may be out of date",
                ),
                Row(
                    TrustStatePresentation.Suspended,
                    StatusRole.Neutral,
                    StatusSymbol.PauseCircle,
                    "Paused on this device",
                ),
                Row(
                    TrustStatePresentation.Revoked,
                    StatusRole.Rejected,
                    StatusSymbol.Block,
                    "Revoked",
                ),
                Row(
                    TrustStatePresentation.RecoveryPending,
                    StatusRole.Attention,
                    StatusSymbol.Sync,
                    "New keys waiting for verification",
                ),
            )

        assertEquals(TrustStatePresentation.entries.toList(), table.map { it.state })
        for (row in table) {
            assertEquals("${row.state}", row.role, row.state.role)
            assertEquals("${row.state}", row.symbol, row.state.symbol)
            assertEquals("${row.state}", row.label, context.getString(row.state.label))
        }
    }

    /** docs/DESIGN.md §2.1: only a verified fact uses the verified role. */
    @Test
    fun onlyTheVerifiedStateUsesTheVerifiedRole() {
        assertEquals(
            listOf(TrustStatePresentation.Verified),
            TrustStatePresentation.entries.filter { it.role == StatusRole.Verified },
        )
    }

    @Test
    fun eachStateHasItsOwnLabel() {
        val labels = TrustStatePresentation.entries.map { context.getString(it.label) }
        assertEquals(labels.size, labels.toSet().size)
    }

    private data class Row(
        val state: TrustStatePresentation,
        val role: StatusRole,
        val symbol: StatusSymbol,
        val label: String,
    )
}
