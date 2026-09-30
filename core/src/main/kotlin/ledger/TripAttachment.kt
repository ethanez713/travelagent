package ledger

import java.time.LocalDate

/**
 * Attachment is by date overlap alone: there is no clusterer, and it never consults `Places`,
 * so a flight to the wrong city attaches happily. A reservation overlapping no trip is simply
 * unassigned, and one overlapping several goes to whichever it overlaps most. The version that
 * reads places and home locations is SPEC.md P3, Phase 5.
 */
object TripAttachment {

    const val DEFAULT_WINDOW_DAYS = 1L

    fun attach(
        reservations: List<Reservation>,
        trips: List<Trip>,
        windowDays: Long = DEFAULT_WINDOW_DAYS,
    ): List<Reservation> = reservations.map { reservation ->
        reservation.copy(tripName = bestTrip(reservation, trips, windowDays)?.name)
    }

    fun bestTrip(reservation: Reservation, trips: List<Trip>, windowDays: Long): Trip? {
        val span = reservation.dateSpan ?: return null
        return trips
            .mapNotNull { trip ->
                val window = trip.span?.widened(windowDays) ?: return@mapNotNull null
                val days = overlapDays(span, window)
                if (days > 0) trip to days else null
            }
            .sortedWith(compareByDescending<Pair<Trip, Long>> { it.second }
                .thenBy { it.first.startDate }
                .thenBy { it.first.name })
            .firstOrNull()?.first
    }

    private fun overlapDays(a: ClosedRange<LocalDate>, b: ClosedRange<LocalDate>): Long {
        val from = maxOf(a.start, b.start)
        val to = minOf(a.endInclusive, b.endInclusive)
        return if (to < from) 0 else java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1
    }
}

internal fun ClosedRange<LocalDate>.widened(days: Long): ClosedRange<LocalDate> =
    start.minusDays(days)..endInclusive.plusDays(days)
