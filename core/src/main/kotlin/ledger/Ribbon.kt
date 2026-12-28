package ledger

import java.time.LocalDate

/** One stretch of a trip: something you ride, somewhere you sleep, or a hole in either. */
sealed interface RibbonPiece {

    /** One kind of ride with no night between its [legs]. */
    data class Ride(val type: ReservationType, val legs: List<Reservation>) : RibbonPiece {
        val date: LocalDate? get() = legs.first().departureDate()
    }

    /** The way [item] asks for, with nothing booked. */
    data class NoRide(val item: ChecklistItem, val unclear: Boolean) : RibbonPiece

    /** Two rides that do not meet, or, when [link] is unclear, that a place with no city leaves undecided. */
    data class Break(val text: String, val date: LocalDate?, val link: Link = Link.OPEN) : RibbonPiece {
        enum class Link { OPEN, UNCLEAR, SETTLED }
    }

    /** Nights with a bed: [stay] is the booking, or null when you settled them with [note]. */
    data class Nights(
        val nights: List<LocalDate>,
        val city: String?,
        val stay: Reservation?,
        val note: String?,
    ) : RibbonPiece

    /** Nights with no bed; [unclear] when a booking's missing date leaves it undecided. */
    data class NoBed(val nights: List<LocalDate>, val city: String?, val unclear: Boolean) : RibbonPiece
}

/** The nights that need a bed, booked or not: a night spent travelling is not one. */
val TripView.nightCount: Int
    get() = ribbon.sumOf { piece ->
        when (piece) {
            is RibbonPiece.Nights -> piece.nights.size
            is RibbonPiece.NoBed -> piece.nights.size
            else -> 0
        }
    }

/** The checklist item a [piece] of the ribbon answers for. */
fun TripView.itemOf(piece: RibbonPiece): ItemResult? = item(
    when (piece) {
        is RibbonPiece.NoRide -> piece.item
        is RibbonPiece.Break -> ChecklistItem.CONNECTIONS
        is RibbonPiece.Nights, is RibbonPiece.NoBed -> ChecklistItem.BEDS
        is RibbonPiece.Ride -> when {
            // Without a home every leg is evidence of getting there, so only the first ride stands for it.
            piece == ribbon.firstOrNull { it is RibbonPiece.Ride } && settles(piece, ChecklistItem.GETTING_THERE) ->
                ChecklistItem.GETTING_THERE
            settles(piece, ChecklistItem.GETTING_BACK) -> ChecklistItem.GETTING_BACK
            else -> ChecklistItem.CONNECTIONS
        }
    },
)

private fun TripView.settles(ride: RibbonPiece.Ride, item: ChecklistItem): Boolean {
    val evidence = item(item)?.evidence.orEmpty().map { it.reservationId }
    return ride.legs.any { it.reservationId in evidence }
}

object Ribbon {

    fun of(
        trip: Trip,
        members: List<Reservation>,
        span: TripDates.Span,
        checklist: TripChecklist,
        cities: Cities,
    ): List<RibbonPiece> {
        val active = activeMembers(members)
        val legs = travelLegs(active).filter { it.departureDate() != null }
        val stays = active.filter { it.effective().type == ReservationType.LODGING && it.effective().dateSpan != null }
        val spans = (legs + stays).mapNotNull { it.effective().dateSpan }
        val first = span.start ?: spans.minOfOrNull { it.start } ?: return emptyList()
        val last = maxOf(span.end ?: spans.maxOfOrNull { it.endInclusive } ?: first, first)
        return Builder(trip, legs, stays, checklist, cities, first, last).build()
    }

