package ledger

import java.time.LocalDate
import java.time.LocalTime

/** One thing on a day of a trip: a booking, or a hole that has a date. */
sealed interface DayRow {
    /** [pending] when it is proposed to the trip and not yet on it. */
    data class Booking(val reservation: Reservation, val pending: Boolean = false) : DayRow

    data class NoBed(
        val nights: List<LocalDate>,
        val city: String?,
        val unclear: Boolean,
        /** The stay that ends as the hole opens, and the leg that closes it. */
        val before: Reservation?,
        val after: Reservation?,
    ) : DayRow

    data class NoRide(val item: ChecklistItem, val unclear: Boolean) : DayRow

    data class Break(val text: String) : DayRow
}

/** [date] is null for the bookings that carry none. */
data class TripDay(val date: LocalDate?, val rows: List<DayRow>)

/** The trip in the order you live it. A cancelled or replaced booking has no day: see [TripView.setAside]. */
fun TripView.days(): List<TripDay> {
    val dated = mutableMapOf<LocalDate?, MutableList<Pair<LocalTime, DayRow>>>()
    fun add(date: LocalDate?, time: LocalTime, row: DayRow) {
        dated.getOrPut(date) { mutableListOf() } += time to row
    }
    val counted = members.filter { it.standing == null } + background.filter { it.standing == null }
    // A suggested trip's pending bookings are its members, already listed.
    val waiting = if (suggested) emptyList() else pending
    counted.forEach { add(it.day, it.time, DayRow.Booking(it)) }
    waiting.forEach { add(it.day, it.time, DayRow.Booking(it, pending = true)) }

    ribbon.forEachIndexed { index, piece ->
        when (piece) {
            is RibbonPiece.NoBed -> add(
                piece.nights.first(), LocalTime.MAX,
                DayRow.NoBed(
                    piece.nights, piece.city, piece.unclear,
                    before = (ribbon.getOrNull(index - 1) as? RibbonPiece.Nights)?.stay,
                    after = (ribbon.getOrNull(index + 1) as? RibbonPiece.Ride)?.legs?.first(),
                ),
            )
            is RibbonPiece.NoRide -> {
                val leaving = piece.item == ChecklistItem.GETTING_THERE
                add(if (leaving) start else end, if (leaving) LocalTime.MIN else LocalTime.MAX, DayRow.NoRide(piece.item, piece.unclear))
            }
            is RibbonPiece.Break ->
                if (piece.link == RibbonPiece.Break.Link.OPEN) add(piece.date, LocalTime.MIN, DayRow.Break(piece.text))
            is RibbonPiece.Ride, is RibbonPiece.Nights -> Unit
        }
    }
    return dated.entries
        .sortedWith(compareBy(nullsLast()) { it.key })
        .map { (date, rows) -> TripDay(date, rows.sortedBy { it.first }.map { it.second }) }
}

/** Cancelled and replaced bookings: findable, and no longer counted. */
val TripView.setAside: List<Reservation>
    get() = members.filter { it.standing != null }.sortedBy { it.effective().dateSpan?.start }

private val Reservation.day: LocalDate? get() = effective().dateSpan?.start

private val Reservation.time: LocalTime
    get() {
        val at = effective().parsed.let { it.start ?: it.end }
        return when {
            at?.precision == Precision.DATETIME -> at.value.toLocalTime()
            effective().type == ReservationType.LODGING -> USUAL_CHECK_IN
            else -> LocalTime.NOON
        }
    }

/** Where a stay with no check-in time sits among the day's timed bookings. */
private val USUAL_CHECK_IN: LocalTime = LocalTime.of(15, 0)
