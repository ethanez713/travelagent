package com.ezhou.travelagent.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import ledger.Holiday
import ledger.HolidayDate
import ledger.HolidayDrafts
import ledger.WeekendSide
import ledger.usRange

@Composable
internal fun HolidaySheet(
    existing: Holiday?,
    today: LocalDate,
    onSave: (Holiday) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val initial = existing?.date
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var destination by remember { mutableStateOf(existing?.destination.orEmpty()) }
    var weekendSide by remember { mutableStateOf(existing?.weekendSide ?: WeekendSide.BEFORE) }
    var kind by remember {
        mutableStateOf(
            when (initial) {
                is HolidayDate.NthWeekday -> DateKind.WEEKDAY
                is HolidayDate.Lunar -> DateKind.LUNAR
                else -> DateKind.FIXED
            },
        )
    }
    var month by remember {
        mutableStateOf(
            when (initial) {
                is HolidayDate.Fixed -> initial.month
                is HolidayDate.NthWeekday -> initial.month
                is HolidayDate.Lunar -> initial.month
                null -> 1
            },
        )
    }
    var day by remember {
        mutableStateOf(
            when (initial) {
                is HolidayDate.Fixed -> initial.day
                is HolidayDate.Lunar -> initial.day
                else -> 1
            },
        )
    }
    var nth by remember { mutableStateOf((initial as? HolidayDate.NthWeekday)?.nth ?: 1) }
    var weekday by remember { mutableStateOf((initial as? HolidayDate.NthWeekday)?.weekday ?: DayOfWeek.MONDAY.value) }
    var picking by remember { mutableStateOf<HolidayPick?>(null) }

    val rule = holidayRule(kind, month, day, nth, weekday)
    val draft = Holiday(
        id = existing?.id ?: "preview",
        name = name,
        date = rule,
        weekendSide = weekendSide,
    )
    val upcoming = HolidayDrafts.occurrences(draft, today, 3)

    Sheet(if (existing == null) "Add holiday" else "Edit holiday", onDismiss) {
        Field("Name", name, { name = it }, placeholder = "Labor Day")
        Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            Text("DATE", style = Ink.type.eyebrow, color = Ink.colors.faint)
            Segmented(DATE_KIND_LABELS, DATE_KINDS.indexOf(kind)) { index ->
                kind = DATE_KINDS[index]
                day = dayIn(kind, month, day)
            }
        }
        when (kind) {
            DateKind.FIXED -> {
                PickField("Month", MONTH_LABELS[month - 1], "", null, onClick = { picking = HolidayPick.MONTH })
                PickField("Day", dayIn(kind, month, day).toString(), "", null, onClick = { picking = HolidayPick.DAY })
            }
            DateKind.WEEKDAY -> {
                PickField("Which", NTH_LABELS[NTHS.indexOf(nth)], "", null, onClick = { picking = HolidayPick.WHICH })
                PickField("Weekday", WEEKDAY_LABELS[weekday - 1], "", null, onClick = { picking = HolidayPick.WEEKDAY })
                PickField("Month", MONTH_LABELS[month - 1], "", null, onClick = { picking = HolidayPick.MONTH })
            }
            DateKind.LUNAR -> {
                PickField("Lunar month", month.toString(), "", null, onClick = { picking = HolidayPick.LUNAR_MONTH })
                PickField("Day", dayIn(kind, month, day).toString(), "", null, onClick = { picking = HolidayPick.LUNAR_DAY })
            }
        }
        if (draft.canFallOnWeekend) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                Text("If it falls on a weekend", style = Ink.type.bodySmall, color = Ink.colors.muted)
                Segmented(
                    listOf("Week before", "Week after"),
                    if (weekendSide == WeekendSide.BEFORE) 0 else 1,
                ) { index ->
                    weekendSide = if (index == 0) WeekendSide.BEFORE else WeekendSide.AFTER
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            Text("NEXT", style = Ink.type.eyebrow, color = Ink.colors.faint)
            upcoming.forEach { occurrence ->
                Text(
                    occurrence.previewLine(),
                    style = Ink.type.mono,
                    color = Ink.colors.body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Field("Usual destination", destination, { destination = it }, placeholder = "Portland")
        AppButton("Save", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, enabled = name.isNotBlank()) {
            onSave(
                Holiday(
                    id = existing?.id ?: Holiday.newId(),
                    name = name.trim(),
                    date = rule,
                    on = existing?.on ?: true,
                    destination = destination.trim().ifEmpty { null },
                    weekendSide = weekendSide,
                ),
            )
            onDismiss()
        }
        if (existing != null) {
            AppButton("Remove", Modifier.fillMaxWidth()) {
                onRemove()
                onDismiss()
            }
        }
    }

    picking?.let { pick ->
        val options = pick.options(month)
        val selected = pick.selected(month, day, nth, weekday)
        ChoiceSheet(pick.title, options, selected, onPick = { index ->
            when (pick) {
                HolidayPick.MONTH -> {
                    month = index + 1
                    day = dayIn(kind, month, day)
                }
                HolidayPick.DAY -> day = index + 1
                HolidayPick.WHICH -> nth = NTHS[index]
                HolidayPick.WEEKDAY -> weekday = index + 1
                HolidayPick.LUNAR_MONTH -> month = index + 1
                HolidayPick.LUNAR_DAY -> day = index + 1
            }
        }) { picking = null }
    }
}

private enum class DateKind { FIXED, WEEKDAY, LUNAR }

private enum class HolidayPick(val title: String) {
    MONTH("Month"),
    DAY("Day"),
    WHICH("Which"),
    WEEKDAY("Weekday"),
    LUNAR_MONTH("Lunar month"),
    LUNAR_DAY("Day"),
    ;

    fun options(month: Int): List<String> = when (this) {
        MONTH -> MONTH_LABELS
        DAY -> (1..monthLength(month)).map { it.toString() }
        WHICH -> NTH_LABELS
        WEEKDAY -> WEEKDAY_LABELS
        LUNAR_MONTH -> (1..12).map { it.toString() }
        LUNAR_DAY -> (1..30).map { it.toString() }
    }

    fun selected(month: Int, day: Int, nth: Int, weekday: Int): Int = when (this) {
        MONTH, LUNAR_MONTH -> month - 1
        DAY -> dayIn(DateKind.FIXED, month, day) - 1
        LUNAR_DAY -> day.coerceIn(1, 30) - 1
        WHICH -> NTHS.indexOf(nth)
        WEEKDAY -> weekday - 1
    }
}

private fun holidayRule(kind: DateKind, month: Int, day: Int, nth: Int, weekday: Int): HolidayDate = when (kind) {
    DateKind.FIXED -> HolidayDate.Fixed(month, dayIn(kind, month, day))
    DateKind.WEEKDAY -> HolidayDate.NthWeekday(month, weekday, nth)
    DateKind.LUNAR -> HolidayDate.Lunar(month, dayIn(kind, month, day))
}

/** February keeps the 29th: the rule is the day, and a year without it is skipped. */
private fun monthLength(month: Int) = when (month) {
    2 -> 29
    4, 6, 9, 11 -> 30
    else -> 31
}

private fun dayIn(kind: DateKind, month: Int, day: Int): Int = when (kind) {
    DateKind.FIXED -> day.coerceIn(1, monthLength(month))
    DateKind.LUNAR -> day.coerceIn(1, 30)
    DateKind.WEEKDAY -> day
}

private fun HolidayDrafts.Occurrence.previewLine(): String =
    "${date.spoken()} → trip ${usRange(block.start, block.endInclusive)}"

private val DATE_KINDS = listOf(DateKind.FIXED, DateKind.WEEKDAY, DateKind.LUNAR)
private val DATE_KIND_LABELS = listOf("Same date", "Weekday", "Lunar")
private val NTHS = listOf(1, 2, 3, 4, -1)
private val NTH_LABELS = listOf("1st", "2nd", "3rd", "4th", "Last")
private val MONTH_LABELS = (1..12).map { Month.of(it).getDisplayName(TextStyle.FULL, Locale.ENGLISH) }
private val WEEKDAY_LABELS = (1..7).map { DayOfWeek.of(it).getDisplayName(TextStyle.FULL, Locale.ENGLISH) }
