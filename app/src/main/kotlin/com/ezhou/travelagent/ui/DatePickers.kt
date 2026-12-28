package com.ezhou.travelagent.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DateRangePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import ledger.Precision
import ledger.WallTime
import ledger.text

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
    /** With no dates yet, the picker opens on this month. */
    near: LocalDate? = null,
    onPick: (LocalDate?, LocalDate?) -> Unit,
) {
    val (startMillis, endMillis) = rangeMillis(start, end)
    val state = remember {
        DateRangePickerState(
            locale = MONDAY_FIRST,
            initialSelectedStartDateMillis = startMillis,
            initialSelectedEndDateMillis = endMillis,
            initialDisplayedMonthMillis = startMillis ?: near?.toPickerMillis(),
        )
    }
    val from = state.selectedStartDateMillis?.let(::pickerDate)
    val to = state.selectedEndDateMillis?.let(::pickerDate)
    Sheet("Dates", onDismiss, subtitle = rangeText(from, to, Today).ifEmpty { "first day, then last" }, padded = false, footer = {
        SheetButtons("Done", from != null, onDismiss) {
            onPick(from, to)
            onDismiss()
        }
    }) {
        PickerSetting {
            DateRangePicker(
                state = state,
                modifier = Modifier.fillMaxWidth().height(RANGE_HEIGHT),
                colors = datePickerColors(),
                title = null,
                headline = null,
                showModeToggle = false,
            )
        }
    }
}

/**
 * Weeks start on Monday, as in the app's calendar: the picker takes that from the locale, and only from
 * inside its sheet, whose window sets its own. Material colours a day by its state, which the app's own
 * text colour would paint over.
 */
@Composable
private fun PickerSetting(content: @Composable () -> Unit) {
    val monday = Configuration(LocalConfiguration.current).apply { setLocale(MONDAY_FIRST) }
    CompositionLocalProvider(
        LocalConfiguration provides monday,
        LocalTextStyle provides LocalTextStyle.current.copy(color = Color.Unspecified),
        content = content,
    )
}

/** Why a picked date is wrong. One that does not [blocks] can still be saved. */
class DateProblem(val text: String, val blocks: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeSheet(
    title: String,
    initial: WallTime?,
    /** The booking's other end: with no date yet, the picker opens on its month. */
    near: WallTime?,
    defaultTimed: Boolean,
    onDismiss: () -> Unit,
    /** Opens on the time even when the date alone is known, because the time is what was asked for. */
    timeWanted: Boolean = false,
    problem: (WallTime) -> DateProblem? = { null },
    onPick: (WallTime) -> Unit,
) {
    val withTimeAtOpen = timeWanted || when (initial?.precision) {
        Precision.DATETIME -> true
        Precision.DATE -> false
        null -> defaultTimed
    }
    var withTime by remember { mutableStateOf(withTimeAtOpen) }
    val dateState = remember {
        DatePickerState(
            locale = MONDAY_FIRST,
            initialSelectedDateMillis = initial?.date?.toPickerMillis(),
            initialDisplayedMonthMillis = (initial ?: near)?.date?.toPickerMillis(),
        )
    }
    val seeded = initial?.takeIf { it.precision == Precision.DATETIME }
    val timeState = rememberTimePickerState(
        initialHour = seeded?.value?.hour ?: 8,
        initialMinute = seeded?.value?.minute ?: 0,
        is24Hour = true,
    )
    val picked = dateState.selectedDateMillis?.let(::pickerDate)?.let { day ->
        if (withTime) WallTime.dateTime(day.atTime(timeState.hour, timeState.minute), initial?.timezone)
        else WallTime.date(day, initial?.timezone)
    }
    val wrong = picked?.let(problem)
    Sheet(
        title,
        onDismiss,
        subtitle = picked?.text(Today)?.let { if (wrong == null) it else "$it, ${wrong.text}" } ?: "no date",
        padded = false,
        footer = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Segmented(listOf("No time", "Time"), if (withTime) 1 else 0, Modifier.weight(1f).padding(top = if (withTime) 10.dp else 0.dp)) { withTime = it == 1 }
                if (withTime) TimeInput(timeState, Modifier.height(TIME_HEIGHT), timeInputColors())
            }
            if (wrong != null) Meta(wrong.text.replaceFirstChar { it.uppercase() }, color = Colors.gap)
            SheetButtons("Done", picked != null && wrong?.blocks != true, onDismiss) {
                picked?.let(onPick)
                onDismiss()
            }
        },
    ) {
        PickerSetting {
            DatePicker(
                state = dateState,
                modifier = Modifier.fillMaxWidth(),
                colors = datePickerColors(),
                title = null,
                headline = null,
                showModeToggle = false,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun datePickerColors() = DatePickerDefaults.colors(
    containerColor = Colors.surface,
    titleContentColor = Colors.muted,
    headlineContentColor = Colors.text,
    weekdayContentColor = Colors.muted,
    subheadContentColor = Colors.text,
    navigationContentColor = Colors.text,
    yearContentColor = Colors.text,
    disabledYearContentColor = Colors.muted,
    currentYearContentColor = Colors.link,
    selectedYearContentColor = Colors.onPrimary,
    selectedYearContainerColor = Colors.primary,
    dayContentColor = Colors.text,
    disabledDayContentColor = Colors.muted,
    selectedDayContentColor = Colors.onPrimary,
    selectedDayContainerColor = Colors.primary,
    todayContentColor = Colors.link,
    todayDateBorderColor = Colors.link,
    dayInSelectionRangeContentColor = Colors.text,
    dayInSelectionRangeContainerColor = Colors.line,
    dividerColor = Colors.line,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun timeInputColors() = TimePickerDefaults.colors(
    containerColor = Colors.surface,
    timeSelectorSelectedContainerColor = Colors.background,
    timeSelectorUnselectedContainerColor = Colors.background,
    timeSelectorSelectedContentColor = Colors.text,
    timeSelectorUnselectedContentColor = Colors.text,
)

private val MONDAY_FIRST = Locale.UK
private val RANGE_HEIGHT = 440.dp
private val TIME_HEIGHT = 84.dp
