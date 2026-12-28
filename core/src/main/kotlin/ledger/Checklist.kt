package ledger

import java.time.LocalDate

object TripDates {
    data class Span(val start: LocalDate?, val end: LocalDate?)

    fun of(trip: Trip, members: List<Reservation>, cities: Cities): Span {
        val active = activeMembers(members)
        val legs = travelLegs(active)
        val start = legLeavingHome(legs, cities) ?: trip.plannedStart
        val end = legReachingHome(legs, cities) ?: trip.plannedEnd
        if (start != null || end != null) return Span(start, end)
        val spans = active
            .filter { it.effective().type != ReservationType.CAR }
            .mapNotNull { it.effective().dateSpan }
        return Span(spans.minOfOrNull { it.start }, spans.maxOfOrNull { it.endInclusive })
    }
}

data class ItemResult(
    val item: ChecklistItem?,
    val state: State,
    val evidence: List<Reservation>,
    val detail: String,
    val customId: String? = null,
    /** The nights a missing [ChecklistItem.BEDS] leaves uncovered. */
    val nights: List<LocalDate> = emptyList(),
    /** The breaks a missing [ChecklistItem.CONNECTIONS] names, one per break. */
    val gaps: List<String> = emptyList(),
) {
    enum class State { DONE, MISSING, NOT_NEEDED, HANDLED, UNKNOWN }
}

data class TripChecklist(val items: List<ItemResult>)

object Checklist {
    fun evaluate(trip: Trip, members: List<Reservation>, cities: Cities): TripChecklist {
        val active = activeMembers(members)
        if (trip.plannedStart == null && trip.plannedEnd == null && active.isEmpty()) return TripChecklist(emptyList())
        val span = TripDates.of(trip, members, cities)
        val legs = travelLegs(active)
        val standard = ChecklistItem.entries.map { item ->
            val raw = when (item) {
                ChecklistItem.GETTING_THERE -> gettingThere(legs, cities)
                ChecklistItem.GETTING_BACK -> gettingBack(legs, cities)
                ChecklistItem.BEDS -> beds(span, active, legs)
                ChecklistItem.CONNECTIONS -> connections(legs, cities)
                ChecklistItem.GETTING_AROUND -> gettingAround(active)
            }
            applyMark(item, trip.marks[item], raw, legs, cities)
        }
        val custom = trip.customItems.map { item ->
            ItemResult(
                item = null,
                state = if (item.done) ItemResult.State.DONE else ItemResult.State.MISSING,
                evidence = emptyList(),
                detail = item.label,
                customId = item.id,
            )
        }
        return TripChecklist(standard + custom)
    }
}

internal fun activeMembers(members: List<Reservation>): List<Reservation> = members.filter {
    it.supersededBy == null && it.effective().bookingStatus != BookingStatus.CANCELLED
}

internal fun travelLegs(active: List<Reservation>): List<Reservation> = active
    .filter { it.effective().type.isLeg }
    .sortedWith(compareBy(nullsLast()) { it.effective().start?.value ?: it.effective().end?.value })

private fun legLeavingHome(legs: List<Reservation>, cities: Cities): LocalDate? {
    if (cities.home.isEmpty()) return null
    return legs.filter { cities.isHome(it.effective().parsed.fromName) }
        .mapNotNull { it.departureDate() }
        .minOrNull()
}

private fun legReachingHome(legs: List<Reservation>, cities: Cities): LocalDate? {
    if (cities.home.isEmpty()) return null
    return legs.filter { cities.isHome(it.effective().parsed.toName) }
        .mapNotNull { it.arrivalDate() }
        .maxOrNull()
}

internal fun Reservation.departureDate(): LocalDate? {
    val parsed = effective().parsed
    return parsed.start?.date ?: parsed.end?.date
}

internal fun Reservation.arrivalDate(): LocalDate? {
    val parsed = effective().parsed
    return parsed.end?.date ?: parsed.start?.date
}

/**
 * Nights or breaks to store on a new mark: what [current] still lists, plus anything [previous]
 * already settled. Getting there, getting back, and getting around name nothing, so the mark
 * keeps settling the whole item.
 */
fun coversFor(item: ChecklistItem, current: ItemResult, previous: Mark?): List<String> {
    if (item != ChecklistItem.BEDS && item != ChecklistItem.CONNECTIONS) return emptyList()
    val fresh = if (item == ChecklistItem.BEDS) current.nights.map { it.toString() } else current.gaps
    return ((previous?.covers).orEmpty() + fresh).distinct()
}

private fun applyMark(
    item: ChecklistItem,
    mark: Mark?,
    raw: ItemResult,
    legs: List<Reservation>,
    cities: Cities,
): ItemResult {
    if (mark == null) return raw
    // Empty covers is a whole-item ruling: ledgers written before a mark named what it covered, and the other items.
    if (mark.covers.isEmpty()) return marked(item, mark)
    return when (item) {
        ChecklistItem.BEDS -> applyBedCovers(mark, raw)
        ChecklistItem.CONNECTIONS -> applyConnectionCovers(mark, raw, legs, cities)
        else -> marked(item, mark)
    }
}

