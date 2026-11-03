package com.ezhou.travelagent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import ledger.CalendarMonth
import ledger.CalendarSpan
import ledger.CalendarWeek
import ledger.TripCalendar
import ledger.TripView

/** Trips as stretches of days. Opens on this month, with a year behind it to scroll back into. */
@Composable
fun CalendarView(upcoming: List<TripView>, past: List<TripView>, today: LocalDate, onTrip: (String) -> Unit) {
    val months = remember(upcoming, past, today) {
        val thisMonth = YearMonth.from(today)
        val lastTrip = upcoming.mapNotNull { it.end ?: it.start }.maxOrNull()?.let(YearMonth::from)
        TripCalendar.months(
            upcoming + past,
            from = thisMonth.minusMonths(MONTHS_BACK),
            through = maxOf(thisMonth.plusMonths(MONTHS_AHEAD), lastTrip ?: thisMonth),
        )
    }
    val pastKeys = remember(past) { past.map { it.key }.toSet() }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = rememberLazyListState(initialFirstVisibleItemIndex = MONTHS_BACK.toInt()),
        contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(Space.sibling),
    ) {
        items(months, key = { it.month.toString() }) { month -> Month(month, today, pastKeys, onTrip) }
    }
}

@Composable
private fun Month(month: CalendarMonth, today: LocalDate, pastKeys: Set<String>, onTrip: (String) -> Unit) {
    Column {
        Eyebrow(month.month.format(MONTH_TITLE))
        Row(Modifier.fillMaxWidth()) {
            WEEKDAYS.forEach { day ->
                Text(day, Modifier.weight(1f), style = Ink.type.eyebrow, color = Ink.colors.faint, textAlign = TextAlign.Center)
            }
        }
        month.weeks.forEach { week ->
            Rule()
            Week(week, today, pastKeys, onTrip)
        }
    }
}

@Composable
private fun Week(week: CalendarWeek, today: LocalDate, pastKeys: Set<String>, onTrip: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
            week.days.forEach { day ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    when {
                        day == null -> Unit
                        day == today -> Marker(day.dayOfMonth.toString(), Ink.type.monoCaption)
                        else -> Value(day.dayOfMonth.toString(), if (day < today) Ink.colors.faint else Ink.colors.body)
                    }
                }
            }
        }
        week.spans.groupBy { it.lane }.toSortedMap().values.forEach { lane ->
            Row(Modifier.fillMaxWidth().height(LANE), verticalAlignment = Alignment.CenterVertically) {
                var column = 0
                lane.sortedBy { it.firstColumn }.forEach { span ->
                    if (span.firstColumn > column) Spacer(Modifier.weight((span.firstColumn - column).toFloat()))
                    Pill(span, span.trip.key in pastKeys, Modifier.weight((span.lastColumn - span.firstColumn + 1).toFloat())) {
                        onTrip(span.trip.key)
                    }
                    column = span.lastColumn + 1
                }
                if (column < DAYS) Spacer(Modifier.weight((DAYS - column).toFloat()))
            }
        }
    }
}

/** Rounded only at the ends where the trip itself starts or ends; a cut end runs on to the next row. */
@Composable
private fun Pill(span: CalendarSpan, past: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val open = 0.dp
    val shape = RoundedCornerShape(
        topStart = if (span.startsHere) Radius.row else open,
        bottomStart = if (span.startsHere) Radius.row else open,
        topEnd = if (span.endsHere) Radius.row else open,
        bottomEnd = if (span.endsHere) Radius.row else open,
    )
    val outline = Ink.colors.borderStrong
    val tentative = span.trip.suggested || span.trip.draft
    Box(modifier.height(LANE).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxWidth().height(20.dp)
                .then(
                    when {
                        tentative -> Modifier.drawBehind {
                            drawRoundRect(
                                outline,
                                cornerRadius = CornerRadius(Radius.row.toPx()),
                                style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                            )
                        }
                        past -> Modifier.background(Ink.colors.wash, shape)
                        else -> Modifier.background(Ink.colors.tintSoft, shape)
                    }
                )
                .clip(shape),
        ) {
            val ink = when {
                tentative -> Ink.colors.body
                past -> Ink.colors.muted
                else -> Ink.colors.tintSolid
            }
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                span.segments.forEachIndexed { index, segment ->
                    if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(outline))
                    Text(
                        segment.label,
                        Modifier.weight((segment.lastColumn - segment.firstColumn + 1).toFloat()).padding(horizontal = 4.dp),
                        style = Ink.type.eyebrow,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        }
    }
}

private val LANE = 32.dp
private const val DAYS = 7
private const val MONTHS_BACK = 12L
private const val MONTHS_AHEAD = 3L
private val WEEKDAYS = listOf("M", "T", "W", "T", "F", "S", "S")
private val MONTH_TITLE: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
