// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.po4yka.pact.core.designsystem.textLocale
import dev.po4yka.pact.core.ffi.Freshness
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

private const val MILLIS_PER_MINUTE = 60_000L
private const val MINUTES_PER_HOUR = 60L
private const val SECONDS_PER_MINUTE = 60L

/**
 * The time of [LocalReviewClock], read again each time the whole minutes before [deadline] change
 * (docs/DESIGN.md §6.1). Pact shows no countdown in seconds. While the screen is started, a change
 * of the device clock or of the time zone reads the time again at once.
 */
@Composable
internal fun rememberMinuteNow(deadline: Instant): Instant {
    val clock = LocalReviewClock.current
    val changes = rememberClockChanges()
    var now by remember(clock, deadline) { mutableStateOf(clock.instant()) }
    LaunchedEffect(clock, deadline, changes) {
        now = clock.instant()
        while (now < deadline) {
            val remaining = Duration.between(now, deadline).toMillis()
            delay(remaining % MILLIS_PER_MINUTE + 1)
            now = clock.instant()
        }
    }
    return now
}

/**
 * The number of changes of the device clock and of the time zone while the screen is started. The
 * user can set the clock by hand, so the time of a delay is then not correct. Read the clock again
 * on each start to include changes that occurred while the screen was stopped.
 */
@Composable
private fun rememberClockChanges(): Int {
    val context = LocalContext.current
    var changes by remember { mutableIntStateOf(0) }
    LifecycleStartEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    changes++
                }
            }
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        changes++
        onStopOrDispose { context.unregisterReceiver(receiver) }
    }
    return changes
}

/**
 * The deadline as a fact (docs/DESIGN.md §3.3, §6 item 4): the whole remaining minutes for the
 * interactive profile, a date and a time for the deferred profile.
 */
@Composable
@ReadOnlyComposable
internal fun deadlineText(freshness: Freshness, deadline: Instant, now: Instant): String {
    if (!now.isBefore(deadline)) return stringResource(R.string.deadline_expired)
    return when (freshness) {
        Freshness.Interactive -> {
            val minutes = Duration.between(now, deadline).toMinutes().toInt()
            if (minutes < 1) stringResource(R.string.deadline_under_minute)
            else pluralStringResource(R.plurals.deadline_minutes, minutes, minutes)
        }
        Freshness.Deferred ->
            stringResource(R.string.deadline_answer_by, formatDeadline(deadline, now))
    }
}

/**
 * The date and the time of [deadline] with the language of the application and the time zone and
 * the hour setting of the device. The date shows only when the deadline is not today, and the month
 * is a word (docs/DESIGN.md §6.1).
 */
@Composable
@ReadOnlyComposable
private fun formatDeadline(deadline: Instant, now: Instant): String {
    val zone = LocalReviewClock.current.zone
    val locale = textLocale()
    val hours = if (DateFormat.is24HourFormat(LocalContext.current)) "Hm" else "hma"
    val at = ZonedDateTime.ofInstant(deadline, zone)
    val today = at.toLocalDate() == ZonedDateTime.ofInstant(now, zone).toLocalDate()
    val skeleton = if (today) hours else "dMMMyyyy$hours"
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
        .format(at)
}

/** The delay of a deferred response in whole hours and minutes, in the application language. */
@Composable
@ReadOnlyComposable
internal fun delayText(seconds: Long): String {
    val minutes = maxOf(1L, seconds / SECONDS_PER_MINUTE)
    val hours = minutes / MINUTES_PER_HOUR
    val rest = minutes % MINUTES_PER_HOUR
    val format = MeasureFormat.getInstance(textLocale(), MeasureFormat.FormatWidth.WIDE)
    val hourMeasure = Measure(hours, MeasureUnit.HOUR)
    val minuteMeasure = Measure(rest, MeasureUnit.MINUTE)
    return when {
        hours == 0L -> format.formatMeasures(minuteMeasure)
        rest == 0L -> format.formatMeasures(hourMeasure)
        else -> format.formatMeasures(hourMeasure, minuteMeasure)
    }
}
