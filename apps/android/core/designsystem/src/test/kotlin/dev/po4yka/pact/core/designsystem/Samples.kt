// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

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
        SampleTerm("Payee", "Boris Ivanov", TermsValueStyle.Payee),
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
        val trustStates = TrustStatePresentation.entries.map { it.content() }
        Surface(color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(modifier = Modifier.widthIn(max = 600.dp).fillMaxSize()) {
                    item {
                        ContactHeader(
                            localName = "Boris",
                            deviceName = "Pixel of Boris",
                            status = TrustStatePresentation.Verified.content(),
                        )
                    }
                    item { SectionTitle("Terms") }
                    items(sampleTerms) { term ->
                        TermsRow(title = term.title, value = term.value, style = term.style)
                    }
                    factList(sampleResultFacts, title = "Result")
                    item { SectionTitle("Trust states") }
                    items(trustStates) { FactListItem(it) }
                }
            }
        }
    }
}
