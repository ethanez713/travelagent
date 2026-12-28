package com.ezhou.travelagent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import ledger.CalendarBar
import ledger.CalendarMonth
import ledger.CalendarSpan
import ledger.CalendarWeek
import ledger.Dashboard
import ledger.RibbonPiece
import ledger.TripCalendar
import ledger.TripView
import ledger.spanText

/** Trips over month grids, with a year behind this month to scroll back into. */
@Composable
fun CalendarScreen(dashboard: Dashboard, nav: Nav) {
    val today = Today
    val months = remember(dashboard, today) {
        val thisMonth = YearMonth.from(today)
        val lastTrip = dashboard.upcoming.mapNotNull { it.end ?: it.start }.maxOrNull()?.let(YearMonth::from)
        TripCalendar.months(
            dashboard.upcoming + dashboard.past,
            from = thisMonth.minusMonths(MONTHS_BACK),
            through = maxOf(thisMonth.plusMonths(MONTHS_AHEAD), lastTrip ?: thisMonth),
        )
    }
    val past = remember(dashboard) { dashboard.past.map { it.key }.toSet() }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = MONTHS_BACK.toInt())
    val scope = rememberCoroutineScope()
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = chosen?.let(dashboard::trip)

    Column(Modifier.fillMaxSize()) {
        TopBar("Calendar") {
            Box(Modifier.padding(end = 10.dp)) {
                AppButton("Today", height = 30.dp) { scope.launch { list.animateScrollToItem(MONTHS_BACK.toInt()) } }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.side).clearAndSetSemantics { }) {
            WEEKDAYS.forEach { day -> Text(day, Modifier.weight(1f), Colors.muted, style = Type.tiny, textAlign = TextAlign.Center) }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = list,
            contentPadding = PaddingValues(start = Space.side, end = Space.side, bottom = 16.dp),
        ) {
            items(months, key = { it.month.toString() }) { month ->
                MonthGrid(month, past, selected?.key) { view -> if (view.key == chosen) nav.trip(view.key) else chosen = view.key }
            }
        }
        if (selected != null) {
            Row(
                Modifier.fillMaxWidth().background(Colors.surface).clickable { nav.trip(selected.key) }.heightIn(min = 50.dp)
                    .padding(horizontal = Space.side, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Line(selected.title, Type.row)
                    val state = when {
                        selected.draft -> "draft"
                        selected.suggested -> "suggested"
                        else -> listOf(if (selected.total > 0) "${selected.done} of ${selected.total}" else "", selected.openLine())
                            .filter { it.isNotEmpty() }.joinToString(", ")
                    }
                    Meta(listOf(selected.spanText(today), state).filter { it.isNotEmpty() }.joinToString(", "), maxLines = 2)
                }
                AppButton("Open", kind = ButtonKind.PRIMARY) { nav.trip(selected.key) }
            }
        }
    }
}

@Composable
private fun MonthGrid(month: CalendarMonth, past: Set<String>, selected: String?, onTrip: (TripView) -> Unit) {
    val name = month.month
    val dated = name.month == Month.JANUARY || name.year != Today.year
    Column {
        Line(
            name.format(if (dated) MONTH_YEAR else MONTH), Type.month,
            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp).semantics { heading() },
        )
        month.weeks.forEach { week -> Week(week, past, selected, onTrip) }
    }
}

@Composable
private fun Week(week: CalendarWeek, past: Set<String>, selected: String?, onTrip: (TripView) -> Unit) {
    val today = Today
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val column = maxWidth / DAYS
        Column(Modifier.padding(bottom = if (week.spans.isEmpty()) 0.dp else 2.dp)) {
            Row {
                week.days.forEachIndexed { index, day ->
                    Box(Modifier.width(column).heightIn(min = 22.dp), contentAlignment = Alignment.Center) {
                        if (day != null) DayNumber(day, day == today, weekend = index >= 5)
                    }
                }
            }
            week.spans.groupBy { it.lane }.toSortedMap().values.forEach { lane ->
                Box(Modifier.fillMaxWidth().padding(bottom = 1.dp)) {
                    lane.forEach { span -> Span(span, week, column, span.trip.key in past, span.trip.key == selected, onTrip) }
                }
            }
        }
    }
}

@Composable
private fun DayNumber(day: LocalDate, isToday: Boolean, weekend: Boolean) {
    val number = day.dayOfMonth.toString()
    if (!isToday) return Line(number, Type.meta, if (weekend) Colors.muted else Colors.text)
    Box(
        Modifier.sizeIn(minWidth = 20.dp, minHeight = 20.dp).background(Colors.primary, CircleShape)
            .semantics { contentDescription = "today, $number" },
        contentAlignment = Alignment.Center,
    ) { Line(number, Type.metaStrong, Colors.onPrimary) }
}

