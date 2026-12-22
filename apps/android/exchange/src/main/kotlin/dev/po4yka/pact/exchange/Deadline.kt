// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.text.format.DateFormat
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.designsystem.textLocale
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

/** A display hint only. Rust enforces both the UTC and the monotonic limits. */
internal fun remainingMinutes(expiry: Long, now: Long): Long =
    if (now < 0 || expiry <= now) -1 else (expiry - now) / 60

internal fun beforeDeadline(expiry: Long, now: Long = Instant.now().epochSecond): Boolean =
    remainingMinutes(expiry, now) >= 0

@Composable
internal fun remainingMinutes(expiry: Long): Long {
    var remaining by
        remember(expiry) {
            mutableLongStateOf(remainingMinutes(expiry, Instant.now().epochSecond))
        }
    LaunchedEffect(expiry) {
        while (remaining >= 0) {
            delay(1000L)
            remaining = remainingMinutes(expiry, Instant.now().epochSecond)
        }
    }
    return remaining
}

@Composable
internal fun Deadline(deadline: Long?) {
    if (deadline == null) return
    val context = LocalContext.current
    val minutes = remainingMinutes(deadline)
    val message =
        when {
            minutes < 0 -> stringResource(R.string.deadline_passed)
            minutes == 0L -> stringResource(R.string.deadline_soon)
            else -> pluralStringResource(R.plurals.deadline_minutes, minutes.toInt(), minutes)
        }
    if (minutes >= 0) {
        val end = Instant.ofEpochSecond(deadline).atZone(ZoneId.systemDefault())
        val locale = textLocale()
        val hours = if (DateFormat.is24HourFormat(context)) "Hm" else "hma"
        fun text(skeleton: String): String =
            DateTimeFormatter.ofPattern(
                    DateFormat.getBestDateTimePattern(locale, skeleton),
                    locale,
                )
                .format(end)
        Text(
            stringResource(
                R.string.deadline,
                text("dMMMyyyy"),
                text(hours),
            ),
            Modifier.sensitiveData(),
        )
    }
    Text(message, Modifier.sensitiveData())
}
