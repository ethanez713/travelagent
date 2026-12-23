package ledger

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Proposes trips for reservations that no trip claims (docs/SPEC.md "Proposing a trip").
 * Suggestions only: nothing is written, and a reservation that fits no cluster stays unassigned.
 *
 * Without home, reservations chain into one cluster while each starts within [gapDays] of the
 * cluster's end. A cluster that leaves a place and never returns to it is then joined to the
 * next cluster when that one departs from where it ended, within [maxTripDays] — the round trip
 * whose two flights have no lodging between them.
 *
 * With home known, a cluster opens on the first leg that does not reach home — a leg whose
 * origin went unparsed still takes you away — and closes at the first night spent at home.
 * Arriving home and leaving again the same date is a pass-through and leaves the window open.
 * A later departure from home closes it, which proves you came back by a way nothing booked.
 * The gap rule does not apply between those legs, up to [maxTripDays]. The trip is named for
 * the city it went to, not the airport it came back through.
 *
 * A cluster needs a travel or lodging reservation. Dining, events and activities alone are a
 * night out, not a trip. A cluster of only car rentals is not one either.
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
        cities: Cities? = null,
    ): List<Suggestion> {
        val originals = reservations.associateBy { it.reservationId }
        val candidates = reservations.map { it.effective() }
            .filter { it.tripId == null && it.dateSpan != null && it.bookingStatus != BookingStatus.CANCELLED }
            .sortedBy { it.dateSpan!!.start }

        val clusters = if (cities != null && cities.home.isNotEmpty())
            clusterFromHome(candidates, cities, gapDays, maxTripDays)
        else
            chain(candidates, gapDays).let { joinRoundTrips(it, maxTripDays) }
        val viable = clusters.filter { cluster ->
            cluster.any { it.type.isTravel || it.type == ReservationType.LODGING } &&
                cluster.any { it.type != ReservationType.CAR }
        }

        val used = takenNames.toMutableSet()
        return viable.map { members ->
            val start = members.minOf { it.dateSpan!!.start }
            val end = members.maxOf { it.dateSpan!!.endInclusive }
            val where = cities?.takeIf { it.home.isNotEmpty() }?.let { awayCity(members, it) }
                ?: destination(members, places)
            val name = uniqueName(start, where, used)
            Suggestion(
                Trip(name, start, end, suggested = true),
                members.map { originals.getValue(it.reservationId) },
            )
        }
    }

    private fun clusterFromHome(
        sorted: List<Reservation>,
        cities: Cities,
        gapDays: Long,
        maxTripDays: Long,
    ): List<List<Reservation>> {
        // Unparsed times sort a same-day arrival and departure either way; the shared date
        // is what makes it a connection.
        val arrivalsHome = sorted.filter { arrivesHome(it, cities) }.map { it.dateSpan!!.endInclusive }.toSet()
        val departuresHome = sorted.filter { departsHome(it, cities) }.map { it.dateSpan!!.start }.toSet()
        val passThrough = arrivalsHome intersect departuresHome

        val windows = mutableListOf<ClosedRange<LocalDate>>()
        var openStart: LocalDate? = null
        for (r in sorted) {
            val start = r.dateSpan!!.start
            val opened = openStart
            if (opened != null && ChronoUnit.DAYS.between(opened, start) > maxTripDays) {
                windows += opened..opened.plusDays(maxTripDays)
                openStart = null
            }
            val current = openStart
            if (current == null) {
                if (leavesHome(r, cities)) openStart = start
            } else if (arrivesHome(r, cities) && r.dateSpan!!.endInclusive !in passThrough) {
                val end = minOf(r.dateSpan!!.endInclusive, current.plusDays(maxTripDays))
                windows += current..end
                openStart = null
            } else if (start > current && departsHome(r, cities) && start !in passThrough) {
                // Leaving home again on a later day proves you came back by a way nothing booked.
                // Same-day legs carry no order when their times went unparsed, and a duplicate
                // of the outbound leaves home too, so neither may split the trip.
                windows += current..maxOf(current, start.minusDays(1))
                openStart = start
            }
        }
        val stillOpen = openStart
        if (stillOpen != null) {
            val cap = stillOpen.plusDays(maxTripDays)
            val end = sorted
                .filter { ChronoUnit.DAYS.between(stillOpen, it.dateSpan!!.start) <= maxTripDays }
                .maxOf { minOf(it.dateSpan!!.endInclusive, cap) }
            windows += stillOpen..end
        }

        val claimed = mutableSetOf<String>()
        val homeClusters = mutableListOf<List<Reservation>>()
        for (window in windows) {
            val members = sorted.filter { r ->
                r.reservationId !in claimed && rangesOverlap(r.dateSpan!!, window)
            }
            if (members.isNotEmpty()) {
                members.forEach { claimed += it.reservationId }
                homeClusters += members
            }
        }
        val residual = sorted.filter { it.reservationId !in claimed }
        val rest = chain(residual, gapDays).let { joinRoundTrips(it, maxTripDays) }
        if (homeClusters.isEmpty()) return rest
        return (homeClusters + rest).sortedBy { group -> group.minOf { it.dateSpan!!.start } }
    }

    private fun leavesHome(r: Reservation, cities: Cities): Boolean =
        r.type.isLeg && !cities.isHome(r.parsed.toName)

    private fun departsHome(r: Reservation, cities: Cities): Boolean =
        r.type.isLeg && cities.isHome(r.parsed.fromName) && !cities.isHome(r.parsed.toName)

    private fun arrivesHome(r: Reservation, cities: Cities): Boolean =
        r.type.isLeg && cities.isHome(r.parsed.toName) && !cities.isHome(r.parsed.fromName)

    private fun rangesOverlap(a: ClosedRange<LocalDate>, b: ClosedRange<LocalDate>): Boolean =
        a.start <= b.endInclusive && b.start <= a.endInclusive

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

    /**
     * The away city the trip spends the most nights in, counted between one leg's arrival and
     * the next leg's departure; ties go to the earliest. With no night between legs it is the
     * city the legs reach most often, skipping home and same-day connections, and a trip whose
     * only legs come home is named for where they left from.
     */
    private fun awayCity(members: List<Reservation>, cities: Cities): String? {
        val legs = members.filter { it.type.isLeg }.sortedBy { it.dateSpan!!.start }
        val city = cityOfMostNights(legs, cities) ?: cityReachedMostOften(legs, cities) ?: return null
        return city.split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.titlecase() } }
    }

    private fun cityOfMostNights(legs: List<Reservation>, cities: Cities): String? {
        val nights = linkedMapOf<String, Long>()
        legs.zipWithNext { leg, next ->
            val city = cities.cityOf(leg.parsed.toName)
            val arrived = (leg.end ?: leg.start)?.date
            val left = next.start?.date
            if (city != null && arrived != null && left != null && !cities.isHome(leg.parsed.toName)) {
                nights.merge(city, ChronoUnit.DAYS.between(arrived, left).coerceAtLeast(0), Long::plus)
            }
        }
        return nights.entries.filter { it.value > 0 }.maxByOrNull { it.value }?.key
    }

    private fun cityReachedMostOften(legs: List<Reservation>, cities: Cities): String? {
        val reached = legs.filterIndexed { i, leg ->
            val next = legs.getOrNull(i + 1)
            val connects = next != null && next.start?.date == (leg.end ?: leg.start)?.date &&
                cities.cityOf(next.parsed.fromName) == cities.cityOf(leg.parsed.toName)
            !connects && !cities.isHome(leg.parsed.toName)
        }.mapNotNull { cities.cityOf(it.parsed.toName) }
        val counts = reached.groupingBy { it }.eachCount()
        return reached.distinct().maxByOrNull { counts.getValue(it) }
            ?: legs.mapNotNull { cities.cityOf(it.parsed.fromName) }.firstOrNull { !cities.isHome(it) }
    }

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
