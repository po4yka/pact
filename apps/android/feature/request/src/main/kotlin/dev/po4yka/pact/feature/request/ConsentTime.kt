// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext
import dev.po4yka.pact.core.designsystem.textLocale
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

/** The core signs the time as UTC text with minute precision. */
internal object ConsentTime {
    private val format =
        DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)

    fun text(local: LocalDateTime, zone: ZoneId): String =
        local.atZone(zone).withZoneSameInstant(ZoneOffset.UTC).format(format)

    fun local(text: String, zone: ZoneId): ZonedDateTime? =
        try {
            LocalDateTime.parse(text, format).atZone(ZoneOffset.UTC).withZoneSameInstant(zone)
        } catch (_: DateTimeParseException) {
            null
        }
}

/** The day of the week and the time zone prevent a wrong day near midnight. */
@Composable
@ReadOnlyComposable
internal fun localTimeText(atUtc: String): String? {
    val at = ConsentTime.local(atUtc, LocalReviewClock.current.zone) ?: return null
    val locale = textLocale()
    val hours = if (DateFormat.is24HourFormat(LocalContext.current)) "Hm" else "hma"
    val pattern = DateFormat.getBestDateTimePattern(locale, "EEEEdMMMMyyyy$hours")
    return DateTimeFormatter.ofPattern("$pattern zzz", locale).format(at)
}
