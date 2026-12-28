package ledger

import java.time.LocalDate
import java.time.ZoneOffset

/** Moving [stay]'s check-out to [checkOut] would cover [nights]. */
data class Extension(val stay: Reservation, val nights: List<LocalDate>, val checkOut: WallTime)

/** What the ledger already holds that could settle one open checklist item. */
data class Fixes(val bookings: List<Reservation>, val mail: List<UnreadMail>, val extensions: List<Extension>) {

    companion object {
        fun of(item: ItemResult, view: TripView, dashboard: Dashboard, cities: Cities): Fixes {
            val dates = item.openDates(view)
            return Fixes(
                bookings = dashboard.inbox.filterIsInstance<InboxItem.File>()
                    .map { it.reservation }
                    .filter { it.settles(item, dates, view, cities) },
                mail = dashboard.unread.filter { it.speaksOf(dates, view, cities) }.take(MAX_MAIL),
                extensions = if (item.item == ChecklistItem.BEDS) extensions(item.nights, view) else emptyList(),
            )
        }

        private const val MAX_MAIL = 5
    }
}

/** The days a booking has to fall on to settle this item. */
private fun ItemResult.openDates(view: TripView): Set<LocalDate> = when (item) {
    ChecklistItem.BEDS -> nights.toSet()
    ChecklistItem.GETTING_THERE -> around(view.start)
    ChecklistItem.GETTING_BACK -> around(view.end)
    ChecklistItem.CONNECTIONS, ChecklistItem.GETTING_AROUND -> view.allDays()
    null -> emptySet()
}

/** A trip's planned day and its real departure are often a day apart. */
private fun around(day: LocalDate?): Set<LocalDate> =
    if (day == null) emptySet() else setOf(day.minusDays(1), day, day.plusDays(1))

private fun TripView.allDays(): Set<LocalDate> {
    val from = start ?: return emptySet()
    val to = end ?: from
    return generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.toSet()
}

private fun Reservation.settles(item: ItemResult, dates: Set<LocalDate>, view: TripView, cities: Cities): Boolean {
    val booking = effective()
    val leaves = cities.isHome(booking.parsed.fromName)
    val returns = cities.isHome(booking.parsed.toName)
    return when (item.item) {
        ChecklistItem.BEDS -> booking.type == ReservationType.LODGING && nightsHeld().any { it in dates }
        ChecklistItem.GETTING_THERE -> booking.type.isLeg && departureDate() in dates && !returns &&
            (leaves || cities.home.isEmpty())
        ChecklistItem.GETTING_BACK -> booking.type.isLeg && arrivalDate() in dates && !leaves &&
            (returns || cities.home.isEmpty())
        ChecklistItem.CONNECTIONS -> booking.type.isLeg && departureDate() in dates && !leaves && !returns
        ChecklistItem.GETTING_AROUND -> booking.type == ReservationType.CAR && view.allDays().any { day ->
            booking.dateSpan?.let { day >= it.start && day <= it.endInclusive } == true
        }
        null -> false
    }
}

/** Every night between check-in and check-out. */
internal fun Reservation.nightsHeld(): List<LocalDate> {
    val span = effective().dateSpan ?: return emptyList()
    return generateSequence(span.start) { it.plusDays(1) }.takeWhile { it < span.endInclusive }.toList()
}

/**
 * Unread mail has no dates of its own, so it fits when its subject names one of the open days, a
 * city of the trip, or a stay already on it, and it arrived before the trip was over.
 */
private fun UnreadMail.speaksOf(dates: Set<LocalDate>, view: TripView, cities: Cities): Boolean {
    val received = receivedAt.atZone(ZoneOffset.UTC).toLocalDate()
    val until = view.end ?: view.start ?: return false
    if (dates.isEmpty() || received > until || received < until.minusYears(1)) return false
    val words = words(subject)
    val named = view.ribbon.flatMap { piece ->
        when (piece) {
            is RibbonPiece.Nights -> listOfNotNull(piece.city, piece.stay?.name(cities))
            is RibbonPiece.NoBed -> listOfNotNull(piece.city)
            else -> emptyList()
        }
    } + listOfNotNull(view.trip.destination)
    if (named.map(::words).any { it.isNotBlank() && " $words ".contains(" $it ") }) return true
    return SUBJECT_DATE.findAll(subject).any { DateText.date(it.value, received) in dates }
}

private fun words(text: String): String =
    unaccented(text).lowercase().replace(NOT_WORD, " ").trim()

private fun extensions(nights: List<LocalDate>, view: TripView): List<Extension> =
    nightRuns(nights).mapNotNull { (first, last) ->
        val stay = view.members.firstOrNull {
            it.standing == null && it.effective().type == ReservationType.LODGING && it.effective().end?.date == first
        } ?: return@mapNotNull null
        val end = stay.effective().end!!
        Extension(
            stay = stay,
            nights = nights.filter { it in first..last },
            checkOut = end.copy(value = last.plusDays(1).atTime(end.value.toLocalTime())),
        )
    }

/** The hole of this trip a booking would fill, or null. */
fun TripView.holeFor(reservation: Reservation, cities: Cities): String? {
    val booking = reservation.effective()
    fun open(item: ChecklistItem) = item(item)?.state.let { it == ItemResult.State.MISSING || it == ItemResult.State.UNKNOWN }
    val beds = item(ChecklistItem.BEDS)?.nights.orEmpty().count { it in reservation.nightsHeld() }
    return when {
        booking.type == ReservationType.LODGING && beds > 0 -> if (beds == 1) "1 open night" else "$beds open nights"
        booking.type == ReservationType.CAR && open(ChecklistItem.GETTING_AROUND) -> "no car yet"
        booking.type.isLeg && cities.isHome(booking.parsed.fromName) && open(ChecklistItem.GETTING_THERE) -> "no way there yet"
        booking.type.isLeg && cities.isHome(booking.parsed.toName) && open(ChecklistItem.GETTING_BACK) -> "no way back yet"
        else -> null
    }
}

/** Why a booking is offered to a trip: the hole it would fill, or that it falls inside it. */
fun TripView.fitText(reservation: Reservation, cities: Cities): String {
    val fills = holeFor(reservation, cities)
    val from = start
    val to = end ?: start
    val days = reservation.effective().dateSpan
    val inside = days != null && from != null && to != null && days.start >= from && days.endInclusive <= to
    return when {
        fills != null -> "Fits $title, $fills"
        inside -> "Inside $title"
        else -> "Next to $title"
    }
}

private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")

private const val MONTH = """(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*"""
private val SUBJECT_DATE =
    Regex("""\d{4}-\d{1,2}-\d{1,2}|\d{1,2}/\d{1,2}(?:/\d{2,4})?|\b$MONTH \d{1,2}\b(?:, \d{4})?|\b\d{1,2} $MONTH\b(?: \d{4})?""")