private fun applyBedCovers(mark: Mark, raw: ItemResult): ItemResult {
    if (raw.nights.isEmpty()) {
        return if (raw.state == ItemResult.State.DONE) marked(ChecklistItem.BEDS, mark) else raw
    }
    val covered = mark.covers.toSet()
    val uncovered = raw.nights.filter { it.toString() !in covered }
    if (uncovered.isEmpty()) return marked(ChecklistItem.BEDS, mark)
    return missing(ChecklistItem.BEDS, uncovered.joinToString(", ")).copy(nights = uncovered)
}

private fun applyConnectionCovers(
    mark: Mark,
    raw: ItemResult,
    legs: List<Reservation>,
    cities: Cities,
): ItemResult {
    if (raw.gaps.isEmpty()) {
        return if (raw.state == ItemResult.State.DONE) marked(ChecklistItem.CONNECTIONS, mark) else raw
    }
    val covered = mark.covers.toSet()
    val uncovered = raw.gaps.filter { it !in covered }
    if (uncovered.isNotEmpty()) {
        return missing(ChecklistItem.CONNECTIONS, uncovered.joinToString("; ")).copy(gaps = uncovered)
    }
    if (legLinks(legs, cities).unresolved) return unknown(ChecklistItem.CONNECTIONS, "a city does not resolve")
    return marked(ChecklistItem.CONNECTIONS, mark)
}

private fun marked(item: ChecklistItem, mark: Mark): ItemResult = ItemResult(
    item = item,
    state = if (mark.kind == Mark.Kind.NOT_NEEDED) ItemResult.State.NOT_NEEDED else ItemResult.State.HANDLED,
    evidence = emptyList(),
    detail = mark.note.orEmpty(),
)

private fun gettingThere(legs: List<Reservation>, cities: Cities): ItemResult {
    if (cities.home.isEmpty()) {
        return if (legs.isEmpty()) missing(ChecklistItem.GETTING_THERE, "no travel is filed")
        else done(ChecklistItem.GETTING_THERE, legs)
    }
    val departing = legs.filter { cities.isHome(it.effective().parsed.fromName) }
    if (departing.isNotEmpty()) return done(ChecklistItem.GETTING_THERE, departing)
    if (legs.any { cities.cityOf(it.effective().parsed.fromName) == null }) {
        return unknown(ChecklistItem.GETTING_THERE, "a departure city does not resolve")
    }
    return missing(ChecklistItem.GETTING_THERE, "nothing booked leaving home")
}

private fun gettingBack(legs: List<Reservation>, cities: Cities): ItemResult {
    if (cities.home.isEmpty()) return backWithoutHome(legs, cities)
    val arriving = legs.filter { cities.isHome(it.effective().parsed.toName) }
    if (arriving.isNotEmpty()) return done(ChecklistItem.GETTING_BACK, arriving)
    if (legs.any { cities.cityOf(it.effective().parsed.toName) == null }) {
        return unknown(ChecklistItem.GETTING_BACK, "an arrival city does not resolve")
    }
    return missing(ChecklistItem.GETTING_BACK, "nothing booked back home")
}

private fun backWithoutHome(legs: List<Reservation>, cities: Cities): ItemResult {
    if (legs.isEmpty()) return missing(ChecklistItem.GETTING_BACK, "no travel is filed")
    val origin = cities.cityOf(legs.first().effective().parsed.fromName)
        ?: return unknown(ChecklistItem.GETTING_BACK, "the first departure city does not resolve")
    val later = legs.drop(1)
    val returning = later.filter { cities.cityOf(it.effective().parsed.toName) == origin }
    if (returning.isNotEmpty()) return done(ChecklistItem.GETTING_BACK, returning)
    if (later.any { cities.cityOf(it.effective().parsed.toName) == null }) {
        return unknown(ChecklistItem.GETTING_BACK, "an arrival city does not resolve")
    }
    return missing(ChecklistItem.GETTING_BACK, "no leg returns to ${origin}")
}

