package ledger

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * One stretch of a span that reads as one thing. A null [piece] is the whole trip under its title.
 * [opens] is false where it runs on from the day before.
 */
data class CalendarBar(
    val firstColumn: Int,
    val lastColumn: Int,
    val piece: RibbonPiece?,
    val label: String,
    val opens: Boolean = true,
)

/** One trip's stretch within one week row; [startsHere] and [endsHere] say whether it runs on. */
data class CalendarSpan(
    val trip: TripView,
    val firstColumn: Int,
    val lastColumn: Int,
    val lane: Int,
    val startsHere: Boolean,
    val endsHere: Boolean,
    val bars: List<CalendarBar> = emptyList(),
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
                    bars = bars(trip, days, from, to),
                )
            }
            weeks += CalendarWeek(days, spans.sortedBy { it.lane })
            monday = monday.plusWeeks(1)
        }
        return weeks
    }

    private fun bars(placed: Placed, days: List<LocalDate?>, from: LocalDate, to: LocalDate): List<CalendarBar> {
        val view = placed.trip
        val shown = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.toList()
        if (view.suggested || view.draft || view.ribbon.isEmpty()) {
            return listOf(CalendarBar(days.indexOf(from), days.indexOf(to), null, view.title))
        }
        val bars = mutableListOf<CalendarBar>()
        for (day in shown) {
            val piece = pieceOn(placed, day)
            val column = days.indexOf(day)
            val last = bars.lastOrNull()
            if (last != null && last.piece === piece) bars[bars.lastIndex] = last.copy(lastColumn = column)
            else {
                val opens = day == placed.start || pieceOn(placed, day.minusDays(1)) !== piece
                bars += CalendarBar(column, column, piece, label(view, piece), opens)
            }
        }
        return bars
    }

    /**
     * The ends of a trip are its way there and back, and every day between is the night it leads to.
     * A trip with no day between keeps its first day for the night, or nothing would say where it is.
     */
    private fun pieceOn(placed: Placed, day: LocalDate): RibbonPiece? {
        val ribbon = placed.trip.ribbon
        val roomy = placed.start.plusDays(1) < placed.end
        val first = ribbon.first()
        val last = ribbon.last()
        if (day == placed.start && roomy && first.isRide) return first
        if (day == placed.end && last.isRide && placed.start != placed.end) return last
        val night = ribbon.firstOrNull { day in it.nights }
        if (night != null) return night
        // A night on board belongs to the leg; a last day with no way home belongs to its last night.
        return ribbon.lastOrNull { it is RibbonPiece.Ride && (it.date ?: day) <= day && it.legs.any { leg -> leg.arrivalDate()!! >= day } }
            ?: ribbon.lastOrNull { piece -> piece.nights.any { it < day } }
            ?: first
    }

    private val RibbonPiece.isRide: Boolean get() = this is RibbonPiece.Ride || this is RibbonPiece.NoRide

    private val RibbonPiece.nights: List<LocalDate>
        get() = when (this) {
            is RibbonPiece.Nights -> nights
            is RibbonPiece.NoBed -> nights
            else -> emptyList()
        }

    private fun label(view: TripView, piece: RibbonPiece?): String = when (piece) {
        is RibbonPiece.Nights -> piece.city ?: view.title
        is RibbonPiece.NoBed -> piece.city ?: view.title
        else -> view.title
    }

    private const val DAYS = 7L
}
