// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle

/**
 * One field of the terms of a request: a [ListItem] with the title above and the full value in the
 * headline (docs/DESIGN.md §4, §9.4).
 *
 * The value is never truncated: a long value wraps to the next line (docs/DESIGN.md §2.2). The row
 * shows the value exactly as the caller gives it. The caller formats it with the rules of the
 * intent, for example `500.00 GEL` with the ISO 4217 code of the currency.
 *
 * [spokenValue] replaces the value for an accessibility service only, for example to read the
 * currency name in place of its ISO 4217 code. The screen always shows [value].
 *
 * [TermsValueStyle.Fingerprint] is the exception: [FingerprintText] groups the characters and sets
 * the text for an accessibility service, and the row does not use [spokenValue].
 *
 * The title and the value are one semantics node, so TalkBack reads them together and in the order
 * of the screen (docs/DESIGN.md §7). The node and its text nodes are sensitive data: only an
 * accessibility tool gets them (docs/ARCHITECTURE.md §14.9).
 */
@Composable
public fun TermsRow(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    style: TermsValueStyle = TermsValueStyle.Text,
    spokenValue: String? = null,
) {
    ListItem(
        modifier = modifier.semantics(mergeDescendants = true) { isSensitiveData = true },
        overlineContent = { Text(text = title, modifier = Modifier.sensitiveData()) },
    ) {
        if (style == TermsValueStyle.Fingerprint) FingerprintText(value)
        else
            Text(
                text = value,
                modifier =
                    Modifier.sensitiveData()
                        .then(
                            if (spokenValue == null) Modifier
                            else Modifier.semantics { contentDescription = spokenValue },
                        ),
                style = valueTextStyle(style),
                softWrap = true,
                maxLines = Int.MAX_VALUE,
            )
    }
}

/** The font feature of tabular figures: each digit has the same width. */
internal const val TABULAR_FIGURES_FEATURE: String = "tnum"

@Composable
@ReadOnlyComposable
private fun valueTextStyle(style: TermsValueStyle): TextStyle =
    when (style) {
        TermsValueStyle.Payee -> MaterialTheme.typography.titleMedium
        TermsValueStyle.Text,
        TermsValueStyle.Fingerprint -> LocalTextStyle.current
        TermsValueStyle.TabularFigures ->
            LocalTextStyle.current.copy(fontFeatureSettings = TABULAR_FIGURES_FEATURE)
        TermsValueStyle.Amount ->
            MaterialTheme.typography.headlineSmall.copy(
                fontFeatureSettings = TABULAR_FIGURES_FEATURE,
            )
    }
