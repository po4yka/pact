// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import android.icu.text.NumberingSystem
import android.icu.util.ULocale
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import java.text.Bidi
import java.util.Locale

/**
 * The locale of the application texts. A device can use a language that the application does not
 * have. The texts are then in English, and the numbers and the dates in them must be too. The
 * resources name the language that Android selected, so the code has no list of languages
 * (docs/DESIGN.md §6.1). A device locale with the same language and script adds the formats of its
 * region. The digits are always 0 to 9, so that a date that a person compares on two phones looks
 * the same on both.
 */
@Composable
@ReadOnlyComposable
public fun textLocale(): Locale {
    val text = Locale.forLanguageTag(stringResource(R.string.text_locale))
    val device = LocalConfiguration.current.locales
    val locale =
        (0 until device.size()).map(device::get).firstOrNull {
            it.language == text.language && (text.script.isEmpty() || script(it) == text.script)
        } ?: text
    return latinDigits(locale)
}

private fun latinDigits(locale: Locale): Locale =
    if (NumberingSystem.getInstance(ULocale.forLocale(locale)).name == "latn") locale
    else Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("nu", "latn").build()

private fun script(locale: Locale): String =
    ULocale.addLikelySubtags(ULocale.forLocale(locale)).script

/**
 * Isolates a name that has right-to-left letters, so that it does not change the order of the text
 * around it, for example the digits of a fingerprint. Other names stay without a change.
 */
public fun isolated(name: String): String =
    if (Bidi.requiresBidi(name.toCharArray(), 0, name.length)) "\u2068$name\u2069" else name

/**
 * The type scale of Pact. The text itself gives its direction, not the layout: a right-to-left
 * layout must not reorder an amount, an English sentence, or an account number, which can have no
 * letters. The text still starts at the leading edge of [layoutDirection].
 */
internal fun pactTypography(layoutDirection: LayoutDirection): Typography {
    val align = if (layoutDirection == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
    val lines = LineBreak.Simple.copy(wordBreak = LineBreak.WordBreak.Phrase)
    fun TextStyle.directed() =
        copy(textDirection = TextDirection.ContentOrLtr, textAlign = align, lineBreak = lines)
    return with(Typography()) {
        copy(
            displayLarge = displayLarge.directed(),
            displayMedium = displayMedium.directed(),
            displaySmall = displaySmall.directed(),
            headlineLarge = headlineLarge.directed(),
            headlineMedium = headlineMedium.directed(),
            headlineSmall = headlineSmall.directed(),
            titleLarge = titleLarge.directed(),
            titleMedium = titleMedium.directed(),
            titleSmall = titleSmall.directed(),
            bodyLarge = bodyLarge.directed(),
            bodyMedium = bodyMedium.directed(),
            bodySmall = bodySmall.directed(),
            labelLarge = labelLarge.directed(),
            labelMedium = labelMedium.directed(),
            labelSmall = labelSmall.directed(),
            displayLargeEmphasized = displayLargeEmphasized.directed(),
            displayMediumEmphasized = displayMediumEmphasized.directed(),
            displaySmallEmphasized = displaySmallEmphasized.directed(),
            headlineLargeEmphasized = headlineLargeEmphasized.directed(),
            headlineMediumEmphasized = headlineMediumEmphasized.directed(),
            headlineSmallEmphasized = headlineSmallEmphasized.directed(),
            titleLargeEmphasized = titleLargeEmphasized.directed(),
            titleMediumEmphasized = titleMediumEmphasized.directed(),
            titleSmallEmphasized = titleSmallEmphasized.directed(),
            bodyLargeEmphasized = bodyLargeEmphasized.directed(),
            bodyMediumEmphasized = bodyMediumEmphasized.directed(),
            bodySmallEmphasized = bodySmallEmphasized.directed(),
            labelLargeEmphasized = labelLargeEmphasized.directed(),
            labelMediumEmphasized = labelMediumEmphasized.directed(),
            labelSmallEmphasized = labelSmallEmphasized.directed(),
        )
    }
}
