// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.sensitiveData
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Reads the time in the zone of this phone and gives it as the UTC text of the core. */
@Composable
internal fun ConsentTimeField(atUtc: String, enabled: Boolean, change: (String) -> Unit) {
    val clock = LocalReviewClock.current
    val start =
        ConsentTime.local(atUtc, clock.zone) ?: ZonedDateTime.now(clock).plusHours(1).withMinute(0)
    var pickingDay by remember { mutableStateOf(false) }
    var day by remember { mutableStateOf<LocalDate?>(null) }
    Column {
        Text(stringResource(R.string.consent_when))
        OutlinedButton({ pickingDay = true }, Modifier.fillMaxWidth(), enabled = enabled) {
            Text(
                localTimeText(atUtc) ?: stringResource(R.string.consent_choose_time),
                Modifier.sensitiveData(),
            )
        }
        if (pickingDay)
            DayDialog(start.toLocalDate(), { pickingDay = false }) {
                pickingDay = false
                day = it
            }
        day?.let { chosen ->
            HourDialog(start.toLocalTime(), { day = null }) {
                day = null
                change(ConsentTime.text(chosen.atTime(it), clock.zone))
            }
        }
    }
}

/** The picker uses the start of the day in UTC for each date. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayDialog(start: LocalDate, cancel: () -> Unit, choose: (LocalDate) -> Unit) {
    val state =
        rememberDatePickerState(start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    val confirm: @Composable () -> Unit = {
        ProtectWindow()
        TextButton(
            {
                state.selectedDateMillis?.let {
                    choose(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                }
            },
            enabled = state.selectedDateMillis != null,
        ) {
            Text(stringResource(R.string.consent_next))
        }
    }
    val dismiss: @Composable () -> Unit = {
        TextButton(cancel) { Text(stringResource(R.string.confirm_cancel)) }
    }
    val picker: @Composable () -> Unit = {
        DatePicker(state, Modifier.verticalScroll(rememberScrollState()))
    }
    if (PactTheme.windowFold != null) {
        PaneAlertDialog(cancel, confirm, dismissButton = dismiss, text = picker)
    } else {
        DatePickerDialog(
            onDismissRequest = cancel,
            confirmButton = confirm,
            dismissButton = dismiss,
        ) {
            picker()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HourDialog(start: LocalTime, cancel: () -> Unit, choose: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(start.hour, start.minute)
    PaneAlertDialog(
        onDismissRequest = cancel,
        text = { TimePicker(state, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            ProtectWindow()
            TextButton({ choose(LocalTime.of(state.hour, state.minute)) }) {
                Text(stringResource(R.string.consent_set_time))
            }
        },
        dismissButton = { TextButton(cancel) { Text(stringResource(R.string.confirm_cancel)) } },
    )
}
