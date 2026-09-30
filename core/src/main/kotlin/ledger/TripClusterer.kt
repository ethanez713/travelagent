package ledger

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Proposes trips for reservations that no `Trips` row claims (SPEC.md P3). Suggestions only:
 * nothing is written, and a reservation that fits no cluster stays unassigned.
 *
 * Reservations chain into one cluster while each starts within [gapDays] of the cluster's end.
 * A cluster that leaves a place and never returns to it is then joined to the next cluster when
 * that one departs from where it ended, within [maxTripDays] — the round trip whose two flights
 * have no lodging between them. Without home locations that leg-matching is the only signal for
 * "this started and ended at home".
 *
 * A cluster needs a travel or lodging reservation. Dining, events and activities alone are a
 * night out, not a trip.
 */
object TripClusterer {

    const val DEFAULT_GAP_DAYS = 1L
    const val DEFAULT_MAX_TRIP_DAYS = 45L

    data class Suggestion(val trip: Trip, val members: List<Reservation>)

    fun suggest(
        reservations: List<Reservation>,
        places: PlaceDirectory,
        takenNames: Set<String> = emptySet(),
        gapDays: Long = DEFAULT_GAP_DAYS,
        maxTripDays: Long = DEFAULT_MAX_TRIP_DAYS,
    ): List<Suggestion> {
        val candidates = reservations
            .filter { it.tripName == null && it.dateSpan != null && it.bookingStatus != BookingStatus.CANCELLED }
            .sortedBy { it.dateSpan!!.start }

        val clusters = chain(candidates, gapDays)
            .let { joinRoundTrips(it, maxTripDays) }
            .filter { cluster -> cluster.any { it.type.isTravel || it.type == ReservationType.LODGING } }

        val used = takenNames.toMutableSet()
        return clusters.map { members ->
            val start = members.minOf { it.dateSpan!!.start }
            val end = members.maxOf { it.dateSpan!!.endInclusive }
            val name = uniqueName(start, destination(members, places), used)
            Suggestion(Trip(name, start, end, suggested = true), members)
        }
    }

    private fun chain(sorted: List<Reservation>, gapDays: Long): List<List<Reservation>> {
        val clusters = mutableListOf<MutableList<Reservation>>()
        var end: LocalDate? = null
        for (r in sorted) {
            val span = r.dateSpan!!
            val current = clusters.lastOrNull()
            if (current != null && end != null && span.start <= end.plusDays(gapDays)) {
                current += r
                end = maxOf(end, span.endInclusive)
            } else {
                clusters += mutableListOf(r)
                end = span.endInclusive
            }
        }
        return clusters
    }

    private fun joinRoundTrips(clusters: List<List<Reservation>>, maxTripDays: Long): List<List<Reservation>> {
        val joined = mutableListOf<List<Reservation>>()
        var i = 0
        while (i < clusters.size) {
            var current = clusters[i]
            while (i + 1 < clusters.size && openDestination(current)?.let { it == departsFrom(clusters[i + 1]) } == true &&
                daysBetween(current, clusters[i + 1]) <= maxTripDays
            ) {
                current = current + clusters[++i]
            }
            joined += current
            i++
        }
        return joined
    }

    private fun travelLegs(cluster: List<Reservation>) =
        cluster.filter { it.type.isTravel && it.fromPlaceId != null && it.toPlaceId != null }
            .sortedBy { it.start?.value }

    /** Where the cluster's travel ends up when it never returned to its first departure point. */
    private fun openDestination(cluster: List<Reservation>): String? {
        val legs = travelLegs(cluster)
        val first = legs.firstOrNull() ?: return null
        val last = legs.last()
        return last.toPlaceId?.takeIf { it != first.fromPlaceId }
    }

    private fun departsFrom(cluster: List<Reservation>): String? = travelLegs(cluster).firstOrNull()?.fromPlaceId

    private fun daysBetween(a: List<Reservation>, b: List<Reservation>): Long =
        ChronoUnit.DAYS.between(a.minOf { it.dateSpan!!.start }, b.maxOf { it.dateSpan!!.endInclusive })

    private fun destination(members: List<Reservation>, places: PlaceDirectory): String? {
        val byId = places.places.associateBy { it.placeId }
        val firstLeg = travelLegs(members).firstOrNull() ?: members.minByOrNull { it.dateSpan!!.start }!!
        val place = byId[firstLeg.toPlaceId]
        return place?.let { it.city ?: it.name }
            ?: firstLeg.parsed.toName?.substringBefore(" - ")?.trim()?.takeIf { it.isNotEmpty() }
            ?: firstLeg.title.takeIf { it.isNotBlank() }
    }

    private fun uniqueName(start: LocalDate, destination: String?, used: MutableSet<String>): String {
        val base = listOfNotNull(start.format(MONTH), destination).joinToString(" ")
        var name = base
        var n = 2
        while (!used.add(name)) name = "$base ${n++}"
        return name
    }

    private val MONTH = DateTimeFormatter.ofPattern("yyyy-MM")
}
