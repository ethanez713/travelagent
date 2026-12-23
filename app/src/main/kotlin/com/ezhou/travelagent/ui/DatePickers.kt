package com.ezhou.travelagent.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import ledger.Precision
import ledger.WallTime

/**
 * The picker's millis are UTC midnights. A device zone west of Greenwich would otherwise
 * store the previous day.
 */
private fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun pickerDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/** The range picker throws when the end falls before the start. */
private fun rangeMillis(start: LocalDate?, end: LocalDate?): Pair<Long?, Long?> {
    val from = start?.toPickerMillis()
    val to = end?.toPickerMillis()
    return if (from != null && to != null && to < from) Pair(to, from) else Pair(from, to)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateRangeSheet(
    start: LocalDate?,
    end: LocalDate?,
    onDismiss: () -> Unit,
    onPick: (LocalDate?, LocalDate?) -> Unit,
) {
    val (startMillis, endMillis) = rangeMillis(start, end)
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = startMillis,
        initialSelectedEndDateMillis = endMillis,
    )
    Sheet("Dates", onDismiss) {
        DateRangePicker(
            state = state,
            modifier = Modifier.fillMaxWidth().height(512.dp),
            colors = datePickerColors(),
            title = null,
            headline = null,
            showModeToggle = false,
        )
        AppButton(
            "Done",
            Modifier.fillMaxWidth(),
            ButtonKind.PRIMARY,
            enabled = state.selectedStartDateMillis != null,
        ) {
            onPick(
                state.selectedStartDateMillis?.let(::pickerDate),
                state.selectedEndDateMillis?.let(::pickerDate),
            )
            onDismiss()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeSheet(
    initial: WallTime?,
    defaultTimed: Boolean,
    onDismiss: () -> Unit,
    onPick: (WallTime) -> Unit,
) {
    val withTimeAtOpen = when (initial?.precision) {
        Precision.DATETIME -> true
        Precision.DATE -> false
        null -> defaultTimed
    }
    var withTime by remember { mutableStateOf(withTimeAtOpen) }
    val dateState = rememberDatePickerState(initialSelectedDateMillis = initial?.date?.toPickerMillis())
    val seeded = initial?.takeIf { it.precision == Precision.DATETIME }
    val timeState = rememberTimePickerState(
        initialHour = seeded?.value?.hour ?: 8,
        initialMinute = seeded?.value?.minute ?: 0,
        is24Hour = false,
    )
    Sheet("Date", onDismiss) {
        DatePicker(
            state = dateState,
            modifier = Modifier.fillMaxWidth().height(512.dp),
            colors = datePickerColors(),
            title = null,
            headline = null,
            showModeToggle = false,
        )
        Segmented(listOf("Date only", "With time"), if (withTime) 1 else 0) { withTime = it == 1 }
        if (withTime) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimeInput(state = timeState, colors = timeInputColors())
            }
        }
        AppButton(
            "Done",
            Modifier.fillMaxWidth(),
            ButtonKind.PRIMARY,
            enabled = dateState.selectedDateMillis != null,
        ) {
            val millis = dateState.selectedDateMillis ?: return@AppButton
            val day = pickerDate(millis)
            val zone = initial?.timezone
            val picked = if (withTime) {
                WallTime.dateTime(day.atTime(timeState.hour, timeState.minute), zone)
            } else {
                WallTime.date(day, zone)
            }
            onPick(picked)
            onDismiss()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun datePickerColors() = DatePickerDefaults.colors(
    containerColor = Ink.colors.raised,
    titleContentColor = Ink.colors.muted,
    headlineContentColor = Ink.colors.heading,
    weekdayContentColor = Ink.colors.muted,
    subheadContentColor = Ink.colors.body,
    navigationContentColor = Ink.colors.heading,
    yearContentColor = Ink.colors.body,
    disabledYearContentColor = Ink.colors.faint,
    currentYearContentColor = Ink.colors.textAccent,
    selectedYearContentColor = Ink.colors.onAccent,
    disabledSelectedYearContentColor = Ink.colors.onAccent.copy(alpha = 0.45f),
    selectedYearContainerColor = Ink.colors.accent,
    disabledSelectedYearContainerColor = Ink.colors.accent.copy(alpha = 0.45f),
    dayContentColor = Ink.colors.heading,
    disabledDayContentColor = Ink.colors.faint,
    selectedDayContentColor = Ink.colors.onAccent,
    disabledSelectedDayContentColor = Ink.colors.onAccent.copy(alpha = 0.45f),
    selectedDayContainerColor = Ink.colors.accent,
    disabledSelectedDayContainerColor = Ink.colors.accent.copy(alpha = 0.45f),
    todayContentColor = Ink.colors.textAccent,
    todayDateBorderColor = Ink.colors.accent,
    dayInSelectionRangeContentColor = Ink.colors.heading,
    dayInSelectionRangeContainerColor = Ink.colors.tintSoft,
    dividerColor = Ink.colors.borderSubtle,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun timeInputColors() = TimePickerDefaults.colors(
    clockDialColor = Ink.colors.bgSunken,
    clockDialSelectedContentColor = Ink.colors.onAccent,
    clockDialUnselectedContentColor = Ink.colors.heading,
    selectorColor = Ink.colors.accent,
    containerColor = Ink.colors.raised,
    periodSelectorBorderColor = Ink.colors.borderStrong,
    periodSelectorSelectedContainerColor = Ink.colors.accent,
    periodSelectorUnselectedContainerColor = Ink.colors.bgSunken,
    periodSelectorSelectedContentColor = Ink.colors.onAccent,
    periodSelectorUnselectedContentColor = Ink.colors.heading,
    timeSelectorSelectedContainerColor = Ink.colors.accent,
    timeSelectorUnselectedContainerColor = Ink.colors.bgSunken,
    timeSelectorSelectedContentColor = Ink.colors.onAccent,
    timeSelectorUnselectedContentColor = Ink.colors.heading,
)