private fun beds(span: TripDates.Span, active: List<Reservation>, legs: List<Reservation>): ItemResult {
    val start = span.start ?: return unknown(ChecklistItem.BEDS, "the trip has no start or end")
    val end = span.end ?: return unknown(ChecklistItem.BEDS, "the trip has no start or end")
    if (end < start) return unknown(ChecklistItem.BEDS, "the trip has no start or end")
    val nights = mutableListOf<LocalDate>()
    var cursor = start
    while (cursor < end) {
        nights += cursor
        cursor = cursor.plusDays(1)
    }
    if (nights.isEmpty()) return done(ChecklistItem.BEDS, emptyList())

    val stays = active.filter { it.effective().type == ReservationType.LODGING }
    val covered = mutableSetOf<LocalDate>()
    val evidence = mutableListOf<Reservation>()
    var incompleteStay = false
    for (stay in stays) {
        val parsed = stay.effective().parsed
        when (val stayed = coverNights(parsed.start?.date, parsed.end?.date, start, end, covered)) {
            null -> incompleteStay = true
            true -> evidence += stay
            false -> Unit
        }
    }
    for (leg in legs) {
        val onBoard = overnightNights(leg)
        if (onBoard.any { it >= start && it < end }) {
            covered += onBoard
            evidence += leg
        }
    }
    val missingNights = nights.filter { it !in covered }
    return when {
        missingNights.isEmpty() -> done(ChecklistItem.BEDS, evidence)
        incompleteStay -> unknown(ChecklistItem.BEDS, "a stay is missing a check-in or check-out")
        else -> missing(ChecklistItem.BEDS, missingNights.joinToString(", ")).copy(nights = missingNights)
    }
}

private fun coverNights(
    checkIn: LocalDate?,
    checkOut: LocalDate?,
    start: LocalDate,
    end: LocalDate,
    covered: MutableSet<LocalDate>,
): Boolean? {
    val first = checkIn ?: return null
    val last = checkOut ?: return null
    var night = first
    var used = false
    while (night < last) {
        if (night >= start && night < end) {
            covered += night
            used = true
        }
        night = night.plusDays(1)
    }
    return used
}

private fun overnightNights(leg: Reservation): Set<LocalDate> {
    val parsed = leg.effective().parsed
    val departure = parsed.start?.date ?: return emptySet()
    val arrival = parsed.end?.date ?: return emptySet()
    if (!arrival.isAfter(departure)) return emptySet()
    val nights = mutableSetOf<LocalDate>()
    var day = departure
    while (day < arrival) {
        nights += day
        day = day.plusDays(1)
    }
    return nights
}

/** Two legs in a row that do not meet; [text] is how [ItemResult.gaps] names it. */
internal data class LinkBreak(val text: String, val next: Reservation)

private data class LegLinks(val breaks: List<LinkBreak>, val unclear: Set<String>) {
    val unresolved: Boolean get() = unclear.isNotEmpty()
}

internal fun linkBreaks(legs: List<Reservation>, cities: Cities): List<LinkBreak> = legLinks(legs, cities).breaks

/** The legs that may or may not start where the one before ended. */
internal fun unclearLinks(legs: List<Reservation>, cities: Cities): Set<String> = legLinks(legs, cities).unclear

private fun connections(legs: List<Reservation>, cities: Cities): ItemResult {
    if (legs.isEmpty()) return missing(ChecklistItem.CONNECTIONS, "no travel is filed")
    val found = legLinks(legs, cities)
    return when {
        found.breaks.isNotEmpty() ->
            missing(ChecklistItem.CONNECTIONS, found.breaks.joinToString("; ") { it.text })
                .copy(gaps = found.breaks.map { it.text })
        found.unresolved -> unknown(ChecklistItem.CONNECTIONS, "a city does not resolve")
        else -> done(ChecklistItem.CONNECTIONS, legs)
    }
}

private fun legLinks(legs: List<Reservation>, cities: Cities): LegLinks {
    val ends = legs.map { leg ->
        val parsed = leg.effective().parsed
        cities.cityOf(parsed.fromName) to cities.cityOf(parsed.toName)
    }
    val breaks = mutableListOf<LinkBreak>()
    val unclear = mutableSetOf<String>()
    for (index in 1 until ends.size) {
        val arrived = ends[index - 1].second
        val departed = ends[index].first
        when {
            arrived == null || departed == null -> unclear += legs[index].reservationId
            arrived != departed -> breaks += LinkBreak(
                "arrive " + shortPlace(legs[index - 1].effective().parsed.toName) +
                    ", leave from " + shortPlace(legs[index].effective().parsed.fromName),
                next = legs[index],
            )
        }
    }
    return LegLinks(breaks, unclear)
}

private fun gettingAround(active: List<Reservation>): ItemResult {
    val cars = active.filter { it.effective().type == ReservationType.CAR }
    return if (cars.isNotEmpty()) done(ChecklistItem.GETTING_AROUND, cars)
    else missing(ChecklistItem.GETTING_AROUND, "no car rental")
}

private fun done(item: ChecklistItem, evidence: List<Reservation>) =
    ItemResult(item, ItemResult.State.DONE, evidence, "")

private fun missing(item: ChecklistItem, detail: String) =
    ItemResult(item, ItemResult.State.MISSING, emptyList(), detail)

private fun unknown(item: ChecklistItem, detail: String) =
    ItemResult(item, ItemResult.State.UNKNOWN, emptyList(), detail)