    private class Builder(
        private val trip: Trip,
        private val legs: List<Reservation>,
        private val stays: List<Reservation>,
        checklist: TripChecklist,
        private val cities: Cities,
        private val first: LocalDate,
        private val last: LocalDate,
    ) {
        private val items = checklist.items.filter { it.item != null }.associateBy { it.item }
        private val beds = items[ChecklistItem.BEDS]
        private val openNights = beds?.nights.orEmpty().toSet()
        private val openLinks = items[ChecklistItem.CONNECTIONS]?.gaps.orEmpty().toSet()
        private val breakBefore = linkBreaks(legs, cities).associateBy { it.next.reservationId }
        private val unclearBefore =
            if (items[ChecklistItem.CONNECTIONS]?.state == ItemResult.State.UNKNOWN) unclearLinks(legs, cities) else emptySet()
        private val pieces = mutableListOf<RibbonPiece>()

        /** The city the last leg or stay put you in, for a night that does not say where it is. */
        private var here: String? = null

        fun build(): List<RibbonPiece> {
            noRide(ChecklistItem.GETTING_THERE)
            legs.filter { it.departureDate()!! < first }.forEach(::ride)
            var day = first
            while (day <= last) {
                legs.filter { it.departureDate() == day }.forEach(::ride)
                if (day < last) night(day)
                day = day.plusDays(1)
            }
            legs.filter { it.departureDate()!! > last }.forEach(::ride)
            noRide(ChecklistItem.GETTING_BACK)
            return pieces
        }

        private fun noRide(item: ChecklistItem) {
            val state = items[item]?.state ?: return
            if (state == ItemResult.State.MISSING || state == ItemResult.State.UNKNOWN) {
                pieces += RibbonPiece.NoRide(item, unclear = state == ItemResult.State.UNKNOWN)
            }
        }

        private fun ride(leg: Reservation) {
            breakBefore[leg.reservationId]?.let {
                val link = if (it.text in openLinks) RibbonPiece.Break.Link.OPEN else RibbonPiece.Break.Link.SETTLED
                pieces += RibbonPiece.Break(it.text, leg.departureDate(), link)
            }
            if (leg.reservationId in unclearBefore) {
                pieces += RibbonPiece.Break("a city does not resolve", leg.departureDate(), RibbonPiece.Break.Link.UNCLEAR)
            }
            val type = leg.effective().type
            val before = pieces.lastOrNull()
            if (before is RibbonPiece.Ride && before.type == type) {
                pieces[pieces.lastIndex] = before.copy(legs = before.legs + leg)
            } else {
                pieces += RibbonPiece.Ride(type, listOf(leg))
            }
            here = cities.nameOf(leg.effective().parsed.toName) ?: here
        }

        private fun night(night: LocalDate) {
            val stay = stays.firstOrNull { it.holds(night) }
            when {
                stay != null -> {
                    here = stay.stayCity(cities) ?: here
                    add(RibbonPiece.Nights(listOf(night), cityOf(stay), stay, note = null))
                }
                legs.any { it.isAboard(night) } -> Unit
                night in openNights -> add(RibbonPiece.NoBed(listOf(night), here ?: nextCity(night), unclear = false))
                isSettled(night) -> add(RibbonPiece.Nights(listOf(night), here ?: nextCity(night), null, settledNote()))
                else -> add(RibbonPiece.NoBed(listOf(night), here ?: nextCity(night), unclear = true))
            }
        }

        private fun add(piece: RibbonPiece) {
            val before = pieces.lastOrNull()
            pieces += when {
                piece is RibbonPiece.Nights && before is RibbonPiece.Nights &&
                    before.stay?.reservationId == piece.stay?.reservationId && before.city == piece.city ->
                    before.copy(nights = before.nights + piece.nights).also { pieces.removeAt(pieces.lastIndex) }
                piece is RibbonPiece.NoBed && before is RibbonPiece.NoBed &&
                    before.city == piece.city && before.unclear == piece.unclear ->
                    before.copy(nights = before.nights + piece.nights).also { pieces.removeAt(pieces.lastIndex) }
                else -> piece
            }
        }

        private fun isSettled(night: LocalDate): Boolean {
            val mark = trip.marks[ChecklistItem.BEDS] ?: return false
            return mark.covers.isEmpty() || night.toString() in mark.covers
        }

        private fun settledNote(): String {
            val mark = trip.marks.getValue(ChecklistItem.BEDS)
            return mark.note?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (mark.kind == Mark.Kind.NOT_NEEDED) "not needed" else "handled"
        }

        private fun cityOf(stay: Reservation): String? =
            here ?: cities.knownCity(stay.effective().parsed.fromName) ?: destination()

        /** Before any leg says where you are, the next stay does. */
        private fun nextCity(night: LocalDate): String? =
            stays.filter { it.effective().dateSpan!!.start > night }
                .minByOrNull { it.effective().dateSpan!!.start }
                ?.stayCity(cities)
                ?: destination()

        private fun destination(): String? = trip.destination?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun Reservation.holds(night: LocalDate): Boolean {
        val span = effective().dateSpan ?: return false
        return night >= span.start && (night < span.endInclusive || span.start == span.endInclusive && night == span.start)
    }

    private fun Reservation.isAboard(night: LocalDate): Boolean {
        val departs = departureDate() ?: return false
        val arrives = arrivalDate() ?: return false
        return night >= departs && night < arrives
    }
}