/** One trip's stretch of a week. Its bars are one target, as tall as a finger, over the numbers above it. */
@Composable
private fun Span(span: CalendarSpan, week: CalendarWeek, column: Dp, past: Boolean, selected: Boolean, onTrip: (TripView) -> Unit) {
    val view = span.trip
    val spoken = "${view.title}, ${view.spanText(Today)}" + if (view.draft) ", draft" else if (view.suggested) ", suggested" else ""
    Box(
        Modifier.padding(start = column * span.firstColumn).width(column * (span.lastColumn - span.firstColumn + 1)).overhang(BAR)
            .clickable(interactionSource = null, indication = null) { onTrip(view) }
            .clearAndSetSemantics {
                contentDescription = spoken
                onClick("Select") { onTrip(view); true }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val tones = cityTones(view.ribbon, Colors.cities)
        Row {
            span.bars.forEach { bar ->
                val width = column * (bar.lastColumn - bar.firstColumn + 1)
                Box(Modifier.width(width).padding(horizontal = 1.dp)) {
                    Bar(bar, view, week, tones, past, selected, width - 2.dp)
                }
            }
        }
    }
}

@Composable
private fun Bar(
    bar: CalendarBar,
    view: TripView,
    week: CalendarWeek,
    tones: Map<String?, Color>,
    past: Boolean,
    selected: Boolean,
    width: Dp,
) {
    val shape = RoundedCornerShape(Radius.bar)
    val frame = Modifier.width(width).height(BAR).clip(shape)
    val firstDay = week.days[bar.firstColumn]
    // A stay that runs on from the row above is not named again, except where a month opens.
    fun opensHere(nights: List<LocalDate>) = nights.firstOrNull() == firstDay || firstDay?.dayOfMonth == 1
    when (val piece = bar.piece) {
        null -> Dashed(frame, if (selected) Colors.text else Colors.faint) {
            val state = if (view.draft) "draft" else if (view.suggested) "suggested" else null
            Fitting(listOfNotNull(state?.let { "${bar.label}, $it" }, bar.label), width, Type.tinyStrong, Colors.muted, INSET)
        }
        is RibbonPiece.Ride -> Solid(frame, if (past) Colors.control else Colors.leg, center = true) {
            Glyph(typeIcon(piece.type), if (past) Colors.muted else Colors.onTile, 12.dp)
        }
        is RibbonPiece.NoRide -> Dashed(frame, Colors.gap, center = true) { Glyph(R.drawable.ic_plane, Colors.gap, 12.dp) }
        is RibbonPiece.Break -> Dashed(frame, Colors.gap, center = true) { Glyph(R.drawable.ic_repeat, Colors.gap, 12.dp) }
        is RibbonPiece.Nights -> Solid(frame, if (past) Colors.control else tones[piece.city] ?: Colors.cities.first()) {
            if (opensHere(piece.nights)) Fitting(listOf(bar.label), width, Type.tinyStrong, if (past) Colors.muted else Colors.onTile, INSET)
        }
        is RibbonPiece.NoBed -> {
            val tint = if (past) Colors.muted else if (piece.unclear) Colors.soon else Colors.gap
            val state = if (piece.unclear) "unclear" else "no bed"
            Dashed(frame, tint) {
                if (opensHere(piece.nights)) Fitting(listOf("${bar.label}, $state", state, "bed"), width, Type.tinyStrong, tint, INSET)
            }
        }
    }
    if (selected && bar.piece != null) Spacer(Modifier.padding(top = BAR - 2.dp).width(width).height(2.dp).background(Colors.text))
}

@Composable
private fun Solid(frame: Modifier, color: Color, center: Boolean = false, content: @Composable () -> Unit) =
    Box(frame.background(color), contentAlignment = if (center) Alignment.Center else Alignment.CenterStart) { content() }

@Composable
private fun Dashed(frame: Modifier, color: Color, center: Boolean = false, content: @Composable () -> Unit) =
    Box(frame.dashedBorder(color, width = 1.dp), contentAlignment = if (center) Alignment.Center else Alignment.CenterStart) { content() }

private val BAR = 18.dp
private val INSET = 4.dp
private const val DAYS = 7
private const val MONTHS_BACK = 12L
private const val MONTHS_AHEAD = 3L
private val WEEKDAYS = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
private val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)
private val MONTH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
