// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * The candidate table of the trust states in docs/DESIGN.md §3.2, for the tests only.
 *
 * This is not a mapping of the trust states of the Rust core: no Rust model of the trust states
 * exists yet. The labels and the symbols are candidates (docs/DESIGN.md §10.1, row "Trust state
 * labels and symbols").
 */
internal enum class CandidateTrustState(val content: StatusContent) {
    Verified(StatusContent(StatusRole.Verified, StatusSymbol.Verified, "Verified in person")),
    Unverified(StatusContent(StatusRole.Attention, StatusSymbol.Help, "Not verified")),
    ChangePending(
        StatusContent(StatusRole.Attention, StatusSymbol.Sync, "Change of keys proposed"),
    ),
    Stale(StatusContent(StatusRole.Attention, StatusSymbol.History, "Data may be out of date")),
    Suspended(
        StatusContent(StatusRole.Attention, StatusSymbol.PauseCircle, "Paused on this device"),
    ),
    Revoked(StatusContent(StatusRole.Rejected, StatusSymbol.Block, "Revoked")),
    RecoveryPending(
        StatusContent(StatusRole.Attention, StatusSymbol.Sync, "New keys in verification"),
    ),
}

/**
 * Sample facts of a result in the order of docs/ARCHITECTURE.md §16.5, for the tests only. The last
 * fact is not verified, so it uses [StatusRole.Attention] (docs/DESIGN.md §4).
 */
internal val sampleResultFacts: List<StatusContent> =
    listOf(
        StatusContent(
            StatusRole.Verified,
            StatusSymbol.HowToReg,
            "The keys were verified in person",
        ),
        StatusContent(
            StatusRole.Verified,
            StatusSymbol.Smartphone,
            "The response is from the permitted device of Boris",
        ),
        StatusContent(
            StatusRole.Verified,
            StatusSymbol.Description,
            "The request with these payment details is confirmed",
        ),
        StatusContent(
            StatusRole.Verified,
            StatusSymbol.Schedule,
            "The response is to your current request",
        ),
        StatusContent(
            StatusRole.Attention,
            StatusSymbol.Warning,
            "A fresh check is necessary",
            detail = "Pact could not get the current key data of this contact.",
        ),
    )

/** One field of the sample terms. */
internal data class SampleTerm(val title: String, val value: String, val style: TermsValueStyle)

/** Sample terms of a request, for the tests only. */
internal val sampleTerms: List<SampleTerm> =
    listOf(
        SampleTerm("Amount", "500.00 GEL", TermsValueStyle.Amount),
        SampleTerm("Payee", "Boris Ivanov", TermsValueStyle.Text),
        SampleTerm("Account", "GE29 NB00 0000 0101 9049 17", TermsValueStyle.TabularFigures),
        SampleTerm(
            "Purpose",
            "Rent for December, the flat on the second floor",
            TermsValueStyle.Text,
        ),
        SampleTerm("Answer by", "2 December 2026, 14:05", TermsValueStyle.TabularFigures),
    )

/** Each shared component with the sample data, in the order of a review and a result. */
@Composable
internal fun ComponentGallery(darkTheme: Boolean) {
    PactTheme(darkTheme = darkTheme) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item {
                    ContactHeader(
                        localName = "Boris",
                        deviceName = "Pixel of Boris",
                        status = CandidateTrustState.Verified.content,
                    )
                }
                item { SectionTitle("Terms") }
                items(sampleTerms) { term ->
                    TermsRow(title = term.title, value = term.value, style = term.style)
                }
                factList(sampleResultFacts, title = "Result")
                factList(CandidateTrustState.entries.map { it.content }, title = "Trust states")
            }
        }
    }
}
