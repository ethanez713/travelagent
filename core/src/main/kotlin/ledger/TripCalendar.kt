package ledger

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** One trip's stretch within one week row; [startsHere] and [endsHere] say whether it runs on. */
data class CalendarSpan(
    val trip: TripView,
    val firstColumn: Int,
    val lastColumn: Int,
    val lane: Int,
    val startsHere: Boolean,
    val endsHere: Boolean,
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
                )
            }
            weeks += CalendarWeek(days, spans.sortedBy { it.lane })
            monday = monday.plusWeeks(1)
        }
        return weeks
    }

    private const val DAYS = 7L
}
