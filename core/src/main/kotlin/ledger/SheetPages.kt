package ledger

import java.time.LocalDate

data class SheetPage(val title: String, val rows: List<List<String>>)

/**
 * The rows of the one-way trip sheet. Titles stay within what Sheets will accept: 100 characters,
 * and none of `: \ / ? * [ ]`.
 */
object SheetPages {
    const val TRIPS = "Trips"
    const val ALL_BOOKINGS = "All bookings"

    fun of(ledger: Ledger, today: LocalDate, places: PlaceDirectory): List<SheetPage> {
        val dashboard = Dashboard.of(ledger, today, places)
        val taken = mutableSetOf(TRIPS, ALL_BOOKINGS)
        val titled = dashboard.upcoming.map { view -> view to uniqueTitle(view.trip.displayName, taken) }
        return listOf(SheetPage(TRIPS, summaryRows(titled))) +
            titled.map { (view, title) -> SheetPage(title, tripRows(view)) } +
            listOf(SheetPage(ALL_BOOKINGS, bookingRows(ledger, titled)))
    }

    private fun summaryRows(titled: List<Pair<TripView, String>>): List<List<String>> =
        listOf(listOf("Trip", "Dates", "Done", "Missing")) + titled.map { (view, title) ->
            val name = if (view.suggested) "$title · suggested" else title
            val done = if (view.total == 0) "" else "${view.done} of ${view.total}"
            listOf(name, view.dateLine(withYear = true), done, view.missingText())
        }

    private fun TripView.missingText(): String = checklist.items
        .filter { it.state == ItemResult.State.MISSING }
        .joinToString("; ") { item ->
            val note = item.brief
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
            .sortedWith(compareBy(nullsLast()) { it.effective().dateSpan?.start })
            .map { booking ->
                listOf(booking.headline(), booking.whenLine(), booking.effective().bookingStatus.wire)
            }
        val booked = if (bookings.isEmpty()) listOf(listOf("Nothing booked yet.")) else bookings
        return listOf(listOf("Item", "Status", "Detail")) +
            checklist +
            listOf(BLANK) +
            listOf(listOf("Booking", "When", "Status")) +
            booked
    }

    private fun ItemResult.detailCell(): String {
        val note = when (state) {
            ItemResult.State.MISSING, ItemResult.State.UNKNOWN -> brief
            else -> because.orEmpty()
        }
        return if (item == null && note.equals(title, ignoreCase = true)) "" else note
    }

    private fun bookingRows(ledger: Ledger, titled: List<Pair<TripView, String>>): List<List<String>> {
        val tripOf = titled.flatMap { (view, title) -> view.members.map { it.reservationId to title } }.toMap()
        val tripsById = ledger.trips.associateBy { it.id }
        val rows = ledger.reservations
            .filter { it.supersededBy == null && it.filing != Filing.NOT_MINE }
            .sortedWith(compareBy(nullsLast()) { it.effective().dateSpan?.start })
            .map { reservation ->
                listOf(
                    reservation.headline(),
                    reservation.whenLine(),
                    where(reservation, tripOf, tripsById),
                    reservation.effective().bookingStatus.wire,
                )
            }
        val body = if (rows.isEmpty()) listOf(listOf("Nothing booked yet.")) else rows
        return listOf(listOf("Booking", "When", "Trip", "Status")) + body
    }

    private fun where(
        reservation: Reservation,
        tripOf: Map<String, String>,
        tripsById: Map<String, Trip>,
    ): String {
        tripOf[reservation.reservationId]?.let { return it }
        if (reservation.filing == Filing.BACKGROUND) return "also then"
        return reservation.tripId?.let { tripsById[it]?.displayName } ?: "to sort"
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

    private val BLANK = listOf("")
    private const val MAX_TITLE = 100
    private val ILLEGAL_TITLE = Regex("""[:\\/?*\[\]\p{Cntrl}]""")
    private val WHITESPACE = Regex("""\s+""")
}
