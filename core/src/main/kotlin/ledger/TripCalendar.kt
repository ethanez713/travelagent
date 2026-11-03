package ledger

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

data class CalendarSegment(val firstColumn: Int, val lastColumn: Int, val label: String)

/** One trip's stretch within one week row; [startsHere] and [endsHere] say whether it runs on. */
data class CalendarSpan(
    val trip: TripView,
    val firstColumn: Int,
    val lastColumn: Int,
    val lane: Int,
    val startsHere: Boolean,
    val endsHere: Boolean,
    val segments: List<CalendarSegment> = emptyList(),
)

/** Seven cells, Monday first; a cell outside the month is null. */
data class CalendarWeek(val days: List<LocalDate?>, val spans: List<CalendarSpan>)

data class CalendarMonth(val month: YearMonth, val weeks: List<CalendarWeek>)

/**
 * Trips laid over month grids. A trip with only a start is one day, and one with no start is
 * left out. Overlapping trips take separate lanes, and a trip keeps its lane in every week.
 */
object TripCalendar {

    fun months(trips: List<TripView>, from: YearMonth, through: YearMonth): List<CalendarMonth> {
        val placed = lanes(trips)
        return generateSequence(from) { it.plusMonths(1) }
            .takeWhile { it <= through }
            .map { month -> CalendarMonth(month, weeks(month, placed)) }
            .toList()
    }

    private data class Placed(val trip: TripView, val start: LocalDate, val end: LocalDate, val lane: Int)

    private fun lanes(trips: List<TripView>): List<Placed> {
        val freeFrom = mutableListOf<LocalDate>()
        return trips
            .mapNotNull { view ->
                val start = view.start ?: return@mapNotNull null
                Triple(view, start, view.end?.takeIf { it >= start } ?: start)
            }
            .sortedWith(compareBy({ it.second }, { it.third }, { it.first.trip.name }))
            .map { (view, start, end) ->
                val lane = freeFrom.indexOfFirst { it < start }.takeIf { it >= 0 } ?: freeFrom.size
                if (lane == freeFrom.size) freeFrom += end else freeFrom[lane] = end
                Placed(view, start, end, lane)
            }
    }

    private fun weeks(month: YearMonth, placed: List<Placed>): List<CalendarWeek> {
        val first = month.atDay(1)
        val last = month.atEndOfMonth()
        var monday = first.with(DayOfWeek.MONDAY)
        val weeks = mutableListOf<CalendarWeek>()
        while (monday <= last) {
            val days = (0L until DAYS).map { offset -> monday.plusDays(offset).takeIf { it in first..last } }
            val shown = days.filterNotNull()
            val spans = placed.mapNotNull { trip ->
                val from = maxOf(trip.start, shown.first())
                val to = minOf(trip.end, shown.last())
                if (from > to) null
                else CalendarSpan(
                    trip = trip.trip,
                    firstColumn = days.indexOf(from),
                    lastColumn = days.indexOf(to),
                    lane = trip.lane,
                    startsHere = from == trip.start,
                    endsHere = to == trip.end,
                    segments = rowSegments(trip, days, from, to),
                )
            }
            weeks += CalendarWeek(days, spans.sortedBy { it.lane })
            monday = monday.plusWeeks(1)
        }
        return weeks
    }

    private fun rowSegments(
        placed: Placed,
        days: List<LocalDate?>,
        from: LocalDate,
        to: LocalDate,
    ): List<CalendarSegment> = stays(placed.trip, placed.start, placed.end).mapNotNull { stay ->
        val first = maxOf(stay.from, from)
        val last = minOf(stay.to, to)
        if (first > last) null
        else CalendarSegment(
            firstColumn = days.indexOf(first),
            lastColumn = days.indexOf(last),
            label = if (first == last) stay.narrowLabel else stay.wideLabel,
        )
    }

    private fun stays(view: TripView, start: LocalDate, end: LocalDate): List<Stay> {
        val stops = boundedStops(view.stops, start, end)
        if (stops.isEmpty()) return listOf(Stay(start, end, view.title, view.title))
        val typed = !MONTH_PREFIX.containsMatchIn(view.trip.name)
        return buildList {
            for (index in stops.indices) {
                // The days before the first arrival belong to that city: that is the way there.
                val from = if (index == 0) start else stops[index].arrived
                val to = stops.getOrNull(index + 1)?.arrived?.minusDays(1) ?: end
                if (from > to) continue
                val opening = typed && isEmpty()
                val city = stops[index].city
                val code = stops[index].code
                add(Stay(from, to, if (opening) view.title else city, if (opening) view.title else code))
            }
        }
    }

    private fun boundedStops(stops: List<Stop>, start: LocalDate, end: LocalDate): List<Stop> {
        // Legs are ordered by departure, so an arrival can precede the previous stop.
        var floor = start
        return stops.filter { it.arrived <= end }.map { stop ->
            val arrived = maxOf(stop.arrived, floor)
            floor = arrived
            stop.copy(arrived = arrived)
        }
    }

    private data class Stay(val from: LocalDate, val to: LocalDate, val wideLabel: String, val narrowLabel: String)

    private const val DAYS = 7L
}
