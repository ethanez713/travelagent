package ledger

import java.time.LocalDate

data class SheetPage(val title: String, val rows: List<List<String>>)

/**
 * The rows of the one-way trip sheet. Titles stay within what Sheets will accept: 100 characters,
 * and none of `: \ / ? * [ ]`.
 */
object SheetPages {
    const val TRIPS = "Trips"
    const val UPCOMING_BOOKINGS = "Upcoming bookings"

    fun of(ledger: Ledger, today: LocalDate, places: PlaceDirectory): List<SheetPage> {
        val dashboard = Dashboard.of(ledger, today, places)
        val taken = mutableSetOf(TRIPS, UPCOMING_BOOKINGS)
        val titled = dashboard.upcoming.filter { !it.draft }.map { view -> view to uniqueTitle(view.title, taken) }
        val views = dashboard.upcoming + dashboard.past
        return listOf(SheetPage(TRIPS, summaryRows(titled))) +
            titled.map { (view, title) -> SheetPage(title, tripRows(view)) } +
            listOf(SheetPage(UPCOMING_BOOKINGS, bookingRows(ledger, today, titled, views)))
    }

    private fun summaryRows(titled: List<Pair<TripView, String>>): List<List<String>> =
        listOf(listOf("Trip", "Dates", "Checklist done", "Missing")) + titled.map { (view, title) ->
            val name = if (view.suggested) "$title · suggested" else title
            val done = if (view.total == 0) "" else "${view.done} of ${view.total}"
            listOf(name, view.dateLine(withYear = true), done, view.missingText())
        }

    private fun TripView.missingText(): String = checklist.items
        .filter { it.state == ItemResult.State.MISSING }
        .joinToString("; ") { item ->
            val note = item.sheetBrief
            if (item.item == null || note.isBlank() || note.equals(item.title, ignoreCase = true)) item.title
            else "${item.title} · $note"
        }

    private fun tripRows(view: TripView): List<List<String>> {
        val checklist = if (view.checklist.items.isEmpty()) {
            listOf(listOf("Add dates or a booking to start the checklist."))
        } else {
            view.checklist.items.map { item -> listOf(item.title, item.state.word, item.detailCell()) }
        }
        val bookings = view.members
            .filter { it.effective().bookingStatus != BookingStatus.CANCELLED }
            .sortedWith(compareBy(nullsLast()) { it.effective().dateSpan?.start })
            .map { booking -> listOf(booking.label(), booking.whenLine(withYear = true)) }
        val booked = if (bookings.isEmpty()) listOf(listOf("Nothing booked yet.")) else bookings
        return listOf(listOf("Item", "Status", "Detail")) +
            checklist +
            listOf(BLANK) +
            listOf(listOf("Booking", "When")) +
            booked
    }

    private fun ItemResult.detailCell(): String {
        val note = when (state) {
            ItemResult.State.MISSING, ItemResult.State.UNKNOWN -> sheetBrief
            ItemResult.State.NOT_NEEDED, ItemResult.State.HANDLED -> detail
            ItemResult.State.DONE -> when {
                item == ChecklistItem.BEDS && evidence.isEmpty() -> "no nights away"
                item == ChecklistItem.CONNECTIONS -> "each leg starts in the city or region the last one ended in"
                else -> evidence.joinToString("; ") { "${it.headline()} ${it.whenLine(withYear = true)}" }
            }
        }
        return if (item == null && note.equals(title, ignoreCase = true)) "" else note
    }

    private fun bookingRows(
        ledger: Ledger,
        today: LocalDate,
        titled: List<Pair<TripView, String>>,
        views: List<TripView>,
    ): List<List<String>> {
        val tripOf = titled.flatMap { (view, title) -> view.members.map { it.reservationId to title } }.toMap()
        val duringOf = titled.flatMap { (view, title) -> view.background.map { it.reservationId to title } }.toMap()
        val viewsById = views.associateBy { it.trip.id }
        val rows = ledger.reservations
            .filter {
                it.supersededBy == null && it.filing != Filing.NOT_MINE &&
                    it.effective().bookingStatus != BookingStatus.CANCELLED && !it.isOver(today)
            }
            .sortedWith(compareBy(nullsLast()) { it.effective().dateSpan?.start })
            .map { reservation ->
                listOf(
                    reservation.label(),
                    reservation.whenLine(withYear = true),
                    where(reservation, tripOf, duringOf, viewsById),
                )
            }
        val body = if (rows.isEmpty()) listOf(listOf("Nothing upcoming.")) else rows
        return listOf(listOf("Booking", "When", "Trip")) + body
    }

    private fun Reservation.label(): String =
        if (effective().bookingStatus == BookingStatus.HELD) "${headline()} · held" else headline()

    private fun where(
        reservation: Reservation,
        tripOf: Map<String, String>,
        duringOf: Map<String, String>,
        viewsById: Map<String, TripView>,
    ): String {
        tripOf[reservation.reservationId]?.let { return it }
        if (reservation.filing == Filing.BACKGROUND) {
            return duringOf[reservation.reservationId]?.let { "during $it" }.orEmpty()
        }
        return reservation.tripId?.let { viewsById[it]?.title } ?: NOT_ON_A_TRIP
    }

    private fun uniqueTitle(raw: String, taken: MutableSet<String>): String {
        val cleaned = raw.replace(ILLEGAL_TITLE, " ").replace(WHITESPACE, " ").trim().ifBlank { "Trip" }
        val base = cleaned.take(MAX_TITLE)
        var candidate = base
        var n = 2
        while (taken.any { it.equals(candidate, ignoreCase = true) }) {
            val suffix = " ($n)"
            val room = (MAX_TITLE - suffix.length).coerceAtLeast(1)
            candidate = base.take(room).trimEnd() + suffix
            n++
        }
        taken += candidate
        return candidate
    }

    private const val NOT_ON_A_TRIP = "not on a trip yet"
    private val BLANK = listOf("")
    private const val MAX_TITLE = 100
    private val ILLEGAL_TITLE = Regex("""[:\\/?*\[\]\p{Cntrl}]""")
    private val WHITESPACE = Regex("""\s+""")
}
