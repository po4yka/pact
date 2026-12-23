// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import dev.po4yka.pact.core.designsystem.textLocale
import java.text.DateFormat
import java.util.Currency
import java.util.Locale

/**
 * The text that an accessibility service reads for the amount [amount] of the Rust core.
 *
 * When [amount] ends with the ISO 4217 code [currencyCode] after a space, the code becomes the name
 * of the currency in [locale], for example "120.00 Georgian lari". In all other cases the result is
 * [amount] without a change. The screen always shows [amount] (docs/DESIGN.md §8).
 */
internal fun spokenAmount(amount: String, currencyCode: String, locale: Locale): String {
    val currency = runCatching { Currency.getInstance(currencyCode) }.getOrNull()
    val name = currency?.getDisplayName(locale)
    val prefix = amount.removeSuffix(currencyCode)
    val separated = prefix.length < amount.length && prefix.lastOrNull()?.isWhitespace() == true
    return if (separated && name != null && name != currencyCode) prefix + name else amount
}

/** The date and time format of the application texts. */
@Composable
@ReadOnlyComposable
internal fun dateTimeFormat(): DateFormat =
    DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, textLocale())
