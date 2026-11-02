package ledger

import java.time.LocalDate
import java.time.temporal.ChronoUnit

object Planner {
    fun propose(r: Reservation, trips: List<Trip>, ledger: Ledger, cities: Cities): Trip? {
        val span = r.effective().dateSpan ?: return null
        return trips.mapNotNull { trip ->
            val window = tripWindow(trip, ledger, cities) ?: return@mapNotNull null
            // A draft is a guess about a holiday, so only a booking next to its block is taken for it.
            val widen = if (hasTravelFiled(trip, ledger) || ledger.trips.none { it.id == trip.id }) 1L else 7L
            val widened = window.candidate.start.minusDays(widen)..window.candidate.endInclusive.plusDays(widen)
            if (!overlaps(span, widened)) null
            else Ranked(trip, window.candidate, overlaps(span, window.real))
        }.sortedWith(
            compareByDescending<Ranked> { touches(r, it.trip, cities) }
                .thenByDescending { it.realOverlap }
                .thenByDescending { overlapDays(span, it.span) }
                .thenBy { it.trip.plannedStart ?: it.span.start },
        ).firstOrNull()?.trip
    }

    fun suggest(
        unfiled: List<Reservation>,
        cities: Cities,
        takenNames: Set<String>,
    ): List<TripClusterer.Suggestion> =
        TripClusterer.suggest(unfiled, cities.places, takenNames = takenNames, cities = cities)

    private data class Ranked(val trip: Trip, val span: ClosedRange<LocalDate>, val realOverlap: Boolean)

    private data class Window(val candidate: ClosedRange<LocalDate>, val real: ClosedRange<LocalDate>)

    private fun tripWindow(trip: Trip, ledger: Ledger, cities: Cities): Window? {
        trip.plannedSpan?.let { return Window(it, it) }
        val members = ledger.reservations.filter { it.tripId == trip.id && it.filing == Filing.FILED }
        val dates = TripDates.of(trip, members, cities)
        val start = dates.start
        val end = dates.end
        if (start != null && end != null) {
            val closed = if (end < start) end..start else start..end
            return Window(closed, closed)
        }
        if (start != null && trip.plannedEnd == null) {
            val open = start..start.plusDays(TripClusterer.DEFAULT_MAX_TRIP_DAYS)
            return Window(open, start..start)
        }
        if (end != null && trip.plannedStart == null) {
            val open = end.minusDays(TripClusterer.DEFAULT_MAX_TRIP_DAYS)..end
            return Window(open, end..end)
        }
        return null
    }

    private fun hasTravelFiled(trip: Trip, ledger: Ledger): Boolean = ledger.reservations.any { r ->
        r.tripId == trip.id && r.filing == Filing.FILED && r.supersededBy == null &&
            r.effective().let { it.bookingStatus != BookingStatus.CANCELLED && it.type.isLeg }
    }

    private fun touches(r: Reservation, trip: Trip, cities: Cities): Boolean {
        val destination = trip.destination?.let(cities::cityOf) ?: return false
        val parsed = r.effective().parsed
        return listOfNotNull(cities.cityOf(parsed.fromName), cities.cityOf(parsed.toName)).any { it == destination }
    }

    private fun overlaps(a: ClosedRange<LocalDate>, b: ClosedRange<LocalDate>): Boolean =
        a.start <= b.endInclusive && b.start <= a.endInclusive

    private fun overlapDays(a: ClosedRange<LocalDate>, b: ClosedRange<LocalDate>): Long {
        val start = maxOf(a.start, b.start)
        val end = minOf(a.endInclusive, b.endInclusive)
        if (end < start) return 0
        return ChronoUnit.DAYS.between(start, end) + 1
    }
}
